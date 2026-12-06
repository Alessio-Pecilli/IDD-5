package it.uniroma3.idd.jts.stats;

import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.ValueNormalizer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.stream.Stream;

/**
 * Statistiche descrittive di una collezione di tabelle, calcolate in streaming
 * (memoria costante rispetto al numero di tabelle).
 *
 * <p>Copre quanto richiesto dall'homework: numero di tabelle, righe/colonne medie, valori nulli
 * per tabella, distribuzione di righe, colonne e valori distinti per colonna; in più: tipi delle
 * colonne, unicità (colonne candidate chiave), intestazioni mancanti, celle per tabella.</p>
 */
public final class DatasetStatistics {

    private final ValueNormalizer normalizer;

    private long tables;
    private long columns;
    private long cells;
    private long nullCells;
    private long tablesWithNulls;
    private long emptyHeaders;
    private long uniqueColumns;
    private final Histogram rowsPerTable = new Histogram();
    private final Histogram columnsPerTable = new Histogram();
    private final Histogram cellsPerTable = new Histogram();
    private final Histogram nullsPerTable = new Histogram();
    private final Histogram distinctPerColumn = new Histogram();
    /** Percentuale (0-100) di valori distinti sui non nulli. */
    private final Histogram uniquenessPercent = new Histogram();
    /** Percentuale (0-100) di celle nulle per colonna. */
    private final Histogram nullPercentPerColumn = new Histogram();
    private final Map<ColumnType, Long> columnTypes = new EnumMap<>(ColumnType.class);

    public DatasetStatistics(ValueNormalizer normalizer) {
        this.normalizer = normalizer;
        for (ColumnType t : ColumnType.values()) {
            columnTypes.put(t, 0L);
        }
    }

    /**
     * Calcola le statistiche di un'intera sorgente.
     *
     * @param limit    numero massimo di tabelle ({@code <= 0} = tutte)
     * @param progress callback invocata ogni {@code step} tabelle
     */
    public static DatasetStatistics compute(TableSource source, ValueNormalizer normalizer, long limit,
                                            long step, LongConsumer progress) throws IOException {
        DatasetStatistics stats = new DatasetStatistics(normalizer);
        try (Stream<Table> stream = source.stream()) {
            Iterator<Table> it = (limit > 0 ? stream.limit(limit) : stream).iterator();
            while (it.hasNext()) {
                stats.accept(it.next());
                if (stats.tables % step == 0) {
                    progress.accept(stats.tables);
                }
            }
        }
        return stats;
    }

    /** Aggiunge una tabella alle statistiche. */
    public void accept(Table table) {
        tables++;
        rowsPerTable.add(table.numRows());
        columnsPerTable.add(table.numColumns());
        long tableCells = 0;
        long tableNulls = 0;
        for (Column column : table.columns()) {
            columns++;
            if (column.header().isBlank()) {
                emptyHeaders++;
            }
            List<String> nonNull = new ArrayList<>(column.rawValues().size());
            for (String raw : column.rawValues()) {
                Optional<String> v = normalizer.normalize(raw);
                if (v.isPresent()) {
                    nonNull.add(v.get());
                }
            }
            int nulls = column.rawValues().size() - nonNull.size();
            tableCells += column.rawValues().size();
            tableNulls += nulls;
            Set<String> distinct = new java.util.HashSet<>(nonNull);
            distinctPerColumn.add(distinct.size());
            if (!nonNull.isEmpty()) {
                uniquenessPercent.add(Math.round(100.0 * distinct.size() / nonNull.size()));
                if (distinct.size() == nonNull.size() && nonNull.size() > 1) {
                    uniqueColumns++;
                }
            }
            if (!column.rawValues().isEmpty()) {
                nullPercentPerColumn.add(Math.round(100.0 * nulls / column.rawValues().size()));
            }
            columnTypes.merge(ColumnType.ofValues(nonNull), 1L, Long::sum);
        }
        cells += tableCells;
        nullCells += tableNulls;
        cellsPerTable.add(tableCells);
        nullsPerTable.add(tableNulls);
        if (tableNulls > 0) {
            tablesWithNulls++;
        }
    }

    public long tables() {
        return tables;
    }

    public long columns() {
        return columns;
    }

    public long cells() {
        return cells;
    }

    public long nullCells() {
        return nullCells;
    }

    public Histogram rowsPerTable() {
        return rowsPerTable;
    }

    public Histogram columnsPerTable() {
        return columnsPerTable;
    }

    public Histogram cellsPerTable() {
        return cellsPerTable;
    }

    public Histogram nullsPerTable() {
        return nullsPerTable;
    }

    public Histogram distinctPerColumn() {
        return distinctPerColumn;
    }

    public Histogram uniquenessPercent() {
        return uniquenessPercent;
    }

    public Histogram nullPercentPerColumn() {
        return nullPercentPerColumn;
    }

    public Map<ColumnType, Long> columnTypes() {
        return Map.copyOf(columnTypes);
    }

    /** @return report serializzabile in JSON con riassunti e distribuzioni complete */
    public Map<String, Object> toReport() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("tables", tables);
        r.put("columns", columns);
        r.put("cells", cells);
        r.put("nullCells", nullCells);
        r.put("nullCellRatio", cells == 0 ? 0 : (double) nullCells / cells);
        r.put("avgRowsPerTable", rowsPerTable.mean());
        r.put("avgColumnsPerTable", columnsPerTable.mean());
        r.put("avgNullsPerTable", nullsPerTable.mean());
        r.put("tablesWithNulls", tablesWithNulls);
        r.put("columnsWithEmptyHeader", emptyHeaders);
        r.put("uniqueColumns", uniqueColumns);
        r.put("columnTypes", new LinkedHashMap<>(columnTypes));
        Map<String, Object> summaries = new LinkedHashMap<>();
        Map<String, Object> distributions = new LinkedHashMap<>();
        for (Map.Entry<String, Histogram> e : histograms().entrySet()) {
            summaries.put(e.getKey(), e.getValue().summary());
            distributions.put(e.getKey(), e.getValue().counts());
        }
        r.put("summaries", summaries);
        r.put("distributions", distributions);
        return r;
    }

    private Map<String, Histogram> histograms() {
        Map<String, Histogram> h = new LinkedHashMap<>();
        h.put("rowsPerTable", rowsPerTable);
        h.put("columnsPerTable", columnsPerTable);
        h.put("cellsPerTable", cellsPerTable);
        h.put("nullsPerTable", nullsPerTable);
        h.put("distinctValuesPerColumn", distinctPerColumn);
        h.put("uniquenessPercentPerColumn", uniquenessPercent);
        h.put("nullPercentPerColumn", nullPercentPerColumn);
        return h;
    }
}
