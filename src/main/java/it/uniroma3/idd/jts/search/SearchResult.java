package it.uniroma3.idd.jts.search;

import java.util.List;

/**
 * Risultato di una ricerca top-k con le statistiche di costo.
 *
 * @param hits          le (al più) k colonne con overlap massimo, in ordine decrescente di overlap
 * @param querySize     |Q| (token distinti della query)
 * @param tokensFound   token della query presenti nel dizionario dell'indice
 * @param postingsRead  numero totale di elementi di posting list letti (costo di MergeList)
 * @param candidates    colonne distinte incontrate (dimensione della mappa set2count)
 * @param elapsedNanos  tempo di esecuzione
 */
public record SearchResult(List<JoinResult> hits, int querySize, int tokensFound, long postingsRead,
                           int candidates, long elapsedNanos) {

    public SearchResult {
        hits = List.copyOf(hits);
    }

    /** @return tempo di esecuzione in millisecondi */
    public double elapsedMillis() {
        return elapsedNanos / 1_000_000.0;
    }
}
