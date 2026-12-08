package it.uniroma3.idd.jts.search;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * La struttura {@code set2count} di MergeList: colonna candidata (docId) → numero di token
 * della query che contiene. Due implementazioni con la stessa semantica:
 * <ul>
 *   <li>{@link HashMapCounts}: la versione "da manuale" con una {@code HashMap};</li>
 *   <li>{@link ArrayCounts}: un array denso di {@code maxDoc} contatori riutilizzato tra le query
 *       più la lista delle colonne toccate (niente boxing, azzeramento in O(candidati)).</li>
 * </ul>
 */
abstract class Set2Count {

    /** Incrementa il contatore della colonna. */
    abstract void increment(int doc);

    /** @return numero di colonne candidate */
    abstract int size();

    /** @return i k candidati migliori, ordinati secondo {@link TopK#RANKING} */
    abstract List<TopK.Hit> top(int k);

    /** Libera/azzera la struttura dopo la query. */
    void reset() {
    }

    /** Aggiunge un candidato a un min-heap di dimensione k. */
    static void offer(PriorityQueue<TopK.Hit> heap, int k, int doc, int count) {
        if (heap.size() < k) {
            heap.add(new TopK.Hit(doc, count));
        } else {
            TopK.Hit worst = heap.peek();
            if (count > worst.count() || (count == worst.count() && doc < worst.doc())) {
                heap.poll();
                heap.add(new TopK.Hit(doc, count));
            }
        }
    }

    static List<TopK.Hit> sorted(PriorityQueue<TopK.Hit> heap) {
        List<TopK.Hit> result = new ArrayList<>(heap);
        result.sort(TopK.RANKING);
        return result;
    }

    /** set2count come {@code HashMap<docId, contatore>}. */
    static final class HashMapCounts extends Set2Count {
        private final Map<Integer, int[]> counts = new HashMap<>();

        @Override
        void increment(int doc) {
            counts.computeIfAbsent(doc, d -> new int[1])[0]++;
        }

        @Override
        int size() {
            return counts.size();
        }

        @Override
        List<TopK.Hit> top(int k) {
            return TopK.select(counts, k);
        }
    }

    /** set2count come array denso di contatori + elenco dei docId toccati. */
    static final class ArrayCounts extends Set2Count {
        private final int[] counts;
        private int[] touched = new int[1024];
        private int n;

        ArrayCounts(int maxDoc) {
            counts = new int[maxDoc];
        }

        int capacity() {
            return counts.length;
        }

        @Override
        void increment(int doc) {
            if (counts[doc]++ == 0) {
                if (n == touched.length) {
                    touched = java.util.Arrays.copyOf(touched, n * 2);
                }
                touched[n++] = doc;
            }
        }

        @Override
        int size() {
            return n;
        }

        @Override
        List<TopK.Hit> top(int k) {
            PriorityQueue<TopK.Hit> heap = new PriorityQueue<>(k + 1, TopK.RANKING.reversed());
            for (int i = 0; i < n; i++) {
                offer(heap, k, touched[i], counts[touched[i]]);
            }
            return sorted(heap);
        }

        @Override
        void reset() {
            for (int i = 0; i < n; i++) {
                counts[touched[i]] = 0;
            }
            n = 0;
        }
    }
}
