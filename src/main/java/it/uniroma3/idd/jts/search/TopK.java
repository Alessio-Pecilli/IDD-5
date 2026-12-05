package it.uniroma3.idd.jts.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/** Selezione dei k candidati con contatore più alto da una mappa {@code set2count}. */
final class TopK {

    /** Un candidato: docId globale e numero di token in comune con la query. */
    record Hit(int doc, int count) {
    }

    /** Ordine dei risultati: overlap decrescente, poi docId crescente (ordine di indicizzazione). */
    static final Comparator<Hit> RANKING = Comparator.comparingInt(Hit::count).reversed()
            .thenComparingInt(Hit::doc);

    private TopK() {
    }

    static void checkK(int k) {
        if (k <= 0) {
            throw new IllegalArgumentException("k deve essere positivo: " + k);
        }
    }

    /**
     * Seleziona i primi k candidati con un min-heap di dimensione k (O(n log k)).
     *
     * @return i candidati ordinati secondo {@link #RANKING}
     */
    static List<Hit> select(Map<Integer, int[]> set2count, int k) {
        PriorityQueue<Hit> heap = new PriorityQueue<>(k + 1, RANKING.reversed());
        for (Map.Entry<Integer, int[]> e : set2count.entrySet()) {
            heap.add(new Hit(e.getKey(), e.getValue()[0]));
            if (heap.size() > k) {
                heap.poll();
            }
        }
        List<Hit> result = new ArrayList<>(heap);
        result.sort(RANKING);
        return result;
    }
}
