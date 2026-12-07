package it.uniroma3.idd.jts.search;

import it.uniroma3.idd.jts.model.ColumnType;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.index.PostingsEnum;
import org.apache.lucene.index.TermsEnum;
import org.apache.lucene.util.BytesRef;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.apache.lucene.search.DocIdSetIterator.NO_MORE_DOCS;

/**
 * Variante esatta di MergeList (<b>MergeOpt</b>) con ordinamento per {@code docFreq} crescente
 * e pruning tramite upper bound ({@code tau > rem}) + fase di verifica con {@link PostingsEnum#advance(int)}.
 *
 * <p>Garantisce risultati top-k <b>identici al 100%</b> a {@link MergeListSearcher} (pareggi inclusi),
 * evitando la scansione completa delle posting list Zipf più lunghe.</p>
 */
public final class MergeOptSearcher implements JoinSearcher {

    private record QueryTerm(BytesRef term, int docFreq) {
    }

    private final IndexReader reader;
    private final TieBreaker tieBreaker;
    private final int[] columnSizes;
    private final byte[] columnTypes;
    private final ThreadLocal<Set2Count.ArrayCounts> arrays;

    public MergeOptSearcher(IndexReader reader) {
        this(reader, TieBreaker.DOC_ID, null, null);
    }

    public MergeOptSearcher(IndexReader reader, TieBreaker tieBreaker) throws IOException {
        this(reader, tieBreaker, false);
    }

    public MergeOptSearcher(IndexReader reader, TieBreaker tieBreaker, boolean sameType) throws IOException {
        this(reader, Objects.requireNonNull(tieBreaker), tieBreaker.loadSizes(reader),
                sameType ? ColumnTypes.load(reader) : null);
    }

    private MergeOptSearcher(IndexReader reader, TieBreaker tieBreaker, int[] columnSizes, byte[] columnTypes) {
        this.reader = Objects.requireNonNull(reader);
        this.tieBreaker = tieBreaker;
        this.columnSizes = columnSizes;
        this.columnTypes = columnTypes;
        this.arrays = ThreadLocal.withInitial(() -> new Set2Count.ArrayCounts(reader.maxDoc()));
    }

    @Override
    public String name() {
        return "MergeOpt" + tieBreaker.suffix() + (columnTypes != null ? "-SameType" : "");
    }

    @Override
    public SearchResult search(Set<String> queryTokens, int k, String excludeTableId) throws IOException {
        TopK.checkK(k);
        long start = System.nanoTime();
        List<LeafReaderContext> leaves = reader.leaves();
        List<TermsEnum> dictionaries = IndexLookups.dictionaries(leaves);
        List<QueryTerm> terms = resolveSortedTerms(queryTokens, dictionaries);
        if (terms.isEmpty()) {
            return new SearchResult(List.of(), queryTokens.size(), 0, 0, 0, System.nanoTime() - start);
        }

        int[] excluded = IndexLookups.excludedDocs(reader, excludeTableId);
        byte queryType = columnTypes == null ? -1 : (byte) ColumnType.ofValues(queryTokens).ordinal();
        Set2Count.ArrayCounts set2count = arrays.get();
        long postingsRead = executeWithPruning(terms, leaves, dictionaries, excluded, k,
                set2count, columnTypes, queryType);
        set2count.exclude(excluded);
        List<TopK.Hit> top = set2count.top(k, tieBreaker, columnSizes);
        int candidates = set2count.size();
        set2count.reset();
        List<JoinResult> hits = IndexLookups.toResults(reader, top, queryTokens.size());
        return new SearchResult(hits, queryTokens.size(), terms.size(), postingsRead, candidates,
                System.nanoTime() - start);
    }

    private static List<QueryTerm> resolveSortedTerms(Set<String> queryTokens, List<TermsEnum> dictionaries)
            throws IOException {
        List<QueryTerm> terms = new ArrayList<>(queryTokens.size());
        for (String token : queryTokens) {
            BytesRef term = new BytesRef(token);
            int df = totalDocFreq(term, dictionaries);
            if (df > 0) {
                terms.add(new QueryTerm(term, df));
            }
        }
        terms.sort(Comparator.comparingInt(QueryTerm::docFreq));
        return terms;
    }

    private static int totalDocFreq(BytesRef term, List<TermsEnum> dictionaries) throws IOException {
        int df = 0;
        for (TermsEnum dict : dictionaries) {
            if (dict.seekExact(term)) {
                df += dict.docFreq();
            }
        }
        return df;
    }

    private static long executeWithPruning(List<QueryTerm> terms, List<LeafReaderContext> leaves,
                                           List<TermsEnum> dictionaries, int[] excluded, int k,
                                           Set2Count.ArrayCounts set2count, byte[] columnTypes,
                                           byte queryType) throws IOException {
        long postingsRead = 0;
        int m = terms.size();
        for (int i = 0; i < m; i++) {
            postingsRead += IndexLookups.scanFullTerm(terms.get(i).term(), leaves, dictionaries,
                    set2count, columnTypes, queryType);
            int scanned = i + 1;
            int rem = m - scanned;
            // Invariante: dopo scanned liste ogni documento ha count <= scanned; tau > rem è possibile solo se scanned > rem
            if (rem > 0 && scanned > rem && set2count.size() >= k) {
                int tau = set2count.kthOverlap(scanned, k, excluded);
                if (tau > rem) {
                    set2count.exclude(excluded);
                    int[] active = set2count.activeCandidates(tau - rem);
                    postingsRead += verifyRemaining(terms, i + 1, leaves, dictionaries, active, set2count);
                    break;
                }
            }
        }
        return postingsRead;
    }

    private static long verifyRemaining(List<QueryTerm> terms, int fromIndex, List<LeafReaderContext> leaves,
                                        List<TermsEnum> dictionaries, int[] active,
                                        Set2Count.ArrayCounts set2count) throws IOException {
        long read = 0;
        for (int j = fromIndex; j < terms.size(); j++) {
            read += verifyTermOnActive(terms.get(j).term(), leaves, dictionaries, active, set2count);
        }
        return read;
    }

    private static long verifyTermOnActive(BytesRef term, List<LeafReaderContext> leaves,
                                           List<TermsEnum> dictionaries, int[] active,
                                           Set2Count.ArrayCounts set2count) throws IOException {
        long read = 0;
        int pos = 0;
        PostingsEnum postings = null;
        for (int s = 0; s < leaves.size() && pos < active.length; s++) {
            LeafReaderContext leaf = leaves.get(s);
            int limit = leaf.docBase + leaf.reader().maxDoc();
            int start = pos;
            while (pos < active.length && active[pos] < limit) {
                pos++;
            }
            if (start == pos || !dictionaries.get(s).seekExact(term)) {
                continue;
            }
            postings = dictionaries.get(s).postings(postings, PostingsEnum.NONE);
            read += advanceSlice(postings, leaf.docBase, active, start, pos, set2count);
        }
        return read;
    }

    private static long advanceSlice(PostingsEnum postings, int docBase,
                                     int[] active, int start, int end,
                                     Set2Count.ArrayCounts set2count) throws IOException {
        long read = 0;
        int doc = postings.docID();
        int p = start;
        while (p < end) {
            int target = active[p] - docBase;
            if (doc < target) {
                doc = postings.advance(target);
                if (doc == NO_MORE_DOCS) {
                    break;
                }
                read++;
            }
            if (doc == target) {
                // active contiene solo docId vivi già validati in scanFullTerm
                set2count.incrementExisting(active[p]);
                p++;
            } else {
                // salta i candidati attivi con docId locale inferiore a quello raggiunto da advance()
                while (p < end && active[p] - docBase < doc) {
                    p++;
                }
            }
        }
        return read;
    }
}
