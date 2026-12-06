package it.uniroma3.idd.jts.eval;

import it.uniroma3.idd.jts.eval.QuerySampler.QueryColumn;
import it.uniroma3.idd.jts.search.JoinResult;
import it.uniroma3.idd.jts.search.JoinSearcher;
import it.uniroma3.idd.jts.search.SearchResult;
import it.uniroma3.idd.jts.stats.Histogram;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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

    // ------------------------------------------------------------------ correttezza

    /**
     * Confronta ogni searcher candidato con il riferimento (ground truth).
     *
     * <p>Metriche per searcher: <i>exactMatch</i> (stessa lista di risultati, nello stesso ordine),
     * <i>overlapMatch</i> (stessa sequenza di overlap: tollera ordini diversi a parità di overlap)
     * e precision@k media calcolata come frazione dei risultati del candidato che hanno overlap
     * ≥ dell'overlap del k-esimo risultato del riferimento.</p>
     */
    public static Report correctness(JoinSearcher reference, List<JoinSearcher> candidates,
                                     List<QueryColumn> queries, int k) throws IOException {
        Map<String, int[]> exact = new LinkedHashMap<>();
        Map<String, int[]> overlapSeq = new LinkedHashMap<>();
        Map<String, double[]> precision = new LinkedHashMap<>();
        for (JoinSearcher c : candidates) {
            exact.put(c.name(), new int[1]);
            overlapSeq.put(c.name(), new int[1]);
            precision.put(c.name(), new double[1]);
        }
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
                exact.get(c.name())[0] += same ? 1 : 0;
                overlapSeq.get(c.name())[0] += sameOverlaps ? 1 : 0;
                precision.get(c.name())[0] += p;
                rows.add(List.of(q.columnId(), q.tokens().size(), c.name(), same, sameOverlaps, p));
            }
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("reference", reference.name());
        summary.put("queries", queries.size());
        summary.put("k", k);
        Map<String, Object> per = new LinkedHashMap<>();
        for (JoinSearcher c : candidates) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("exactMatchRate", rate(exact.get(c.name())[0], queries.size()));
            m.put("overlapMatchRate", rate(overlapSeq.get(c.name())[0], queries.size()));
            m.put("meanPrecisionAtK", queries.isEmpty() ? 0 : precision.get(c.name())[0] / queries.size());
            per.put(c.name(), m);
        }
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

    private static double rate(int count, int total) {
        return total == 0 ? 0 : (double) count / total;
    }

    // ------------------------------------------------------------------ efficienza

    /**
     * Misura i tempi di risposta di ogni searcher su ogni query.
     *
     * @param warmup numero di query (prese dall'inizio della lista) eseguite prima di misurare,
     *               per scaldare JIT e cache del sistema operativo
     */
    public static Report efficiency(List<JoinSearcher> searchers, List<QueryColumn> queries, int k, int warmup)
            throws IOException {
        for (int i = 0; i < Math.min(warmup, queries.size()); i++) {
            for (JoinSearcher s : searchers) {
                s.search(queries.get(i).tokens(), k, queries.get(i).tableId());
            }
        }
        Map<String, Histogram> latencyMicros = new LinkedHashMap<>();
        Map<String, Map<String, Histogram>> byBucket = new LinkedHashMap<>();
        Histogram postings = new Histogram();
        Histogram candidates = new Histogram();
        Histogram querySizes = new Histogram();
        List<List<Object>> rows = new ArrayList<>();
        for (JoinSearcher s : searchers) {
            latencyMicros.put(s.name(), new Histogram());
            byBucket.put(s.name(), new LinkedHashMap<>());
        }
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
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("queries", queries.size());
        summary.put("k", k);
        summary.put("querySize", querySizes.summary());
        summary.put("postingsRead", postings.summary());
        summary.put("candidates", candidates.summary());
        Map<String, Object> lat = new LinkedHashMap<>();
        latencyMicros.forEach((name, h) -> lat.put(name, h.summary()));
        summary.put("latencyMicros", lat);
        Map<String, Object> buckets = new LinkedHashMap<>();
        byBucket.forEach((name, m) -> {
            Map<String, Object> mb = new LinkedHashMap<>();
            for (int i = 0; i < SIZE_BUCKETS.length; i++) {
                String label = bucketLabel(i);
                if (m.containsKey(label)) {
                    mb.put(label, m.get(label).summary());
                }
            }
            buckets.put(name, mb);
        });
        summary.put("latencyMicrosByQuerySize", buckets);
        return new Report(summary, List.of("query", "querySize", "searcher", "tokensFound", "postingsRead",
                "candidates", "millis"), rows);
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

    /**
     * Qualità dei risultati restituiti da un searcher.
     *
     * <ul>
     *   <li>overlap, containment e Jaccard del top-1 e medi sui top-k;</li>
     *   <li>percentuale di query con almeno un risultato e con containment@1 ≥ 0.5 / = 1;</li>
     *   <li><i>headerAgreement@1</i>: il top-1 ha la stessa intestazione (non vuota, case-insensitive)
     *       della colonna query — un indicatore indiretto della pertinenza semantica del join.</li>
     * </ul>
     */
    public static Report effectiveness(JoinSearcher searcher, List<QueryColumn> queries, int k) throws IOException {
        Histogram overlap1 = new Histogram();
        Histogram containment1 = new Histogram();
        Histogram jaccard1 = new Histogram();
        Histogram containmentK = new Histogram();
        Histogram resultsPerQuery = new Histogram();
        int withResults = 0;
        int half = 0;
        int full = 0;
        int headerComparable = 0;
        int headerAgree = 0;
        List<List<Object>> rows = new ArrayList<>();
        for (QueryColumn q : queries) {
            SearchResult r = searcher.search(q.tokens(), k, q.tableId());
            resultsPerQuery.add(r.hits().size());
            for (JoinResult h : r.hits()) {
                containmentK.add(Math.round(h.containment() * 100));
            }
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

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
