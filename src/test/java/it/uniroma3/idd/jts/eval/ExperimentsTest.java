package it.uniroma3.idd.jts.eval;

import it.uniroma3.idd.jts.TestData;
import it.uniroma3.idd.jts.eval.QuerySampler.QueryColumn;
import it.uniroma3.idd.jts.index.ColumnIndexWriter;
import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.Normalizers;
import it.uniroma3.idd.jts.search.BruteForceSearcher;
import it.uniroma3.idd.jts.search.JoinResult;
import it.uniroma3.idd.jts.search.JoinSearcher;
import it.uniroma3.idd.jts.search.LuceneQuerySearcher;
import it.uniroma3.idd.jts.search.MergeListSearcher;
import it.uniroma3.idd.jts.search.SearchResult;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExperimentsTest {

    private final List<Table> tables = TestData.random(7, 150, 50);
    private Directory dir;
    private DirectoryReader reader;

    @BeforeEach
    void setUp() throws IOException {
        dir = new ByteBuffersDirectory();
        try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard())) {
            w.addAll(TableSource.of(tables), 0, n -> { });
            w.deleteTable("T0"); // il campionatore deve saltare i documenti cancellati
        }
        reader = DirectoryReader.open(dir);
    }

    @AfterEach
    void tearDown() throws IOException {
        reader.close();
        dir.close();
    }

    @Test
    void samplerIsReproducibleAndRespectsSizes() throws IOException {
        List<QueryColumn> a = QuerySampler.sample(reader, 30, 3, 8, 1);
        List<QueryColumn> b = QuerySampler.sample(reader, 30, 3, 8, 1);
        assertEquals(a, b);
        assertEquals(30, a.size());
        assertTrue(a.stream().allMatch(q -> q.tokens().size() >= 3 && q.tokens().size() <= 8));
        assertTrue(a.stream().noneMatch(q -> q.tableId().equals("T0")));
        assertTrue(QuerySampler.sample(reader, 10, 1000, 2000, 1).isEmpty());
        int all = QuerySampler.sample(reader, Integer.MAX_VALUE / 2, 1, 1000, 3).size();
        assertEquals(reader.numDocs(), all);
    }

    @Test
    void samplerSkipsIndexesWithoutTokens() throws IOException {
        try (Directory d = new ByteBuffersDirectory()) {
            try (ColumnIndexWriter w = new ColumnIndexWriter(d, Normalizers.standard(), true, 1, false)) {
                w.addAll(TableSource.of(tables), 0, n -> { });
            }
            try (DirectoryReader r = DirectoryReader.open(d)) {
                assertTrue(QuerySampler.sample(r, 5, 1, 100, 1).isEmpty());
            }
        }
    }

    @Test
    void correctnessIsPerfectForMergeList() throws IOException {
        BruteForceSearcher brute = new BruteForceSearcher(TableSource.of(tables.subList(1, tables.size())),
                Normalizers.standard(), 1);
        List<QueryColumn> queries = QuerySampler.sample(reader, 40, 1, 100, 5);
        Experiments.Report r = Experiments.correctness(brute,
                List.of(new MergeListSearcher(reader), new LuceneQuerySearcher(reader)), queries, 5);
        Map<?, ?> searchers = (Map<?, ?>) r.summary().get("searchers");
        for (String name : List.of("MergeList", "LuceneBooleanQuery")) {
            Map<?, ?> m = (Map<?, ?>) searchers.get(name);
            assertEquals(1.0, m.get("exactMatchRate"), name);
            assertEquals(1.0, m.get("overlapMatchRate"), name);
            assertEquals(1.0, m.get("meanPrecisionAtK"), name);
        }
        assertEquals(80, r.rows().size());
        assertEquals(6, r.csvHeader().size());
    }

    @Test
    void correctnessDetectsAWrongSearcher() throws IOException {
        JoinSearcher wrong = new JoinSearcher() {
            @Override
            public SearchResult search(Set<String> q, int k, String exclude) {
                return new SearchResult(List.of(new JoinResult("x#0", "x", 0, "", "", 0, 1, q.size())),
                        q.size(), 0, 0, 0, 1);
            }

            @Override
            public String name() {
                return "Wrong";
            }
        };
        List<QueryColumn> queries = QuerySampler.sample(reader, 10, 1, 100, 5);
        Experiments.Report r = Experiments.correctness(new MergeListSearcher(reader), List.of(wrong), queries, 3);
        Map<?, ?> m = (Map<?, ?>) ((Map<?, ?>) r.summary().get("searchers")).get("Wrong");
        assertEquals(0.0, m.get("exactMatchRate"));
        assertEquals(0.0, m.get("meanPrecisionAtK"));

        Experiments.Report empty = Experiments.correctness(new MergeListSearcher(reader), List.of(wrong), List.of(), 3);
        Map<?, ?> e = (Map<?, ?>) ((Map<?, ?>) empty.summary().get("searchers")).get("Wrong");
        assertEquals(0.0, e.get("exactMatchRate"));
        assertEquals(0.0, e.get("meanPrecisionAtK"));
    }

    @Test
    void precisionWhenReferenceHasNoResults() {
        SearchResult none = new SearchResult(List.of(), 1, 0, 0, 0, 1);
        SearchResult some = new SearchResult(List.of(new JoinResult("a#0", "a", 0, "", "", 1, 1, 1)), 1, 1, 1, 1, 1);
        assertEquals(1.0, Experiments.precisionAtK(none, Integer.MAX_VALUE, 0));
        assertEquals(0.0, Experiments.precisionAtK(some, Integer.MAX_VALUE, 0));
        assertEquals(1.0, Experiments.precisionAtK(some, 1, 1));
    }

    @Test
    void efficiencyAndLatencyVsK() throws IOException {
        List<QueryColumn> queries = QuerySampler.sample(reader, 20, 1, 100, 9);
        List<JoinSearcher> searchers = List.of(new MergeListSearcher(reader), new LuceneQuerySearcher(reader));
        Experiments.Report r = Experiments.efficiency(searchers, queries, 10, 5);
        assertEquals(40, r.rows().size());
        assertEquals(20, r.summary().get("queries"));
        Map<?, ?> lat = (Map<?, ?>) r.summary().get("latencyMicros");
        assertTrue(lat.containsKey("MergeList") && lat.containsKey("LuceneBooleanQuery"));
        Map<?, ?> buckets = (Map<?, ?>) ((Map<?, ?>) r.summary().get("latencyMicrosByQuerySize")).get("MergeList");
        assertFalse(buckets.isEmpty());

        Map<String, Object> vsK = Experiments.latencyVsK(searchers, queries, new int[]{1, 10});
        assertEquals(Set.of("1", "10"), ((Map<?, ?>) vsK.get("MergeList")).keySet());

        Experiments.Report warmupLarger = Experiments.efficiency(searchers, queries.subList(0, 2), 3, 100);
        assertEquals(4, warmupLarger.rows().size());
    }

    @Test
    void bucketsCoverAllSizes() {
        assertEquals("1-5", Experiments.bucket(1));
        assertEquals("1-5", Experiments.bucket(5));
        assertEquals("6-10", Experiments.bucket(6));
        assertEquals("101-500", Experiments.bucket(500));
        assertEquals(">500", Experiments.bucket(100_000));
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < Experiments.SIZE_BUCKETS.length; i++) {
            labels.add(Experiments.bucketLabel(i));
        }
        assertEquals(List.of("1-5", "6-10", "11-20", "21-50", "51-100", "101-500", ">500"), labels);
    }

    @Test
    void effectivenessMetrics() throws IOException {
        List<QueryColumn> queries = new ArrayList<>(QuerySampler.sample(reader, 25, 1, 100, 11));
        queries.add(new QueryColumn("none#0", "none", "", Set.of("does-not-exist")));
        queries.add(new QueryColumn("blank#0", "blank", "", Set.of("v1")));
        Experiments.Report r = Experiments.effectiveness(new MergeListSearcher(reader), queries, 5);
        Map<String, Object> s = r.summary();
        assertEquals(27, s.get("queries"));
        assertEquals(26.0 / 27, (double) s.get("queriesWithResults"), 1e-9);
        assertTrue((double) s.get("headerAgreementAt1") >= 0);
        assertEquals(27, r.rows().size());
        assertTrue((double) s.get("containmentAt1Eq100") <= (double) s.get("containmentAt1GE50"));

        // header non confrontabili / diversi
        JoinSearcher fixed = new JoinSearcher() {
            @Override
            public SearchResult search(Set<String> q, int k, String exclude) {
                return new SearchResult(List.of(new JoinResult("a#0", "a", 0, " City ", "", 1, 2, 2)), 2, 1, 1, 1, 1);
            }

            @Override
            public String name() {
                return "Fixed";
            }
        };
        List<QueryColumn> hq = List.of(
                new QueryColumn("q#0", "q", "city", Set.of("x", "y")),
                new QueryColumn("q#1", "q", "name", Set.of("x", "y")));
        Map<String, Object> hs = Experiments.effectiveness(fixed, hq, 1).summary();
        assertEquals(0.5, hs.get("headerAgreementAt1"));
        assertEquals(1.0, hs.get("containmentAt1GE50"));
        assertEquals(0.0, hs.get("containmentAt1Eq100"));
        JoinSearcher blankHeader = new JoinSearcher() {
            @Override
            public SearchResult search(Set<String> q, int k, String exclude) {
                return new SearchResult(List.of(new JoinResult("a#0", "a", 0, "", "", 2, 2, 2)), 2, 1, 1, 1, 1);
            }

            @Override
            public String name() {
                return "Blank";
            }
        };
        Map<String, Object> bs = Experiments.effectiveness(blankHeader, hq, 1).summary();
        assertEquals(0, bs.get("headerComparableQueries"));
        assertEquals(1.0, bs.get("containmentAt1Eq100"));

        assertTrue(Experiments.headersMatchNormalized("Author(s)", "Author"));
        assertTrue(Experiments.headersMatchNormalized("Home Club", "Club"));
        assertTrue(Experiments.headersMatchNormalized("0 vs 0", "0"));
        assertFalse(Experiments.headersMatchNormalized("Votes", "Acres"));
        assertFalse(Experiments.headersMatchNormalized("---", "City"));
        assertFalse(Experiments.headersMatchNormalized("City", "---"));
    }

    @Test
    void evaluationSuiteRunsWithAndWithoutData(@TempDir Path tmp) throws IOException {
        Path indexDir = tmp.resolve("idx");
        Path toy = TestData.resource("toy");
        try (Directory fs = FSDirectory.open(indexDir);
             ColumnIndexWriter w = new ColumnIndexWriter(fs, Normalizers.standard())) {
            w.addAll(TableSource.open(toy), 0, n -> { });
        }
        List<String> logs = new ArrayList<>();
        EvaluationSuite.Result withData = EvaluationSuite.run(
                new EvaluationSuite.Config(indexDir, 3, 10, 2, 1000, 42, 2, toy, 6),
                Normalizers.standard(), logs::add, n -> { });
        assertEquals(5, withData.csvFiles().size());
        assertTrue(withData.summary().containsKey("correctnessBruteForce"));
        assertTrue(withData.summary().containsKey("effectivenessAblation"));

        EvaluationSuite.Result noData = EvaluationSuite.run(
                new EvaluationSuite.Config(indexDir, 3, 3, 2, 1000, 42, 1, null, 6),
                Normalizers.standard(), logs::add, n -> { });
        assertEquals(4, noData.csvFiles().size());
        assertFalse(noData.summary().containsKey("correctnessBruteForce"));
    }
}
