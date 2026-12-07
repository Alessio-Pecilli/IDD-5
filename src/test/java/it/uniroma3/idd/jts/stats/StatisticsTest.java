package it.uniroma3.idd.jts.stats;

import it.uniroma3.idd.jts.TestData;
import it.uniroma3.idd.jts.index.ColumnIndexWriter;
import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.model.ColumnType;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.Normalizers;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatisticsTest {

    @Test
    void histogramBasics() {
        Histogram h = new Histogram();
        assertEquals(0, h.mean());
        assertEquals(0, h.min());
        assertEquals(0, h.max());
        assertEquals(0, h.median());
        for (long v : new long[]{1, 2, 2, 3, 10}) {
            h.add(v);
        }
        assertEquals(5, h.count());
        assertEquals(18, h.sum());
        assertEquals(3.6, h.mean(), 1e-9);
        assertEquals(1, h.min());
        assertEquals(10, h.max());
        assertEquals(2, h.median());
        assertEquals(1, h.percentile(0));
        assertEquals(10, h.percentile(100));
        assertEquals(10, h.percentile(150));
        assertEquals(2, h.countOf(2));
        assertEquals(0, h.countOf(7));
        assertEquals(List.of(1L, 2L, 3L, 10L), new ArrayList<>(h.counts().keySet()));

        Histogram other = new Histogram();
        other.add(2, 3);
        h.merge(other);
        assertEquals(5, h.countOf(2));
        Map<String, Number> s = h.summary();
        assertEquals(8L, s.get("count"));
        assertEquals(10L, s.get("max"));
    }

    @ParameterizedTest
    @CsvSource({
            "1234,NUMERIC", "-3.5,NUMERIC", "12%,NUMERIC", "'$1,000',NUMERIC", "1 000,NUMERIC",
            "2016-10-01,DATE", "01/10/2016,DATE", "1 october 2016,DATE", "Oct 2016,DATE", "march 3 2015,DATE",
            "roma,TEXT", "a1,TEXT"
    })
    void classifiesValues(String value, ColumnType expected) {
        assertEquals(expected, ColumnType.ofValue(value));
    }

    @Test
    void classifiesColumnsByMajority() {
        assertEquals(ColumnType.EMPTY, ColumnType.ofValues(List.of()));
        assertEquals(ColumnType.TEXT, ColumnType.ofValues(List.of("a", "1")));
        assertEquals(ColumnType.NUMERIC, ColumnType.ofValues(List.of("1", "2", "x")));
        assertEquals(ColumnType.NUMERIC, ColumnType.ofValues(List.of("1", "2016-01-01")));
        assertEquals(ColumnType.DATE, ColumnType.ofValues(List.of("2016-01-01", "2017-01-01", "3")));
        assertEquals(ColumnType.DATE, ColumnType.ofValues(List.of("2016-01-01", "2017-01-01", "x")));
    }

    @Test
    void datasetStatisticsOnHandmadeTables() throws IOException {
        Table t1 = new Table("t1", "", 3, List.of(
                new Column("t1", 0, "city", List.of("Roma", "Milano", "Roma")),
                new Column("t1", 1, "", Arrays.asList("1", null, "-"))));
        Table t2 = new Table("t2", "", 1, List.of(new Column("t2", 0, "x", List.of("a"))));
        Table t3 = new Table("t3", "", 0, List.of(new Column("t3", 0, "e", List.of())));
        List<Long> progress = new ArrayList<>();
        DatasetStatistics s = DatasetStatistics.compute(TableSource.of(List.of(t1, t2, t3)), Normalizers.standard(),
                0, 2, progress::add);
        assertEquals(List.of(2L), progress);
        assertEquals(3, s.tables());
        assertEquals(4, s.columns());
        assertEquals(7, s.cells());
        assertEquals(2, s.nullCells());
        assertEquals(4.0 / 3, s.rowsPerTable().mean(), 1e-9);
        assertEquals(1, s.columnsPerTable().median());
        assertEquals(7, s.cellsPerTable().sum());
        assertEquals(2, s.nullsPerTable().max());
        assertEquals(List.of(0L, 1L, 2L), new ArrayList<>(s.distinctPerColumn().counts().keySet()));
        assertEquals(67, s.uniquenessPercent().min());
        assertEquals(67, s.nullPercentPerColumn().max());
        assertEquals(Map.of(ColumnType.TEXT, 2L, ColumnType.NUMERIC, 1L, ColumnType.EMPTY, 1L, ColumnType.DATE, 0L),
                s.columnTypes());

        Map<String, Object> r = s.toReport();
        assertEquals(3L, r.get("tables"));
        assertEquals(1L, r.get("columnsWithEmptyHeader"));
        assertEquals(1L, r.get("tablesWithNulls"));
        assertEquals(0L, r.get("uniqueColumns"));
        assertEquals(2.0 / 7, (double) r.get("nullCellRatio"), 1e-9);
        assertTrue(((Map<?, ?>) r.get("distributions")).containsKey("rowsPerTable"));

        DatasetStatistics limited = DatasetStatistics.compute(TableSource.of(List.of(t1, t2, t3)),
                Normalizers.standard(), 1, 100, progress::add);
        assertEquals(1, limited.tables());
        assertEquals(0.0, new DatasetStatistics(Normalizers.standard()).toReport().get("nullCellRatio"));
    }

    @Test
    void uniqueColumnsAreCounted() {
        DatasetStatistics s = new DatasetStatistics(Normalizers.standard());
        s.accept(TestData.singleColumn("a", "x", "y", "z"));
        assertEquals(1L, s.toReport().get("uniqueColumns"));
    }

    @Test
    void indexStatistics() throws IOException {
        try (Directory dir = new ByteBuffersDirectory()) {
            try (DirectoryReader empty = emptyIndex(dir)) {
                IndexStatistics none = IndexStatistics.compute(empty, 5);
                assertEquals(0, none.distinctTokens());
            }
        }
        try (Directory dir = new ByteBuffersDirectory()) {
            try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard())) {
                w.addAll(TableSource.of(TestData.slideExample()), 0, n -> { });
            }
            try (DirectoryReader reader = DirectoryReader.open(dir)) {
                IndexStatistics s = IndexStatistics.compute(reader, 2);
                assertEquals(3 + 18, s.distinctTokens());
                assertEquals(24 + 18, s.totalPostings());
                assertEquals(3, s.postingListLengths().countOf(8));
                assertEquals(List.of("la spezia", "milano"), new ArrayList<>(s.mostFrequent().keySet()));
                assertEquals(8, s.mostFrequent().get("milano"));
                assertEquals(21L, s.toReport().get("distinctTokens"));
                assertTrue(IndexStatistics.compute(reader, 0).mostFrequent().isEmpty());
            }
        }
    }

    private static DirectoryReader emptyIndex(Directory dir) throws IOException {
        try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard())) {
            w.commit();
        }
        return DirectoryReader.open(dir);
    }
}
