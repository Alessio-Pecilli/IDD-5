package it.uniroma3.idd.jts.search;

import it.uniroma3.idd.jts.model.ColumnType;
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
    private final TieBreaker tieBreaker;
    private final int[] columnSizes;
    private final byte[] columnTypes;
    private final ThreadLocal<Set2Count.ArrayCounts> arrays;

    /** MergeList con {@code set2count} ad array denso e tie-breaker per {@code docId}. */
    public MergeListSearcher(IndexReader reader) {
        this(reader, Counts.ARRAY);
    }

    public MergeListSearcher(IndexReader reader, Counts counts) {
        this(reader, counts, TieBreaker.DOC_ID, null, null);
    }

    public MergeListSearcher(IndexReader reader, Counts counts, TieBreaker tieBreaker) throws IOException {
        this(reader, counts, tieBreaker, false);
    }

    public MergeListSearcher(IndexReader reader, Counts counts, TieBreaker tieBreaker, boolean sameType)
            throws IOException {
        this(reader, counts, Objects.requireNonNull(tieBreaker), tieBreaker.loadSizes(reader),
                sameType ? ColumnTypes.load(reader) : null);
    }

    private MergeListSearcher(IndexReader reader, Counts counts, TieBreaker tieBreaker,
                              int[] columnSizes, byte[] columnTypes) {
        this.reader = Objects.requireNonNull(reader);
        this.counts = Objects.requireNonNull(counts);
        this.tieBreaker = tieBreaker;
        this.columnSizes = columnSizes;
        this.columnTypes = columnTypes;
        this.arrays = ThreadLocal.withInitial(() -> new Set2Count.ArrayCounts(reader.maxDoc()));
    }

    @Override
    public String name() {
        return counts.searcherName + tieBreaker.suffix() + (columnTypes != null ? "-SameType" : "");
    }

    @Override
    public SearchResult search(Set<String> queryTokens, int k, String excludeTableId) throws IOException {
        TopK.checkK(k);
        long start = System.nanoTime();
        int[] excluded = IndexLookups.excludedDocs(reader, excludeTableId);
        List<LeafReaderContext> leaves = reader.leaves();
        List<TermsEnum> dictionaries = IndexLookups.dictionaries(leaves);
        byte queryType = columnTypes == null ? -1 : (byte) ColumnType.ofValues(queryTokens).ordinal();

        Set2Count set2count = counts.acquire(arrays);
        int tokensFound = 0;
        long postingsRead = 0;
        for (String token : queryTokens) {
            long read = IndexLookups.scanFullTerm(new BytesRef(token), leaves, dictionaries,
                    set2count, columnTypes, queryType);
            if (read >= 0) {
                tokensFound++;
                postingsRead += read;
            }
        }

        set2count.exclude(excluded);
        List<TopK.Hit> top = set2count.top(k, tieBreaker, columnSizes);
        int candidates = set2count.size();
        set2count.reset();
        List<JoinResult> hits = IndexLookups.toResults(reader, top, queryTokens.size());
        return new SearchResult(hits, queryTokens.size(), tokensFound, postingsRead, candidates,
                System.nanoTime() - start);
    }
}
