package it.uniroma3.idd.jts.eval;

import it.uniroma3.idd.jts.index.IndexFields;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.MultiBits;
import org.apache.lucene.util.Bits;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Estrae in modo casuale (ma riproducibile tramite seed) colonne dell'indice da usare come query.
 * Richiede che l'indice memorizzi i token delle colonne.
 */
public final class QuerySampler {

    /**
     * Una colonna query.
     *
     * @param columnId id della colonna
     * @param tableId  id della tabella (esclusa dai risultati)
     * @param header   intestazione della colonna
     * @param tokens   insieme Q dei token
     */
    public record QueryColumn(String columnId, String tableId, String header, Set<String> tokens) {
    }

    private QuerySampler() {
    }

    /**
     * @param n       numero di query desiderate
     * @param minSize |Q| minimo
     * @param maxSize |Q| massimo
     * @param seed    seme del generatore casuale
     * @return al più {@code n} query distinte (meno se l'indice non ne contiene abbastanza)
     */
    public static List<QueryColumn> sample(IndexReader reader, int n, int minSize, int maxSize, long seed)
            throws IOException {
        int maxDoc = reader.maxDoc();
        int[] order = new int[maxDoc];
        Arrays.setAll(order, i -> i);
        Random rnd = new Random(seed);
        for (int i = maxDoc - 1; i > 0; i--) {
            int j = rnd.nextInt(i + 1);
            int tmp = order[i];
            order[i] = order[j];
            order[j] = tmp;
        }
        Bits live = MultiBits.getLiveDocs(reader);
        List<QueryColumn> queries = new ArrayList<>(Math.min(n, maxDoc));
        for (int i = 0; i < maxDoc && queries.size() < n; i++) {
            int doc = order[i];
            if (live != null && !live.get(doc)) {
                continue;
            }
            Document d = reader.storedFields().document(doc);
            int size = d.getField(IndexFields.SIZE).numericValue().intValue();
            String tokens = d.get(IndexFields.TOKENS);
            if (tokens == null || size < minSize || size > maxSize) {
                continue;
            }
            queries.add(new QueryColumn(d.get(IndexFields.ID), d.get(IndexFields.TABLE), d.get(IndexFields.HEADER),
                    new LinkedHashSet<>(Arrays.asList(tokens.split(IndexFields.TOKEN_SEPARATOR)))));
        }
        return queries;
    }
}
