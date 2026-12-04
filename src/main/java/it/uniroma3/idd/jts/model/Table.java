package it.uniroma3.idd.jts.model;

import java.util.List;
import java.util.Objects;

/**
 * Una tabella relazionale estratta dal dataset.
 *
 * @param id      identificatore della tabella
 * @param context nome della pagina Wikipedia da cui è stata estratta
 * @param numRows numero di righe dati (escluse le righe di intestazione)
 * @param columns colonne della tabella
 */
public record Table(String id, String context, int numRows, List<Column> columns) {

    public Table {
        Objects.requireNonNull(id, "id");
        context = context == null ? "" : context;
        columns = List.copyOf(columns);
    }

    /** @return numero di colonne */
    public int numColumns() {
        return columns.size();
    }
}
