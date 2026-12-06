package it.uniroma3.idd.jts.stats;

import java.util.Collections;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Distribuzione di frequenza di valori interi non negativi (es. "quante tabelle hanno n righe").
 */
public final class Histogram {

    private final TreeMap<Long, Long> counts = new TreeMap<>();
    private long n;
    private long sum;

    /** Registra un'osservazione. */
    public void add(long value) {
        add(value, 1);
    }

    /** Registra {@code times} osservazioni dello stesso valore. */
    public void add(long value, long times) {
        counts.merge(value, times, Long::sum);
        n += times;
        sum += value * times;
    }

    /** @return numero di osservazioni */
    public long count() {
        return n;
    }

    /** @return somma dei valori osservati */
    public long sum() {
        return sum;
    }

    /** @return media (0 se vuoto) */
    public double mean() {
        return n == 0 ? 0 : (double) sum / n;
    }

    /** @return valore minimo (0 se vuoto) */
    public long min() {
        return n == 0 ? 0 : counts.firstKey();
    }

    /** @return valore massimo (0 se vuoto) */
    public long max() {
        return n == 0 ? 0 : counts.lastKey();
    }

    /**
     * @param p percentile in [0, 100]
     * @return il più piccolo valore v tale che almeno il p% delle osservazioni è ≤ v (0 se vuoto)
     */
    public long percentile(double p) {
        if (n == 0) {
            return 0;
        }
        long target = Math.max(1, (long) Math.ceil(p / 100.0 * n));
        long seen = 0;
        for (Map.Entry<Long, Long> e : counts.entrySet()) {
            seen += e.getValue();
            if (seen >= target) {
                return e.getKey();
            }
        }
        return counts.lastKey();
    }

    /** @return mediana */
    public long median() {
        return percentile(50);
    }

    /** @return numero di osservazioni pari a {@code value} */
    public long countOf(long value) {
        return counts.getOrDefault(value, 0L);
    }

    /** @return vista ordinata valore → frequenza */
    public NavigableMap<Long, Long> counts() {
        return Collections.unmodifiableNavigableMap(counts);
    }

    /** Aggiunge tutte le osservazioni di un altro istogramma. */
    public void merge(Histogram other) {
        other.counts.forEach(this::add);
    }

    /** @return riassunto (count, mean, min, p25, median, p75, p90, p99, max) */
    public Map<String, Number> summary() {
        Map<String, Number> s = new java.util.LinkedHashMap<>();
        s.put("count", n);
        s.put("mean", mean());
        s.put("min", min());
        s.put("p25", percentile(25));
        s.put("median", median());
        s.put("p75", percentile(75));
        s.put("p90", percentile(90));
        s.put("p99", percentile(99));
        s.put("max", max());
        return s;
    }
}
