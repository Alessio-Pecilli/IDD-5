package it.uniroma3.idd.jts.search;

import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.index.TermsEnum;
import org.apache.lucene.util.BytesRef;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Set;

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
        int[] excluded = IndexLookups.excludedDocs(reader, excludeTableId);
        List<LeafReaderContext> leaves = reader.leaves();
        List<TermsEnum> dictionaries = IndexLookups.dictionaries(leaves);

        Set2Count set2count = counts.acquire(arrays);
        int tokensFound = 0;
        long postingsRead = 0;
        for (String token : queryTokens) {
            long read = IndexLookups.scanFullTerm(new BytesRef(token), leaves, dictionaries, set2count);
            if (read >= 0) {
                tokensFound++;
                postingsRead += read;
            }
        }

        set2count.exclude(excluded);
        List<TopK.Hit> top = set2count.top(k);
        int candidates = set2count.size();
        set2count.reset();
        List<JoinResult> hits = IndexLookups.toResults(reader, top, queryTokens.size());
        return new SearchResult(hits, queryTokens.size(), tokensFound, postingsRead, candidates,
                System.nanoTime() - start);
    }
}
