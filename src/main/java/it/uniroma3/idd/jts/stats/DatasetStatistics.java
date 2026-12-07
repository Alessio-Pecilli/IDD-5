package it.uniroma3.idd.jts.stats;

import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.model.ColumnType;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.ValueNormalizer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongConsumer;

/**
 * Statistiche descrittive di una collezione di tabelle, calcolate in streaming
 * (memoria costante rispetto al numero di tabelle).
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
    private final Histogram uniquenessPercent = new Histogram();
    private final Histogram nullPercentPerColumn = new Histogram();
    private final Map<ColumnType, Long> columnTypes = new EnumMap<>(ColumnType.class);

    public DatasetStatistics(ValueNormalizer normalizer) {
        this.normalizer = normalizer;
        for (ColumnType t : ColumnType.values()) {
            columnTypes.put(t, 0L);
        }
    }

    /** Calcola le statistiche di un'intera sorgente. */
    public static DatasetStatistics compute(TableSource source, ValueNormalizer normalizer, long limit,
                                            long step, LongConsumer progress) throws IOException {
        DatasetStatistics stats = new DatasetStatistics(normalizer);
        source.forEach(limit, step, progress, stats::accept);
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
            tableCells += column.rawValues().size();
            tableNulls += acceptColumn(column);
        }
        cells += tableCells;
        nullCells += tableNulls;
        cellsPerTable.add(tableCells);
        nullsPerTable.add(tableNulls);
        if (tableNulls > 0) {
            tablesWithNulls++;
        }
    }

    private int acceptColumn(Column column) {
        columns++;
        if (column.header().isBlank()) {
            emptyHeaders++;
        }
        List<String> nonNull = new ArrayList<>(column.rawValues().size());
        for (String raw : column.rawValues()) {
            normalizer.normalize(raw).ifPresent(nonNull::add);
        }
        int total = column.rawValues().size();
        int nulls = total - nonNull.size();
        Set<String> distinct = new HashSet<>(nonNull);
        distinctPerColumn.add(distinct.size());
        if (!nonNull.isEmpty()) {
            uniquenessPercent.add(Math.round(100.0 * distinct.size() / nonNull.size()));
            if (distinct.size() == nonNull.size() && nonNull.size() > 1) {
                uniqueColumns++;
            }
        }
        if (total > 0) {
            nullPercentPerColumn.add(Math.round(100.0 * nulls / total));
        }
        columnTypes.merge(ColumnType.ofValues(nonNull), 1L, Long::sum);
        return nulls;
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
        histograms().forEach((name, h) -> {
            summaries.put(name, h.summary());
            distributions.put(name, h.counts());
        });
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
