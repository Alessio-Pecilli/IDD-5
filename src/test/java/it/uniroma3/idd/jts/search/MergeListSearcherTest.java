package it.uniroma3.idd.jts.search;

import it.uniroma3.idd.jts.TestData;
import it.uniroma3.idd.jts.index.ColumnIndexWriter;
import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.Normalizers;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MergeListSearcherTest {

    private static Directory index(List<Table> tables) throws IOException {
        Directory dir = new ByteBuffersDirectory();
        try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard())) {
            w.addAll(TableSource.of(tables), 0, n -> { });
        }
        return dir;
    }

    private static Set<String> q(String... values) {
        Set<String> tokens = new LinkedHashSet<>();
        for (String v : values) {
            tokens.add(Normalizers.standard().normalize(v).orElseThrow());
        }
        return tokens;
    }

    private static Map<String, Integer> overlaps(SearchResult r) {
        return r.hits().stream().collect(Collectors.toMap(JoinResult::tableId, JoinResult::overlap));
    }

    @Test
    void reproducesTheSlideExample() throws IOException {
        try (Directory dir = index(TestData.slideExample()); DirectoryReader reader = DirectoryReader.open(dir)) {
            MergeListSearcher ml = new MergeListSearcher(reader);
            SearchResult r = ml.search(q("Roma", "La Spezia", "Milano", "Vienna"), 4);
            MergeListSearcher hash = new MergeListSearcher(reader, MergeListSearcher.Counts.HASH_MAP);
            assertEquals(r.hits(), hash.search(q("Roma", "La Spezia", "Milano", "Vienna"), 4).hits());
            assertEquals("MergeList-HashMap", hash.name());
            // il searcher è riutilizzabile: i contatori vengono azzerati tra una query e l'altra
            assertEquals(r.hits(), ml.search(q("Roma", "La Spezia", "Milano", "Vienna"), 4).hits());

            assertEquals(List.of("X1", "X73", "X11", "X45"), r.hits().stream().map(JoinResult::tableId).toList());
            assertEquals(List.of(3, 3, 2, 2), r.hits().stream().map(JoinResult::overlap).toList());
            assertEquals(4, r.querySize());
            assertEquals(3, r.tokensFound(), "Vienna non è nel dizionario");
            assertEquals(24, r.postingsRead(), "tre posting list da 8 elementi");
            assertEquals(18, r.candidates());
            assertTrue(r.elapsedNanos() > 0);
            assertTrue(r.elapsedMillis() > 0);

            JoinResult x1 = r.hits().getFirst();
            assertEquals("X1#0", x1.columnId());
            assertEquals(0, x1.columnIndex());
            assertEquals("h-X1", x1.header());
            assertEquals("ctx-X1", x1.context());
            assertEquals(4, x1.columnSize());
            assertEquals(0.75, x1.containment());
            assertEquals(3.0 / 5, x1.jaccard());
            assertEquals("MergeList", ml.name());
        }
    }

    @Test
    void kLargerThanCandidatesReturnsAllCandidates() throws IOException {
        try (Directory dir = index(TestData.slideExample()); DirectoryReader reader = DirectoryReader.open(dir)) {
            SearchResult r = new MergeListSearcher(reader).search(q("Roma", "Milano"), 1000);
            assertEquals(r.candidates(), r.hits().size());
            assertEquals(12, r.hits().size());
        }
    }

    @Test
    void unknownOrEmptyQueryReturnsNothing() throws IOException {
        try (Directory dir = index(TestData.slideExample()); DirectoryReader reader = DirectoryReader.open(dir)) {
            MergeListSearcher ml = new MergeListSearcher(reader);
            assertTrue(ml.search(q("Vienna"), 3).hits().isEmpty());
            assertTrue(ml.search(Set.of(), 3).hits().isEmpty());
        }
    }

    @Test
    void invalidKIsRejected() throws IOException {
        try (Directory dir = index(TestData.slideExample()); DirectoryReader reader = DirectoryReader.open(dir)) {
            assertThrows(IllegalArgumentException.class, () -> new MergeListSearcher(reader).search(q("Roma"), 0));
            assertThrows(IllegalArgumentException.class, () -> new LuceneQuerySearcher(reader).search(q("Roma"), -1));
        }
    }

    @Test
    void excludesTheQueryTable() throws IOException {
        try (Directory dir = index(TestData.slideExample()); DirectoryReader reader = DirectoryReader.open(dir)) {
            SearchResult r = new MergeListSearcher(reader).search(q("Roma", "La Spezia", "Milano"), 2, "X1");
            assertEquals(List.of("X73", "X11"), r.hits().stream().map(JoinResult::tableId).toList());
            SearchResult none = new MergeListSearcher(reader).search(q("Roma"), 2, "does-not-exist");
            assertEquals(2, none.hits().size());
        }
        // tabella con più di 8 colonne per esercitare la crescita del buffer in docsWithTerm
        List<it.uniroma3.idd.jts.model.Column> wideCols = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            wideCols.add(new it.uniroma3.idd.jts.model.Column("WIDE", i, "c" + i, List.of("Roma", "v" + i)));
        }
        Table wide = new Table("WIDE", "ctx", 2, wideCols);
        Table other = TestData.singleColumn("OTHER", "Roma");
        try (Directory dir = index(List.of(wide, other)); DirectoryReader reader = DirectoryReader.open(dir)) {
            SearchResult r = new MergeListSearcher(reader).search(q("Roma"), 5, "WIDE");
            assertEquals(List.of("OTHER"), r.hits().stream().map(JoinResult::tableId).toList());
            assertEquals(1, r.candidates());
        }
    }

    @Test
    void ignoresDeletedColumnsAcrossSegments() throws IOException {
        Directory dir = new ByteBuffersDirectory();
        try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard())) {
            List<Table> tables = TestData.slideExample();
            for (Table t : tables) {
                w.addTable(t);
                w.commit(); // un segmento per tabella
            }
            w.deleteTable("X73");
            w.addTable(TestData.singleColumn("Y", "solo-y"));
            w.commit();
        }
        try (DirectoryReader reader = DirectoryReader.open(dir)) {
            assertTrue(reader.leaves().size() > 1);
            for (JoinSearcher s : List.of(new MergeListSearcher(reader),
                    new MergeListSearcher(reader, MergeListSearcher.Counts.HASH_MAP), new LuceneQuerySearcher(reader))) {
                SearchResult r = s.search(q("Roma", "La Spezia", "Milano"), 3);
                assertEquals(List.of("X1", "X11", "X45"), r.hits().stream().map(JoinResult::tableId).toList(), s.name());
                assertEquals(21, r.postingsRead() - (s instanceof LuceneQuerySearcher ? 3 : 0), s.name());
                assertEquals(3, s.search(q("Roma", "La Spezia", "Milano"), 3, "X73").hits().size(), s.name());
                SearchResult excluded = s.search(q("Roma"), 10, "X1");
                assertTrue(excluded.hits().stream().noneMatch(h -> h.tableId().equals("X1")));
            }
        }
        dir.close();
    }

    /** MergeList, Lucene e brute force devono restituire esattamente gli stessi risultati. */
    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 42, 2026})
    void agreesWithBruteForceAndLucene(long seed) throws IOException {
        List<Table> tables = TestData.random(seed, 120, 60);
        BruteForceSearcher brute = new BruteForceSearcher(TableSource.of(tables), Normalizers.standard(), 1);
        try (Directory dir = index(tables); DirectoryReader reader = DirectoryReader.open(dir)) {
            assertEquals(brute.size(), reader.numDocs());
            List<JoinSearcher> searchers = List.of(new MergeListSearcher(reader),
                    new MergeListSearcher(reader, MergeListSearcher.Counts.HASH_MAP), new LuceneQuerySearcher(reader));
            Random rnd = new Random(seed);
            for (int i = 0; i < 40; i++) {
                Set<String> query = new LinkedHashSet<>();
                int size = 1 + rnd.nextInt(20);
                for (int j = 0; j < size; j++) {
                    query.add("v" + rnd.nextInt(80)); // alcuni token non esistono
                }
                int k = 1 + rnd.nextInt(15);
                String exclude = rnd.nextBoolean() ? "T" + rnd.nextInt(120) : null;
                SearchResult expected = brute.search(query, k, exclude);
                for (JoinSearcher s : searchers) {
                    SearchResult actual = s.search(query, k, exclude);
                    assertEquals(expected.hits(), actual.hits(), s.name() + " query " + query);
                    assertEquals(expected.tokensFound(), actual.tokensFound(), s.name());
                    assertEquals(expected.postingsRead(), actual.postingsRead(), s.name());
                }
                assertEquals(expected.candidates(),
                        searchers.getFirst().search(query, k, exclude).candidates());
            }
        }
    }

    @Test
    void bruteForceDefaultsAndStats() throws IOException {
        BruteForceSearcher brute = new BruteForceSearcher(TableSource.of(TestData.slideExample()),
                Normalizers.standard(), 0);
        assertEquals("BruteForce", brute.name());
        SearchResult r = brute.search(q("Roma", "Vienna"), 2);
        assertEquals(1, r.tokensFound());
        assertEquals(8, r.postingsRead());
        assertEquals(8, r.candidates());
        assertEquals(2, r.hits().size());
        assertThrows(IllegalArgumentException.class, () -> brute.search(q("Roma"), 0));
        BruteForceSearcher strict = new BruteForceSearcher(TableSource.of(TestData.slideExample()),
                Normalizers.standard(), 4);
        assertEquals(List.of("X1#0", "X73#0"),
                new ArrayList<>(strict.search(q("Roma"), 5).hits().stream().map(JoinResult::columnId).toList()));
    }

    @Test
    void luceneSearcherName() throws IOException {
        try (Directory dir = index(TestData.slideExample()); DirectoryReader reader = DirectoryReader.open(dir)) {
            assertEquals("LuceneBooleanQuery", new LuceneQuerySearcher(reader).name());
        }
    }

    @Test
    void arrayCountsGrowsTouchedListAndResets() {
        Set2Count.ArrayCounts counts = new Set2Count.ArrayCounts(5000);
        for (int d = 0; d < 3000; d++) {
            counts.increment(d);
        }
        counts.increment(7);
        assertEquals(3000, counts.size());
        assertEquals(List.of(new TopK.Hit(7, 2), new TopK.Hit(0, 1)), counts.top(2));
        counts.reset();
        assertEquals(0, counts.size());
        assertTrue(counts.top(3).isEmpty());
        counts.increment(4);
        assertEquals(List.of(new TopK.Hit(4, 1)), counts.top(3));
    }

    @Test
    void heapKeepsBestCandidatesWithDeterministicTies() {
        TopK top = new TopK(2);
        top.offer(5, 1);
        top.offer(3, 1);
        top.offer(9, 1);  // pari overlap, docId maggiore: scartato
        top.offer(1, 1);  // pari overlap, docId minore: entra
        top.offer(8, 0);  // overlap minore: scartato
        top.offer(9, 4);  // overlap maggiore: entra
        assertEquals(List.of(new TopK.Hit(9, 4), new TopK.Hit(1, 1)), top.results());
        Set2Count none = new Set2Count.HashMapCounts();
        none.reset();
        assertEquals(0, none.size());
    }

    @Test
    void joinResultMetricsHandleEmptySets() {
        JoinResult empty = new JoinResult("c", "t", 0, "", "", 0, 0, 0);
        assertEquals(0.0, empty.containment());
        assertEquals(0.0, empty.jaccard());
    }
}
