package it.uniroma3.idd.jts.search;

import java.util.List;

/**
 * Selettore dei {@code k} candidati migliori tramite min-heap primitivo di dimensione {@code k}
 * ({@code O(n log k)}, nessuna allocazione durante {@link #offer(int, int)}).
 */
final class TopK {

    /** Un candidato: docId globale e numero di token in comune con la query. */
    record Hit(int doc, int count) {
    }

    private final int k;
    private final TieBreaker tieBreaker;
    private final int[] columnSizes;
    private final int[] docs;
    private final int[] counts;
    private int size;

    TopK(int k) {
        this(k, TieBreaker.DOC_ID, null);
    }

    TopK(int k, TieBreaker tieBreaker, int[] columnSizes) {
        checkK(k);
        this.k = k;
        this.tieBreaker = tieBreaker;
        this.columnSizes = columnSizes;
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
        if (tieBreaker.isBetter(doc, count, docs[0], counts[0], columnSizes)) {
            docs[0] = doc;
            counts[0] = count;
            siftDown(0);
        }
    }

    /** @return i candidati migliori ordinati dal primo al {@code k}-esimo secondo il {@link TieBreaker} */
    List<Hit> results() {
        Hit[] ordered = new Hit[size];
        for (int i = ordered.length - 1; i >= 0; i--) {
            ordered[i] = new Hit(docs[0], counts[0]);
            docs[0] = docs[--size];
            counts[0] = counts[size];
            siftDown(0);
        }
        return List.of(ordered);
    }

    private void siftUp(int i) {
        while (i > 0) {
            int parent = (i - 1) >>> 1;
            if (!tieBreaker.isBetter(docs[parent], counts[parent], docs[i], counts[i], columnSizes)) {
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
            if (right < size && tieBreaker.isBetter(docs[child], counts[child], docs[right], counts[right], columnSizes)) {
                child = right;
            }
            if (!tieBreaker.isBetter(docs[i], counts[i], docs[child], counts[child], columnSizes)) {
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
