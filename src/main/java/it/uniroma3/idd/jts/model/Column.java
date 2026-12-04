package it.uniroma3.idd.jts.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import it.uniroma3.idd.jts.normalize.ValueNormalizer;

/**
 * Una colonna di una tabella.
 *
 * @param tableId   identificatore della tabella di appartenenza
 * @param index     posizione (0-based) della colonna nella tabella
 * @param header    intestazione della colonna (eventualmente vuota)
 * @param rawValues valori grezzi delle celle (righe dati), nello stesso ordine della tabella;
 *                  una cella mancante è {@code null}
 */
public record Column(String tableId, int index, String header, List<String> rawValues) {

    public Column {
        Objects.requireNonNull(tableId, "tableId");
        header = header == null ? "" : header;
        rawValues = Collections.unmodifiableList(new ArrayList<>(rawValues));
    }

    /** @return identificatore univoco della colonna nella forma {@code tableId#index} */
    public String id() {
        return id(tableId, index);
    }

    /** @return identificatore univoco di una colonna nella forma {@code tableId#index} */
    public static String id(String tableId, int index) {
        return tableId + "#" + index;
    }

    /**
     * @param normalizer normalizzatore dei valori
     * @return l'insieme (ordinato per prima occorrenza) dei token distinti non nulli della colonna
     */
    public Set<String> tokens(ValueNormalizer normalizer) {
        Set<String> tokens = new LinkedHashSet<>();
        for (String raw : rawValues) {
            normalizer.normalize(raw).ifPresent(tokens::add);
        }
        return tokens;
    }
}
