package it.uniroma3.idd.jts.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Selettore dei {@code k} candidati migliori tramite min-heap primitivo di dimensione {@code k}
 * ({@code O(n log k)}, nessuna allocazione durante {@link #offer(int, int)}).
 */
final class TopK {

    /** Un candidato: docId globale e numero di token in comune con la query. */
    record Hit(int doc, int count) {
    }

    /** Ordine dei risultati: overlap decrescente, poi docId crescente (ordine di indicizzazione). */
    static final Comparator<Hit> RANKING = Comparator.comparingInt(Hit::count).reversed()
            .thenComparingInt(Hit::doc);

    private final int k;
    private final int[] docs;
    private final int[] counts;
    private int size;

    TopK(int k) {
        checkK(k);
        this.k = k;
        this.docs = new int[k];
        this.counts = new int[k];
    }

    static void checkK(int k) {
        if (k <= 0) {
            throw new IllegalArgumentException("k deve essere positivo: " + k);
        }
    }

    /** Propone un candidato all'heap dei primi {@code k}. */
    void offer(int doc, int count) {
        if (size < k) {
            docs[size] = doc;
            counts[size] = count;
            siftUp(size++);
            return;
        }
        if (isBetter(doc, count, docs[0], counts[0])) {
            docs[0] = doc;
            counts[0] = count;
            siftDown(0);
        }
    }

    /** @return i candidati migliori ordinati secondo {@link #RANKING} */
    List<Hit> results() {
        List<Hit> result = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            result.add(new Hit(docs[i], counts[i]));
        }
        result.sort(RANKING);
        return result;
    }

    /** @return {@code true} se {@code (docA, countA)} precede {@code (docB, countB)} nel ranking */
    private static boolean isBetter(int docA, int countA, int docB, int countB) {
        return countA > countB || (countA == countB && docA < docB);
    }

    private void siftUp(int i) {
        while (i > 0) {
            int parent = (i - 1) >>> 1;
            if (!isBetter(docs[parent], counts[parent], docs[i], counts[i])) {
                break;
            }
            swap(i, parent);
            i = parent;
        }
    }

    private void siftDown(int i) {
        int half = size >>> 1;
        while (i < half) {
            int child = (i << 1) + 1;
            int right = child + 1;
            if (right < size && isBetter(docs[child], counts[child], docs[right], counts[right])) {
                child = right;
            }
            if (!isBetter(docs[i], counts[i], docs[child], counts[child])) {
                break;
            }
            swap(i, child);
            i = child;
        }
    }

    private void swap(int i, int j) {
        int tmpDoc = docs[i];
        docs[i] = docs[j];
        docs[j] = tmpDoc;
        int tmpCount = counts[i];
        counts[i] = counts[j];
        counts[j] = tmpCount;
    }
}
