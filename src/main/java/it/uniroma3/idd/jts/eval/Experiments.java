package it.uniroma3.idd.jts.eval;

import it.uniroma3.idd.jts.eval.QuerySampler.QueryColumn;
import it.uniroma3.idd.jts.search.JoinResult;
import it.uniroma3.idd.jts.search.JoinSearcher;
import it.uniroma3.idd.jts.search.SearchResult;
import it.uniroma3.idd.jts.stats.Histogram;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Esperimenti di valutazione. Ogni metodo restituisce un report (mappa serializzabile in JSON)
 * e, dove utile, le righe per-query da salvare in CSV.
 */
public final class Experiments {

    /** Estremi superiori (inclusi) delle fasce di |Q| usate nei report di efficienza. */
    static final int[] SIZE_BUCKETS = {5, 10, 20, 50, 100, 500, Integer.MAX_VALUE};

    private Experiments() {
    }

    /** Report con righe per-query (per CSV) e riassunto. */
    public record Report(Map<String, Object> summary, List<String> csvHeader, List<List<Object>> rows) {
    }

    private static final class CorrectnessAcc {
        private int exact;
        private int overlapSeq;
        private double precision;

        void record(boolean same, boolean sameOverlaps, double p) {
            exact += same ? 1 : 0;
            overlapSeq += sameOverlaps ? 1 : 0;
            precision += p;
        }

        Map<String, Object> toMap(int total) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("exactMatchRate", rate(exact, total));
            m.put("overlapMatchRate", rate(overlapSeq, total));
            m.put("meanPrecisionAtK", rate(precision, total));
            return m;
        }
    }

    // ------------------------------------------------------------------ correttezza

    /** Confronta ogni searcher candidato con il riferimento (ground truth). */
    public static Report correctness(JoinSearcher reference, List<JoinSearcher> candidates,
                                     List<QueryColumn> queries, int k) throws IOException {
        Map<String, CorrectnessAcc> acc = new LinkedHashMap<>();
        candidates.forEach(c -> acc.put(c.name(), new CorrectnessAcc()));
        List<List<Object>> rows = new ArrayList<>();
        for (QueryColumn q : queries) {
            SearchResult expected = reference.search(q.tokens(), k, q.tableId());
            List<Integer> expectedOverlaps = overlaps(expected);
            int threshold = expectedOverlaps.isEmpty() ? Integer.MAX_VALUE : expectedOverlaps.getLast();
            for (JoinSearcher c : candidates) {
                SearchResult actual = c.search(q.tokens(), k, q.tableId());
                boolean same = expected.hits().equals(actual.hits());
                boolean sameOverlaps = expectedOverlaps.equals(overlaps(actual));
                double p = precisionAtK(actual, threshold, expected.hits().size());
                acc.get(c.name()).record(same, sameOverlaps, p);
                rows.add(List.of(q.columnId(), q.tokens().size(), c.name(), same, sameOverlaps, p));
            }
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("reference", reference.name());
        summary.put("queries", queries.size());
        summary.put("k", k);
        Map<String, Object> per = new LinkedHashMap<>();
        acc.forEach((name, a) -> per.put(name, a.toMap(queries.size())));
        summary.put("searchers", per);
        return new Report(summary, List.of("query", "querySize", "searcher", "exactMatch", "overlapMatch",
                "precisionAtK"), rows);
    }

    static double precisionAtK(SearchResult actual, int threshold, int expectedSize) {
        if (expectedSize == 0) {
            return actual.hits().isEmpty() ? 1.0 : 0.0;
        }
        long good = actual.hits().stream().filter(h -> h.overlap() >= threshold).count();
        return (double) Math.min(good, expectedSize) / expectedSize;
    }

    private static List<Integer> overlaps(SearchResult r) {
        return r.hits().stream().map(JoinResult::overlap).toList();
    }

    private static double rate(double sum, int total) {
        return total == 0 ? 0 : sum / total;
    }

    // ------------------------------------------------------------------ efficienza

    /** Misura i tempi di risposta di ogni searcher su ogni query (dopo {@code warmup} query). */
    public static Report efficiency(List<JoinSearcher> searchers, List<QueryColumn> queries, int k, int warmup)
            throws IOException {
        for (int i = 0; i < Math.min(warmup, queries.size()); i++) {
            for (JoinSearcher s : searchers) {
                s.search(queries.get(i).tokens(), k, queries.get(i).tableId());
            }
        }
        Map<String, Histogram> latencyMicros = new LinkedHashMap<>();
        Map<String, Map<String, Histogram>> byBucket = new LinkedHashMap<>();
        searchers.forEach(s -> {
            latencyMicros.put(s.name(), new Histogram());
            byBucket.put(s.name(), new LinkedHashMap<>());
        });
        Histogram postings = new Histogram();
        Histogram candidates = new Histogram();
        Histogram querySizes = new Histogram();
        List<List<Object>> rows = new ArrayList<>();
        for (QueryColumn q : queries) {
            querySizes.add(q.tokens().size());
            for (JoinSearcher s : searchers) {
                SearchResult r = s.search(q.tokens(), k, q.tableId());
                long micros = r.elapsedNanos() / 1000;
                latencyMicros.get(s.name()).add(micros);
                byBucket.get(s.name()).computeIfAbsent(bucket(q.tokens().size()), b -> new Histogram()).add(micros);
                if (s == searchers.getFirst()) {
                    postings.add(r.postingsRead());
                    candidates.add(r.candidates());
                }
                rows.add(List.of(q.columnId(), q.tokens().size(), s.name(), r.tokensFound(), r.postingsRead(),
                        r.candidates(), String.format(Locale.ROOT, "%.3f", r.elapsedMillis())));
            }
        }
        return new Report(efficiencySummary(queries.size(), k, querySizes, postings, candidates, latencyMicros, byBucket),
                List.of("query", "querySize", "searcher", "tokensFound", "postingsRead", "candidates", "millis"), rows);
    }

    private static Map<String, Object> efficiencySummary(int numQueries, int k, Histogram querySizes,
                                                         Histogram postings, Histogram candidates,
                                                         Map<String, Histogram> latencyMicros,
                                                         Map<String, Map<String, Histogram>> byBucket) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("queries", numQueries);
        summary.put("k", k);
        summary.put("querySize", querySizes.summary());
        summary.put("postingsRead", postings.summary());
        summary.put("candidates", candidates.summary());
        Map<String, Object> lat = new LinkedHashMap<>();
        latencyMicros.forEach((name, h) -> lat.put(name, h.summary()));
        summary.put("latencyMicros", lat);
        Map<String, Object> buckets = new LinkedHashMap<>();
        byBucket.forEach((name, m) -> buckets.put(name, orderedBuckets(m)));
        summary.put("latencyMicrosByQuerySize", buckets);
        return summary;
    }

    private static Map<String, Object> orderedBuckets(Map<String, Histogram> map) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < SIZE_BUCKETS.length; i++) {
            String label = bucketLabel(i);
            if (map.containsKey(label)) {
                out.put(label, map.get(label).summary());
            }
        }
        return out;
    }

    /** Latenza media (µs) di ogni searcher al variare di k. */
    public static Map<String, Object> latencyVsK(List<JoinSearcher> searchers, List<QueryColumn> queries,
                                                 int[] ks) throws IOException {
        Map<String, Object> result = new LinkedHashMap<>();
        for (JoinSearcher s : searchers) {
            Map<String, Object> perK = new LinkedHashMap<>();
            for (int k : ks) {
                Histogram h = new Histogram();
                for (QueryColumn q : queries) {
                    h.add(s.search(q.tokens(), k, q.tableId()).elapsedNanos() / 1000);
                }
                perK.put(String.valueOf(k), h.summary());
            }
            result.put(s.name(), perK);
        }
        return result;
    }

    static String bucket(int size) {
        int i = 0;
        while (size > SIZE_BUCKETS[i]) {
            i++;
        }
        return bucketLabel(i);
    }

    static String bucketLabel(int i) {
        int lo = i == 0 ? 1 : SIZE_BUCKETS[i - 1] + 1;
        return SIZE_BUCKETS[i] == Integer.MAX_VALUE ? ">" + (lo - 1) : lo + "-" + SIZE_BUCKETS[i];
    }

    // ------------------------------------------------------------------ efficacia

    /** Qualità dei risultati restituiti da un searcher. */
    public static Report effectiveness(JoinSearcher searcher, List<QueryColumn> queries, int k) throws IOException {
        Histogram overlap1 = new Histogram();
        Histogram containment1 = new Histogram();
        Histogram jaccard1 = new Histogram();
        Histogram containmentK = new Histogram();
        Histogram resultsPerQuery = new Histogram();
        int withResults = 0, half = 0, full = 0, headerComparable = 0, headerAgree = 0, normHeaderAgree = 0;
        List<List<Object>> rows = new ArrayList<>();
        for (QueryColumn q : queries) {
            SearchResult r = searcher.search(q.tokens(), k, q.tableId());
            resultsPerQuery.add(r.hits().size());
            r.hits().forEach(h -> containmentK.add(Math.round(h.containment() * 100)));
            if (r.hits().isEmpty()) {
                rows.add(List.of(q.columnId(), q.tokens().size(), 0, 0.0, 0.0, "", ""));
                continue;
            }
            withResults++;
            JoinResult top = r.hits().getFirst();
            overlap1.add(top.overlap());
            containment1.add(Math.round(top.containment() * 100));
            jaccard1.add(Math.round(top.jaccard() * 100));
            half += top.containment() >= 0.5 ? 1 : 0;
            full += top.containment() == 1.0 ? 1 : 0;
            if (!q.header().isBlank() && !top.header().isBlank()) {
                headerComparable++;
                headerAgree += q.header().strip().equalsIgnoreCase(top.header().strip()) ? 1 : 0;
                normHeaderAgree += headersMatchNormalized(q.header(), top.header()) ? 1 : 0;
            }
            rows.add(List.of(q.columnId(), q.tokens().size(), top.overlap(),
                    round(top.containment()), round(top.jaccard()), q.header(), top.header()));
        }
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("searcher", searcher.name());
        s.put("queries", queries.size());
        s.put("k", k);
        s.put("queriesWithResults", rate(withResults, queries.size()));
        s.put("containmentAt1GE50", rate(half, queries.size()));
        s.put("containmentAt1Eq100", rate(full, queries.size()));
        s.put("headerAgreementAt1", rate(headerAgree, headerComparable));
        s.put("normalizedHeaderAgreementAt1", rate(normHeaderAgree, headerComparable));
        s.put("headerComparableQueries", headerComparable);
        s.put("overlapAt1", overlap1.summary());
        s.put("containmentPercentAt1", containment1.summary());
        s.put("jaccardPercentAt1", jaccard1.summary());
        s.put("containmentPercentAtK", containmentK.summary());
        s.put("containmentPercentAt1Distribution", containment1.counts());
        s.put("resultsPerQuery", resultsPerQuery.summary());
        return new Report(s, List.of("query", "querySize", "overlap1", "containment1", "jaccard1",
                "queryHeader", "topHeader"), rows);
    }

    /** Ablation study di efficacia su varianti incrementali dello stesso indice. */
    public static Report effectivenessAblation(List<JoinSearcher> variants, List<QueryColumn> queries, int k)
            throws IOException {
        Map<String, Object> summary = new LinkedHashMap<>();
        List<List<Object>> rows = new ArrayList<>(variants.size());
        for (JoinSearcher v : variants) {
            Map<String, Object> s = effectiveness(v, queries, k).summary();
            summary.put(v.name(), s);
            rows.add(ablationRow(v.name(), s));
        }
        return new Report(summary, List.of("variant", "queriesWithResults", "containmentAt1GE50",
                "containmentAt1Eq100", "overlapAt1Median", "containmentAt1Median",
                "jaccardAt1Median", "jaccardAt1Mean", "headerAgreementAt1", "normalizedHeaderAgreementAt1"), rows);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> ablationRow(String name, Map<String, Object> s) {
        Map<String, Object> overlap1 = (Map<String, Object>) s.get("overlapAt1");
        Map<String, Object> cont1 = (Map<String, Object>) s.get("containmentPercentAt1");
        Map<String, Object> jacc1 = (Map<String, Object>) s.get("jaccardPercentAt1");
        return List.of(name, s.get("queriesWithResults"), s.get("containmentAt1GE50"),
                s.get("containmentAt1Eq100"), overlap1.get("median"), cont1.get("median"),
                jacc1.get("median"), jacc1.get("mean"),
                s.get("headerAgreementAt1"), s.get("normalizedHeaderAgreementAt1"));
    }

    /** @return {@code true} se i due header coincidono dopo normalizzazione o condividono un token */
    static boolean headersMatchNormalized(String a, String b) {
        String na = normalizeHeader(a);
        String nb = normalizeHeader(b);
        if (na.isEmpty() || nb.isEmpty()) {
            return false;
        }
        if (na.equals(nb)) {
            return true;
        }
        Set<String> tokensA = Set.copyOf(Arrays.asList(na.split(" ")));
        for (String tok : nb.split(" ")) {
            if (tokensA.contains(tok)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeHeader(String h) {
        return h.toLowerCase(Locale.ROOT)
                .replace("(s)", "")
                .replaceAll("[^a-z0-9]+", " ")
                .strip();
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
