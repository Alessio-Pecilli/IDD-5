package it.uniroma3.idd.jts.search;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Strategia {@code set2count} di MergeList: mappa colonna candidata (docId) → numero di token
 * della query condivisi.
 */
interface Set2Count {

    /** Incrementa il contatore della colonna. */
    void increment(int doc);

    /** Rimuove dai candidati i {@code docId} appartenenti alla tabella esclusa. */
    void exclude(int[] docs);

    /** @return numero di colonne candidate (al netto delle escluse) */
    int size();

    /** @return i k candidati migliori, ordinati secondo il {@link TieBreaker} */
    List<TopK.Hit> top(int k, TieBreaker tieBreaker, int[] columnSizes);

    /** @return i k candidati migliori per docId crescente */
    default List<TopK.Hit> top(int k) {
        return top(k, TieBreaker.DOC_ID, null);
    }

    /** Azzera la struttura dopo la query, se riutilizzata. */
    default void reset() {
    }

    /** set2count come {@code HashMap<docId, contatore>}. */
    final class HashMapCounts implements Set2Count {
        private final Map<Integer, int[]> counts = new HashMap<>();

        @Override
        public void increment(int doc) {
            counts.computeIfAbsent(doc, d -> new int[1])[0]++;
        }

        @Override
        public void exclude(int[] docs) {
            for (int doc : docs) {
                counts.remove(doc);
            }
        }

        @Override
        public int size() {
            return counts.size();
        }

        @Override
        public List<TopK.Hit> top(int k, TieBreaker tieBreaker, int[] columnSizes) {
            TopK top = new TopK(k, tieBreaker, columnSizes);
            counts.forEach((doc, c) -> top.offer(doc, c[0]));
            return top.results();
        }
    }

    /**
     * set2count come array denso {@code short[]} riutilizzato (metà memoria rispetto a {@code int[]},
     * fino a 65.535 token distinti per query) + elenco dei docId toccati.
     */
    final class ArrayCounts implements Set2Count {
        private final short[] counts;
        private int[] touched = new int[1024];
        private int n;
        private int excluded;

        ArrayCounts(int maxDoc) {
            counts = new short[maxDoc];
        }

        @Override
        public void increment(int doc) {
            if (counts[doc]++ == 0) {
                if (n == touched.length) {
                    touched = Arrays.copyOf(touched, n * 2);
                }
                touched[n++] = doc;
            }
        }

        @Override
        public void exclude(int[] docs) {
            for (int doc : docs) {
                if (counts[doc] != 0) {
                    counts[doc] = 0;
                    excluded++;
                }
            }
        }

        @Override
        public int size() {
            return n - excluded;
        }

        @Override
        public List<TopK.Hit> top(int k, TieBreaker tieBreaker, int[] columnSizes) {
            TopK top = new TopK(k, tieBreaker, columnSizes);
            for (int i = 0; i < n; i++) {
                int doc = touched[i];
                int c = Short.toUnsignedInt(counts[doc]);
                if (c > 0) {
                    top.offer(doc, c);
                }
            }
            return top.results();
        }

        void incrementExisting(int doc) {
            counts[doc]++;
        }

        /**
         * Calcola in {@code O(n)} la soglia esatta {@code tau} (overlap del {@code k}-esimo miglior
         * candidato non escluso) usando un istogramma sui contatori in {@code [1, maxCount]}.
         */
        int kthOverlap(int maxCount, int k, int[] excludedDocs) {
            int[] freq = new int[maxCount + 1];
            for (int i = 0; i < n; i++) {
                freq[Short.toUnsignedInt(counts[touched[i]])]++;
            }
            for (int doc : excludedDocs) {
                int c = Short.toUnsignedInt(counts[doc]);
                if (c > 0) {
                    freq[c]--;
                }
            }
            int seen = 0;
            for (int c = maxCount; c >= 1; c--) {
                seen += freq[c];
                if (seen >= k) {
                    return c;
                }
            }
            return 0;
        }

        /** Raccoglie i docId attivi con contatore almeno {@code minCount}, ordinati per docId crescente. */
        int[] activeCandidates(int minCount) {
            int[] active = new int[n];
            int m = 0;
            for (int i = 0; i < n; i++) {
                int doc = touched[i];
                if (Short.toUnsignedInt(counts[doc]) >= minCount) {
                    active[m++] = doc;
                }
            }
            int[] trimmed = Arrays.copyOf(active, m);
            Arrays.sort(trimmed);
            return trimmed;
        }

        @Override
        public void reset() {
            for (int i = 0; i < n; i++) {
                counts[touched[i]] = 0;
            }
            n = 0;
            excluded = 0;
        }
    }
}
