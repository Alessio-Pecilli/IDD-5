package it.uniroma3.idd.jts.search;

import it.uniroma3.idd.jts.index.IndexFields;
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
 */
public final class BruteForceSearcher implements JoinSearcher {

    private record Entry(Column column, String context, Set<String> tokens) {
    }

    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, Integer> documentFrequency = new HashMap<>();

    public BruteForceSearcher(TableSource source, ValueNormalizer normalizer, int minDistinctValues) throws IOException {
        int min = Math.max(1, minDistinctValues);
        try (Stream<Table> tables = source.stream()) {
            tables.forEach(table -> {
                for (Column column : table.columns()) {
                    Set<String> tokens = IndexFields.indexableTokens(column, normalizer);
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
        long start = System.nanoTime();
        TopK top = new TopK(k);
        int candidates = 0;
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.column().tableId().equals(excludeTableId)) {
                continue;
            }
            int overlap = overlap(queryTokens, e.tokens());
            if (overlap > 0) {
                candidates++;
                top.offer(i, overlap);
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
        for (TopK.Hit hit : top.results()) {
            Entry e = entries.get(hit.doc());
            Column c = e.column();
            hits.add(new JoinResult(c.id(), c.tableId(), c.index(), c.header(), e.context(),
                    hit.count(), e.tokens().size(), queryTokens.size()));
        }
        return new SearchResult(hits, queryTokens.size(), found, postings, candidates, System.nanoTime() - start);
    }

    private static int overlap(Set<String> queryTokens, Set<String> columnTokens) {
        int count = 0;
        for (String token : queryTokens) {
            if (columnTokens.contains(token)) {
                count++;
            }
        }
        return count;
    }
}
