package it.uniroma3.idd.jts.search;

import it.uniroma3.idd.jts.index.ColumnIndexWriter;
import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.ValueNormalizer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Ground truth: calcola |Q ∩ X| confrontando la query con <i>ogni</i> colonna in memoria,
 * senza indice. È lento (O(|Ω|·|Q|)) ma ovviamente corretto, ed è usato per verificare
 * la correttezza di MergeList.
 *
 * <p>Le colonne sono mantenute nello stesso ordine di indicizzazione, quindi a parità di
 * overlap l'ordine dei risultati coincide con quello di {@link MergeListSearcher}
 * (se l'indice è stato costruito dalla stessa sorgente e senza cancellazioni).</p>
 */
public final class BruteForceSearcher implements JoinSearcher {

    private record Entry(Column column, String context, Set<String> tokens) {
    }

    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, Integer> documentFrequency = new HashMap<>();

    /**
     * @param source            tabelle da caricare in memoria
     * @param normalizer        normalizzatore (lo stesso dell'indice)
     * @param minDistinctValues stessa soglia usata in indicizzazione
     */
    public BruteForceSearcher(TableSource source, ValueNormalizer normalizer, int minDistinctValues) throws IOException {
        int min = Math.max(1, minDistinctValues);
        try (Stream<Table> tables = source.stream()) {
            tables.forEach(table -> {
                for (Column column : table.columns()) {
                    Set<String> tokens = ColumnIndexWriter.indexableTokens(column, normalizer);
                    if (tokens.size() >= min) {
                        entries.add(new Entry(column, table.context(), tokens));
                        tokens.forEach(t -> documentFrequency.merge(t, 1, Integer::sum));
                    }
                }
            });
        }
    }

    @Override
    public String name() {
        return "BruteForce";
    }

    /** @return numero di colonne caricate */
    public int size() {
        return entries.size();
    }

    @Override
    public SearchResult search(Set<String> queryTokens, int k, String excludeTableId) {
        TopK.checkK(k);
        long start = System.nanoTime();
        Map<Integer, int[]> set2count = new HashMap<>();
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.column().tableId().equals(excludeTableId)) {
                continue;
            }
            int overlap = 0;
            for (String token : queryTokens) {
                if (e.tokens().contains(token)) {
                    overlap++;
                }
            }
            if (overlap > 0) {
                set2count.put(i, new int[]{overlap});
            }
        }
        int found = 0;
        long postings = 0;
        for (String token : queryTokens) {
            Integer df = documentFrequency.get(token);
            if (df != null) {
                found++;
                postings += df;
            }
        }
        List<JoinResult> hits = new ArrayList<>();
        for (TopK.Hit hit : TopK.select(set2count, k)) {
            Entry e = entries.get(hit.doc());
            Column c = e.column();
            hits.add(new JoinResult(c.id(), c.tableId(), c.index(), c.header(), e.context(),
                    hit.count(), e.tokens().size(), queryTokens.size()));
        }
        return new SearchResult(hits, queryTokens.size(), found, postings, set2count.size(),
                System.nanoTime() - start);
    }
}
