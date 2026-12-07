package it.uniroma3.idd.jts.search;

import org.apache.lucene.index.IndexReader;

import java.io.IOException;

/**
 * Strategia di spareggio a parità di overlap ({@code |Q ∩ X|}) tra colonne candidate.
 */
public enum TieBreaker {

    /** Ordine deterministico per {@code docId} crescente (compatibile con {@link LuceneQuerySearcher}). */
    DOC_ID("") {
        @Override
        int[] loadSizes(IndexReader reader) {
            return null;
        }

        @Override
        boolean isBetter(int docA, int countA, int docB, int countB, int[] columnSizes) {
            return countA > countB || (countA == countB && docA < docB);
        }
    },

    /** A parità di overlap preferisce la colonna più piccola ({@code |X|} minore ⇒ Jaccard maggiore), poi {@code docId}. */
    SMALLEST_COLUMN("-SmallCol") {
        @Override
        int[] loadSizes(IndexReader reader) throws IOException {
            return ColumnSizes.load(reader);
        }

        @Override
        boolean isBetter(int docA, int countA, int docB, int countB, int[] columnSizes) {
            if (countA != countB) {
                return countA > countB;
            }
            int sizeDiff = Integer.compare(columnSizes[docA], columnSizes[docB]);
            return sizeDiff != 0 ? sizeDiff < 0 : docA < docB;
        }
    };

    private final String suffix;

    TieBreaker(String suffix) {
        this.suffix = suffix;
    }

    String suffix() {
        return suffix;
    }

    abstract int[] loadSizes(IndexReader reader) throws IOException;

    /** @return {@code true} se {@code (docA, countA)} precede {@code (docB, countB)} */
    abstract boolean isBetter(int docA, int countA, int docB, int countB, int[] columnSizes);
}
