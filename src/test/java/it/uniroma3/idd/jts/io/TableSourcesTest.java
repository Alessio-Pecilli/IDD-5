package it.uniroma3.idd.jts.io;

import it.uniroma3.idd.jts.TestData;
import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.Normalizers;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TableSourcesTest {

    @TempDir
    Path tmp;

    private static List<Table> readAll(TableSource source) throws IOException {
        try (Stream<Table> s = source.stream()) {
            return s.toList();
        }
    }

    // ---------------------------------------------------------------- JSON (Mentor "tables")

    @Test
    void parsesWikiTablesJson() throws IOException {
        List<Table> tables = readAll(new WikiTablesJsonSource(TestData.resource("wikitables-sample.json")));
        assertEquals(4, tables.size());

        Table t1 = tables.get(0);
        assertEquals("t1", t1.id());
        assertEquals("Italian_cities", t1.context());
        assertEquals(2, t1.numRows());
        assertEquals(2, t1.numColumns());
        assertEquals("City / Name", t1.columns().get(0).header());
        assertEquals("Region", t1.columns().get(1).header());
        assertEquals(List.of("Roma", "Milano"), t1.columns().get(0).rawValues());
        assertEquals(List.of("Lazio", "Lombardia"), t1.columns().get(1).rawValues());
        assertEquals("t1#1", t1.columns().get(1).id());

        Table t2 = tables.get(1);
        assertEquals("a2", t2.id());
        assertEquals(2, t2.numRows());
        assertEquals(Arrays.asList("x", null), t2.columns().get(0).rawValues());
        assertEquals(Arrays.asList(null, "y"), t2.columns().get(1).rawValues());
        assertEquals("", t2.columns().get(0).header());

        Table t3 = tables.get(2);
        assertEquals("t3", t3.id());
        assertEquals("", t3.context());
        assertEquals(0, t3.numColumns());
        assertEquals(0, t3.numRows());

        Table t4 = tables.get(3);
        assertEquals(List.of("A", "", ""), t4.columns().stream().map(Column::header).toList());
        assertEquals(1, t4.numRows());
        assertEquals(List.of("3"), t4.columns().get(2).rawValues());
    }

    @Test
    void modelDefaultsNullHeaderAndContext() {
        Column c = new Column("t", 0, null, List.of());
        assertEquals("", c.header());
        Table t = new Table("t", null, 0, List.of(c));
        assertEquals("", t.context());
    }

    @Test
    void readsGzipAndTarGzTransparently() throws IOException {
        byte[] json = Files.readAllBytes(TestData.resource("wikitables-sample.json"));

        Path gz = tmp.resolve("tables.json.gz");
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(gz))) {
            out.write(json);
        }
        assertEquals(4, readAll(TableSource.open(gz)).size());

        Path tgz = tmp.resolve("tables.tar.gz");
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(new GZIPOutputStream(Files.newOutputStream(tgz)))) {
            tar.putArchiveEntry(new TarArchiveEntry("folder/"));
            tar.closeArchiveEntry();
            TarArchiveEntry entry = new TarArchiveEntry("folder/tables.json");
            entry.setSize(json.length);
            tar.putArchiveEntry(entry);
            tar.write(json);
            tar.closeArchiveEntry();
        }
        assertEquals(4, readAll(TableSource.open(tgz)).size());
        Path renamed = Files.copy(tgz, tmp.resolve("tables.tgz"));
        assertEquals(4, readAll(TableSource.open(renamed)).size());
    }

    @Test
    void emptyTarArchiveFails() throws IOException {
        Path tgz = tmp.resolve("empty.tar.gz");
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(new GZIPOutputStream(Files.newOutputStream(tgz)))) {
            tar.finish();
        }
        assertThrows(IOException.class, () -> InputStreams.open(tgz));
    }

    @Test
    void corruptedGzipFailsAndClosesFile() throws IOException {
        Path bad = Files.writeString(tmp.resolve("bad.gz"), "not gzip");
        assertThrows(IOException.class, () -> InputStreams.open(bad));
    }

    @Test
    void plainFileIsReadAsIs() throws IOException {
        Path plain = Files.writeString(tmp.resolve("x.jsonl"), "hello");
        try (InputStream in = InputStreams.open(plain)) {
            assertEquals("hello", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void malformedJsonIsReported() throws IOException {
        Path bad = Files.writeString(tmp.resolve("bad.json"), "{not json\n");
        assertThrows(UncheckedIOException.class, () -> readAll(new WikiTablesJsonSource(bad)));
    }

    @Test
    void closerPropagatesCloseErrors() throws IOException {
        Path file = Files.writeString(tmp.resolve("t.json"), "{\"id\":\"a\",\"cells\":[]}\n");
        try (Stream<Table> stream = new WikiTablesJsonSource(file).stream()) {
            assertEquals(1, stream.count());
        }
        Runnable failing = InputStreams.closer(() -> {
            throw new IOException("boom");
        });
        assertThrows(UncheckedIOException.class, failing::run);
    }

    // ---------------------------------------------------------------- CSV / TSV

    @Test
    void readsCsvDirectoryRecursively() throws IOException {
        List<Table> tables = readAll(TableSource.open(TestData.resource("toy")));
        assertEquals(List.of("airports", "capitals", "italian_cities", "regions", "universities", "weather"),
                tables.stream().map(Table::id).toList());
        Table cities = tables.get(2);
        assertEquals(6, cities.numRows());
        assertEquals("city", cities.columns().get(0).header());
        assertEquals("italian_cities.csv", cities.context());
    }

    @Test
    void readsTsvWithRaggedRowsAndNormalizesValues() throws IOException {
        Table weather = readAll(TableSource.open(TestData.resource("toy/weather.tsv"))).getFirst();
        assertEquals("weather", weather.id());
        Column city = weather.columns().get(0);
        assertEquals(Set.of("roma", "milano", "napoli", "la spezia"), city.tokens(Normalizers.standard()));
        Column temperature = weather.columns().get(1);
        assertEquals(Set.of("18", "21", "17"), temperature.tokens(Normalizers.standard()));
        Column notes = weather.columns().get(2);
        assertEquals(Set.of("foggy"), notes.tokens(Normalizers.standard()));
    }

    @Test
    void csvWithoutHeaderAndRaggedRows() throws IOException {
        Path dir = Files.createDirectories(tmp.resolve("sub"));
        Path file = Files.writeString(dir.resolve("data.csv"), "a,b,c\nd\n");
        Files.writeString(dir.resolve("ignored.txt"), "x");
        Files.writeString(dir.resolve("noext"), "x");
        List<Table> tables = readAll(new CsvTableSource(tmp, false));
        assertEquals(1, tables.size());
        Table t = tables.getFirst();
        assertEquals("sub/data", t.id());
        assertEquals(2, t.numRows());
        assertEquals(Arrays.asList("c", null), t.columns().get(2).rawValues());
        assertEquals("", t.columns().get(0).header());

        // file singolo senza estensione riconosciuta: l'id è il nome del file
        Path noExt = Files.writeString(tmp.resolve("plain"), "h\nv\n");
        assertEquals("plain", readAll(new CsvTableSource(noExt)).getFirst().id());
        assertEquals("data", readAll(new CsvTableSource(file)).getFirst().id());
    }

    @Test
    void emptyCsvProducesEmptyTable() throws IOException {
        Path file = Files.writeString(tmp.resolve("empty.csv"), "");
        Table t = readAll(new CsvTableSource(file)).getFirst();
        assertEquals(0, t.numColumns());
        assertEquals(0, t.numRows());
    }

    @Test
    void missingCsvFileIsReported() {
        assertThrows(UncheckedIOException.class, () -> readAll(new CsvTableSource(tmp.resolve("missing.csv"))));
    }

    @Test
    void detectsDelimitedFiles() {
        assertTrue(CsvTableSource.isDelimited(Path.of("A.CSV")));
        assertTrue(CsvTableSource.isDelimited(Path.of("a.tsv")));
    }

    // ---------------------------------------------------------------- factory

    @Test
    void openChoosesReaderByExtension() {
        assertInstanceOf(CsvTableSource.class, TableSource.open(Path.of("a.csv")));
        assertInstanceOf(CsvTableSource.class, TableSource.open(Path.of("a.TSV")));
        assertInstanceOf(CsvTableSource.class, TableSource.open(tmp));
        assertInstanceOf(WikiTablesJsonSource.class, TableSource.open(Path.of("a.json")));
        assertInstanceOf(WikiTablesJsonSource.class, TableSource.open(Path.of("a.jsonl")));
        assertInstanceOf(WikiTablesJsonSource.class, TableSource.open(Path.of("a.json.gz")));
        assertInstanceOf(WikiTablesJsonSource.class, TableSource.open(Path.of("a.tgz")));
        assertThrows(IllegalArgumentException.class, () -> TableSource.open(Path.of("a.xlsx")));
    }

    @Test
    void inMemorySource() throws IOException {
        List<Table> tables = TestData.slideExample();
        assertEquals(tables, readAll(TableSource.of(tables)));
    }
}
