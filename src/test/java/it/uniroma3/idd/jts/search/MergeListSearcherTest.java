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
                    new MergeListSearcher(reader, MergeListSearcher.Counts.HASH_MAP),
                    new MergeOptSearcher(reader), new LuceneQuerySearcher(reader))) {
                SearchResult r = s.search(q("Roma", "La Spezia", "Milano"), 3);
                assertEquals(List.of("X1", "X11", "X45"), r.hits().stream().map(JoinResult::tableId).toList(), s.name());
                if (!(s instanceof MergeOptSearcher)) {
                    assertEquals(21, r.postingsRead() - (s instanceof LuceneQuerySearcher ? 3 : 0), s.name());
                }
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
                    new MergeListSearcher(reader, MergeListSearcher.Counts.HASH_MAP),
                    new MergeOptSearcher(reader), new LuceneQuerySearcher(reader));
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
                    if (s instanceof MergeOptSearcher) {
                        assertTrue(actual.postingsRead() <= expected.postingsRead(), s.name());
                    } else {
                        assertEquals(expected.postingsRead(), actual.postingsRead(), s.name());
                    }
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
    void mergeOptPrunesLongPostingListsWithExactResults() throws IOException {
        List<Table> tables = new ArrayList<>();
        // 3 tabelle ad alto overlap sui token rari r1, r2, r3
        tables.add(TestData.singleColumn("TOP1", "r1", "r2", "r3", "common"));
        tables.add(TestData.singleColumn("TOP2", "r1", "r2", "r3"));
        tables.add(TestData.singleColumn("TOP3", "r1", "r2", "r3", "common"));
        // 50 tabelle che contengono solo il token iper-frequente "common"
        for (int i = 0; i < 50; i++) {
            tables.add(TestData.singleColumn("NOISE" + i, "common", "x" + i));
        }
        try (Directory dir = index(tables); DirectoryReader reader = DirectoryReader.open(dir)) {
            MergeListSearcher full = new MergeListSearcher(reader);
            MergeOptSearcher opt = new MergeOptSearcher(reader);
            assertEquals("MergeOpt", opt.name());
            Set<String> query = q("r1", "r2", "r3", "common");
            SearchResult expected = full.search(query, 2);
            SearchResult actual = opt.search(query, 2);
            assertEquals(expected.hits(), actual.hits());
            assertTrue(actual.postingsRead() < expected.postingsRead(),
                    "MergeOpt deve leggere meno postings di MergeList");
            assertTrue(opt.search(q("inesistente"), 2).hits().isEmpty());
            assertTrue(opt.search(Set.of(), 2).hits().isEmpty());
        }
    }

    @Test
    void mergeOptMultiSegmentPruningAndBufferGrowth() throws IOException {
        Directory dir = new ByteBuffersDirectory();
        List<Table> seg1 = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            List<String> vals = new ArrayList<>();
            vals.add("heavy");
            if (i < 2) {
                vals.addAll(List.of("rare1", "rare2", "rare3", "heavy_early"));
            }
            seg1.add(TestData.singleColumn("S1_" + i, vals.toArray(String[]::new)));
        }
        List<Table> seg2 = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            seg2.add(TestData.singleColumn("S2_" + i, "heavy_early"));
        }
        Table seg3 = TestData.singleColumn("S3_0", "rare1", "rare2", "rare3", "heavy_early", "only_s3");
        Table seg3Del = TestData.singleColumn("S3_DEL", "rare1", "rare2", "rare3", "heavy");

        try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard())) {
            for (Table t : seg1) {
                w.addTable(t);
            }
            w.commit();
            for (Table t : seg2) {
                w.addTable(t);
            }
            w.commit();
            w.addTable(seg3);
            w.addTable(seg3Del);
            w.commit();
            w.deleteTable("S3_DEL");
            w.commit();
        }
        try (DirectoryReader reader = DirectoryReader.open(dir)) {
            MergeListSearcher ml = new MergeListSearcher(reader);
            MergeOptSearcher opt = new MergeOptSearcher(reader);
            Set<String> query = new LinkedHashSet<>(List.of("rare1", "rare2", "rare3", "heavy_early", "heavy"));
            SearchResult expected = ml.search(query, 2, "S1_0");
            SearchResult actual = opt.search(query, 2, "S1_0");
            assertEquals(expected.hits(), actual.hits());
            assertTrue(actual.postingsRead() < expected.postingsRead());
        }
        dir.close();

        // 4 segmenti distinti: seg1 (attivi), seg2 (vuoto per active -> start==pos), seg3 (attivo senza "heavy" -> !seekExact), seg4 (dopo ultimo attivo -> pos==active.length)
        Directory dir4 = new ByteBuffersDirectory();
        try (ColumnIndexWriter w = new ColumnIndexWriter(dir4, Normalizers.standard())) {
            w.addTable(TestData.singleColumn("A1", "r1", "r2", "r3", "heavy"));
            w.addTable(TestData.singleColumn("A2", "r1", "r2", "r3", "heavy"));
            w.commit();
            w.addTable(TestData.singleColumn("MID", "other"));
            w.commit();
            w.addTable(TestData.singleColumn("A3", "r1", "r2", "r3"));
            w.commit();
            for (int i = 0; i < 30; i++) {
                w.addTable(TestData.singleColumn("TAIL" + i, "heavy"));
            }
            w.commit();
        }
        try (DirectoryReader r4 = DirectoryReader.open(dir4)) {
            assertEquals(4, r4.leaves().size());
            Set<String> q4 = new LinkedHashSet<>(List.of("r1", "r2", "r3", "heavy"));
            assertEquals(new MergeListSearcher(r4).search(q4, 2).hits(),
                    new MergeOptSearcher(r4).search(q4, 2).hits());
        }
        dir4.close();

        // > 256 candidati attivi (crescita active[]), > 1024 toccati (crescita touched[]), > 64 token (crescita hist[])
        List<Table> large = new ArrayList<>();
        for (int i = 0; i < 1100; i++) {
            if (i < 300) {
                large.add(TestData.singleColumn("L" + i, "r1", "r2", "r3", "common0", "common1"));
            } else {
                large.add(TestData.singleColumn("L" + i, "common0", "common1"));
            }
        }
        try (Directory largeDir = index(large); DirectoryReader lr = DirectoryReader.open(largeDir)) {
            Set<String> bigQuery = new LinkedHashSet<>(List.of("r1", "r2", "r3"));
            for (int t = 0; t < 70; t++) {
                bigQuery.add("common" + t);
            }
            MergeOptSearcher largeOpt = new MergeOptSearcher(lr);
            MergeListSearcher largeMl = new MergeListSearcher(lr);
            assertEquals(largeMl.search(bigQuery, 5).hits(), largeOpt.search(bigQuery, 5).hits());
        }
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
    void smallestColumnTieBreakerPrefersSmallerColumnOnEqualOverlap() throws IOException {
        List<Table> tables = List.of(
                TestData.singleColumn("BIG", "roma", "milano", "x1", "x2", "x3"),
                TestData.singleColumn("SMALL_B", "roma", "milano"),
                TestData.singleColumn("SMALL_A", "roma", "milano"),
                TestData.singleColumn("SMALL_C", "roma", "milano"),
                TestData.singleColumn("SINGLE", "roma"));
        try (Directory dir = index(tables); DirectoryReader reader = DirectoryReader.open(dir)) {
            MergeListSearcher mlDoc = new MergeListSearcher(reader, MergeListSearcher.Counts.ARRAY,
                    TieBreaker.DOC_ID);
            MergeOptSearcher optDoc = new MergeOptSearcher(reader, TieBreaker.DOC_ID);
            assertEquals("MergeList", mlDoc.name());
            assertEquals("MergeOpt", optDoc.name());

            MergeListSearcher mlSmall = new MergeListSearcher(reader, MergeListSearcher.Counts.ARRAY,
                    TieBreaker.SMALLEST_COLUMN);
            MergeOptSearcher optSmall = new MergeOptSearcher(reader, TieBreaker.SMALLEST_COLUMN);
            MergeListSearcher hashSmall = new MergeListSearcher(reader, MergeListSearcher.Counts.HASH_MAP,
                    TieBreaker.SMALLEST_COLUMN);
            assertEquals("MergeList-SmallCol", mlSmall.name());
            assertEquals("MergeOpt-SmallCol", optSmall.name());

            Set<String> query = q("roma", "milano", "napoli");
            SearchResult r = mlSmall.search(query, 2);
            assertEquals(List.of("SMALL_B", "SMALL_A"), r.hits().stream().map(JoinResult::tableId).toList());
            assertEquals(r.hits(), optSmall.search(query, 2).hits());
            assertEquals(r.hits(), hashSmall.search(query, 2).hits());
            // overlap differente (SINGLE ha overlap=1 vs SMALL_* overlap=2) con k=5
            assertEquals(5, mlSmall.search(query, 5).hits().size());
        }
        // segmento privo di DocValues SIZE: copre ramo dv == null in ColumnSizes.load
        try (Directory noDvDir = new ByteBuffersDirectory()) {
            try (org.apache.lucene.index.IndexWriter iw = new org.apache.lucene.index.IndexWriter(
                    noDvDir, new org.apache.lucene.index.IndexWriterConfig())) {
                org.apache.lucene.document.Document doc = new org.apache.lucene.document.Document();
                doc.add(new org.apache.lucene.document.StringField("id", "raw#0",
                        org.apache.lucene.document.Field.Store.YES));
                iw.addDocument(doc);
                iw.commit();
            }
            try (DirectoryReader r = DirectoryReader.open(noDvDir)) {
                assertEquals(1, ColumnSizes.load(r).length);
            }
        }
    }

    @Test
    void sameTypeFilterAndTieBreakerParse() throws IOException {
        assertEquals(TieBreaker.DOC_ID, TieBreaker.parse("docid"));
        assertEquals(TieBreaker.SMALLEST_COLUMN, TieBreaker.parse("size"));
        assertThrows(IllegalArgumentException.class, () -> TieBreaker.parse("bad"));

        List<Table> tables = List.of(
                TestData.singleColumn("NUM_COL", "1", "2", "3"),
                TestData.singleColumn("TEXT_COL", "1", "2", "a", "b", "c"));
        try (Directory dir = index(tables); DirectoryReader reader = DirectoryReader.open(dir)) {
            MergeListSearcher mlSame = new MergeListSearcher(reader, MergeListSearcher.Counts.ARRAY,
                    TieBreaker.SMALLEST_COLUMN, true);
            MergeOptSearcher optSame = new MergeOptSearcher(reader, TieBreaker.SMALLEST_COLUMN, true);
            assertEquals("MergeList-SmallCol-SameType", mlSame.name());
            assertEquals("MergeOpt-SmallCol-SameType", optSame.name());

            Set<String> numQuery = q("1", "2");
            SearchResult r = mlSame.search(numQuery, 5);
            assertEquals(List.of("NUM_COL"), r.hits().stream().map(JoinResult::tableId).toList());
            assertEquals(r.hits(), optSame.search(numQuery, 5).hits());
            assertEquals(List.of("NUM_COL"),
                    new MergeListSearcher(reader, MergeListSearcher.Counts.HASH_MAP, TieBreaker.DOC_ID, true)
                            .search(numQuery, 5).hits().stream().map(JoinResult::tableId).toList());
        }

        // segmento privo di DocValues TYPE: copre dv == null e fallback actual < 0 in ColumnTypes
        try (Directory noTypeDir = new ByteBuffersDirectory()) {
            try (org.apache.lucene.index.IndexWriter iw = new org.apache.lucene.index.IndexWriter(
                    noTypeDir, new org.apache.lucene.index.IndexWriterConfig())) {
                org.apache.lucene.document.Document doc = new org.apache.lucene.document.Document();
                doc.add(new org.apache.lucene.document.StringField(it.uniroma3.idd.jts.index.IndexFields.ID, "raw#0",
                        org.apache.lucene.document.Field.Store.YES));
                doc.add(new org.apache.lucene.document.StringField(it.uniroma3.idd.jts.index.IndexFields.TABLE, "raw",
                        org.apache.lucene.document.Field.Store.YES));
                doc.add(new org.apache.lucene.document.StoredField(it.uniroma3.idd.jts.index.IndexFields.COLUMN, 0));
                doc.add(new org.apache.lucene.document.StoredField(it.uniroma3.idd.jts.index.IndexFields.HEADER, "h"));
                doc.add(new org.apache.lucene.document.StoredField(it.uniroma3.idd.jts.index.IndexFields.CONTEXT, "c"));
                doc.add(new org.apache.lucene.document.StoredField(it.uniroma3.idd.jts.index.IndexFields.SIZE, 1));
                doc.add(new org.apache.lucene.document.StringField(it.uniroma3.idd.jts.index.IndexFields.VALUES, "1",
                        org.apache.lucene.document.Field.Store.NO));
                iw.addDocument(doc);
                iw.commit();
            }
            try (DirectoryReader r = DirectoryReader.open(noTypeDir)) {
                MergeListSearcher fallback = new MergeListSearcher(r, MergeListSearcher.Counts.ARRAY,
                        TieBreaker.DOC_ID, true);
                assertEquals(1, fallback.search(q("1", "2"), 5).hits().size());
            }
        }
    }

    @Test
    void joinResultMetricsHandleEmptySets() {
        JoinResult empty = new JoinResult("c", "t", 0, "", "", 0, 0, 0);
        assertEquals(0.0, empty.containment());
        assertEquals(0.0, empty.jaccard());
    }
}
