package it.uniroma3.idd.jts.search;

import it.uniroma3.idd.jts.index.IndexFields;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.index.PostingsEnum;
import org.apache.lucene.index.Terms;
import org.apache.lucene.index.TermsEnum;
import org.apache.lucene.util.Bits;
import org.apache.lucene.util.BytesRef;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.apache.lucene.search.DocIdSetIterator.NO_MORE_DOCS;

/**
 * Algoritmo <b>MergeList</b> per la top-k overlap set similarity search, implementato
 * direttamente sulle strutture di basso livello di Apache Lucene.
 */
public final class MergeListSearcher implements JoinSearcher {

    /** Strategia per la mappa {@code set2count}. */
    public enum Counts {
        /** Array denso di contatori riutilizzato tra le query (default, nessun boxing). */
        ARRAY("MergeList") {
            @Override
            Set2Count acquire(ThreadLocal<Set2Count.ArrayCounts> arrays) {
                return arrays.get();
            }
        },
        /** {@code HashMap<Integer, int[]>}: la versione letterale dell'algoritmo. */
        HASH_MAP("MergeList-HashMap") {
            @Override
            Set2Count acquire(ThreadLocal<Set2Count.ArrayCounts> arrays) {
                return new Set2Count.HashMapCounts();
            }
        };

        private final String searcherName;

        Counts(String searcherName) {
            this.searcherName = searcherName;
        }

        abstract Set2Count acquire(ThreadLocal<Set2Count.ArrayCounts> arrays);
    }

    private static final int[] NO_EXCLUDED = new int[0];

    private final IndexReader reader;
    private final Counts counts;
    private final ThreadLocal<Set2Count.ArrayCounts> arrays;

    /** MergeList con {@code set2count} ad array denso. */
    public MergeListSearcher(IndexReader reader) {
        this(reader, Counts.ARRAY);
    }

    public MergeListSearcher(IndexReader reader, Counts counts) {
        this.reader = Objects.requireNonNull(reader);
        this.counts = Objects.requireNonNull(counts);
        this.arrays = ThreadLocal.withInitial(() -> new Set2Count.ArrayCounts(reader.maxDoc()));
    }

    @Override
    public String name() {
        return counts.searcherName;
    }

    @Override
    public SearchResult search(Set<String> queryTokens, int k, String excludeTableId) throws IOException {
        TopK.checkK(k);
        long start = System.nanoTime();
        int[] excluded = excludeTableId == null ? NO_EXCLUDED : docsWithTerm(reader, IndexFields.TABLE, excludeTableId);
        List<LeafReaderContext> leaves = reader.leaves();
        List<TermsEnum> dictionaries = dictionaries(leaves);

        Set2Count set2count = counts.acquire(arrays);
        int tokensFound = 0;
        long postingsRead = 0;
        for (String token : queryTokens) {
            long read = scanTerm(new BytesRef(token), leaves, dictionaries, set2count);
            if (read >= 0) {
                tokensFound++;
                postingsRead += read;
            }
        }

        set2count.exclude(excluded);
        List<TopK.Hit> top = set2count.top(k);
        int candidates = set2count.size();
        set2count.reset();
        List<JoinResult> hits = new ArrayList<>(top.size());
        for (TopK.Hit hit : top) {
            hits.add(StoredColumns.toResult(reader, hit.doc(), hit.count(), queryTokens.size()));
        }
        return new SearchResult(hits, queryTokens.size(), tokensFound, postingsRead, candidates,
                System.nanoTime() - start);
    }

    private static List<TermsEnum> dictionaries(List<LeafReaderContext> leaves) throws IOException {
        List<TermsEnum> dicts = new ArrayList<>(leaves.size());
        for (LeafReaderContext leaf : leaves) {
            dicts.add(Terms.getTerms(leaf.reader(), IndexFields.VALUES).iterator());
        }
        return dicts;
    }

    /** @return postings letti (>= 0) se il termine esiste in almeno un segmento, -1 altrimenti */
    private static long scanTerm(BytesRef term, List<LeafReaderContext> leaves, List<TermsEnum> dictionaries,
                                 Set2Count set2count) throws IOException {
        boolean exists = false;
        long read = 0;
        PostingsEnum postings = null;
        for (int i = 0; i < leaves.size(); i++) {
            TermsEnum dict = dictionaries.get(i);
            if (!dict.seekExact(term)) {
                continue;
            }
            exists = true;
            LeafReaderContext leaf = leaves.get(i);
            Bits live = leaf.reader().getLiveDocs();
            postings = dict.postings(postings, PostingsEnum.NONE);
            for (int doc = postings.nextDoc(); doc != NO_MORE_DOCS; doc = postings.nextDoc()) {
                if (live != null && !live.get(doc)) {
                    continue;
                }
                read++;
                set2count.increment(leaf.docBase + doc);
            }
        }
        return exists ? read : -1;
    }

    /** @return docId globali (vivi) dei documenti che contengono il termine {@code field:value} */
    static int[] docsWithTerm(IndexReader reader, String field, String value) throws IOException {
        int[] docs = new int[8];
        int n = 0;
        BytesRef term = new BytesRef(value);
        for (LeafReaderContext leaf : reader.leaves()) {
            TermsEnum te = Terms.getTerms(leaf.reader(), field).iterator();
            if (!te.seekExact(term)) {
                continue;
            }
            Bits live = leaf.reader().getLiveDocs();
            PostingsEnum pe = te.postings(null, PostingsEnum.NONE);
            for (int doc = pe.nextDoc(); doc != NO_MORE_DOCS; doc = pe.nextDoc()) {
                if (live == null || live.get(doc)) {
                    if (n == docs.length) {
                        docs = Arrays.copyOf(docs, n * 2);
                    }
                    docs[n++] = leaf.docBase + doc;
                }
            }
        }
        return n == 0 ? NO_EXCLUDED : Arrays.copyOf(docs, n);
    }
}
