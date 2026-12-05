package it.uniroma3.idd.jts.search;

import java.io.IOException;
import java.util.Set;

/**
 * Ricerca top-k per overlap insiemistico: dato l'insieme Q di token della colonna query,
 * restituisce le k colonne X con |Q ∩ X| massimo (a parità di overlap, ordine stabile
 * dato dall'implementazione).
 *
 * <p>Implementazioni: {@link MergeListSearcher} (l'algoritmo dell'homework),
 * {@link LuceneQuerySearcher} (baseline con il motore di query di Lucene) e
 * {@link BruteForceSearcher} (ground truth in memoria).</p>
 */
public interface JoinSearcher {

    /**
     * @param queryTokens    token già normalizzati della query (insieme Q)
     * @param k              numero di risultati
     * @param excludeTableId se non {@code null}, le colonne di questa tabella vengono escluse
     *                       (tipico quando la query è una colonna dell'indice)
     */
    SearchResult search(Set<String> queryTokens, int k, String excludeTableId) throws IOException;

    /** Come {@link #search(Set, int, String)} senza esclusioni. */
    default SearchResult search(Set<String> queryTokens, int k) throws IOException {
        return search(queryTokens, k, null);
    }

    /** @return nome breve dell'algoritmo (per report ed esperimenti) */
    String name();
}
