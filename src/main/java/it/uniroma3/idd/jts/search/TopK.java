package it.uniroma3.idd.jts.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/** Selettore dei k candidati migliori tramite min-heap di dimensione k (O(n log k)). */
final class TopK {

    /** Un candidato: docId globale e numero di token in comune con la query. */
    record Hit(int doc, int count) {
    }

    /** Ordine dei risultati: overlap decrescente, poi docId crescente (ordine di indicizzazione). */
    static final Comparator<Hit> RANKING = Comparator.comparingInt(Hit::count).reversed()
            .thenComparingInt(Hit::doc);

    private final int k;
    private final PriorityQueue<Hit> heap;

    TopK(int k) {
        checkK(k);
        this.k = k;
        this.heap = new PriorityQueue<>(k + 1, RANKING.reversed());
    }

    static void checkK(int k) {
        if (k <= 0) {
            throw new IllegalArgumentException("k deve essere positivo: " + k);
        }
    }

    /** Propone un candidato all'heap dei primi k. */
    void offer(int doc, int count) {
        if (heap.size() < k) {
            heap.add(new Hit(doc, count));
            return;
        }
        Hit worst = heap.peek();
        if (count > worst.count() || (count == worst.count() && doc < worst.doc())) {
            heap.poll();
            heap.add(new Hit(doc, count));
        }
    }

    /** @return i candidati migliori ordinati secondo {@link #RANKING} */
    List<Hit> results() {
        List<Hit> result = new ArrayList<>(heap);
        result.sort(RANKING);
        return result;
    }
}
