package it.uniroma3.idd.jts.index;

import it.uniroma3.idd.jts.TestData;
import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.Normalizers;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexOptions;
import org.apache.lucene.index.Term;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColumnIndexWriterTest {

    @Test
    void indexesOneDocumentPerColumnWithDistinctTokens() throws IOException {
        Directory dir = new ByteBuffersDirectory();
        Table t = new Table("t", "page", 3, List.of(
                new Column("t", 0, "city", List.of("Roma", "roma ", "Milano")),
                new Column("t", 1, "empty", new ArrayList<>(java.util.Arrays.asList(null, "-", "")))));
        try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard())) {
            assertEquals(1, w.addTable(t), "la colonna vuota non viene indicizzata");
            w.commit();
        }
        try (DirectoryReader reader = DirectoryReader.open(dir)) {
            assertEquals(1, reader.numDocs());
            assertEquals(1, reader.docFreq(new Term(IndexFields.VALUES, "roma")));
            assertEquals(0, reader.docFreq(new Term(IndexFields.VALUES, "Roma")));
            Document d = reader.storedFields().document(0);
            assertEquals("t#0", d.get(IndexFields.ID));
            assertEquals("t", d.get(IndexFields.TABLE));
            assertEquals("city", d.get(IndexFields.HEADER));
            assertEquals("page", d.get(IndexFields.CONTEXT));
            assertEquals(2, d.getField(IndexFields.SIZE).numericValue().intValue());
            assertEquals("TEXT", d.get(IndexFields.TYPE));
            assertEquals("roma" + IndexFields.TOKEN_SEPARATOR + "milano", d.get(IndexFields.TOKENS));
        }
        assertEquals(IndexOptions.DOCS, ColumnIndexWriter.VALUES_TYPE.indexOptions());
    }

    @Test
    void upsertDeleteAndAppend() throws IOException {
        Directory dir = new ByteBuffersDirectory();
        try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard())) {
            w.addTable(TestData.singleColumn("a", "x", "y"));
            w.addTable(TestData.singleColumn("b", "x"));
            w.addTable(TestData.singleColumn("a", "z")); // upsert: sostituisce la vecchia "a"
            w.commit();
        }
        try (DirectoryReader reader = DirectoryReader.open(dir)) {
            assertEquals(2, reader.numDocs());
            assertEquals(1, reader.docFreq(new Term(IndexFields.VALUES, "z")));
        }
        // riapertura in append, poi cancellazione
        try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard(), false, 1, false)) {
            w.addTable(TestData.singleColumn("c", "x"));
            w.deleteTable("b");
            w.forceMerge();
            w.commit();
        }
        try (DirectoryReader reader = DirectoryReader.open(dir)) {
            assertEquals(2, reader.numDocs());
            assertEquals(1, reader.leaves().size());
            Set<String> ids = new java.util.HashSet<>();
            for (int i = 0; i < reader.maxDoc(); i++) {
                Document d = reader.storedFields().document(i);
                ids.add(d.get(IndexFields.ID));
                if (d.get(IndexFields.ID).equals("c#0")) {
                    assertNull(d.get(IndexFields.TOKENS), "storeTokens=false");
                }
            }
            assertEquals(Set.of("a#0", "c#0"), ids);
        }
        // CREATE ricrea l'indice da zero
        try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard(), true, 0, true)) {
            w.commit();
        }
        try (DirectoryReader reader = DirectoryReader.open(dir)) {
            assertEquals(0, reader.numDocs());
        }
    }

    @Test
    void minDistinctValuesFiltersSmallColumns() throws IOException {
        Directory dir = new ByteBuffersDirectory();
        try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard(), true, 3, true)) {
            assertEquals(0, w.addTable(TestData.singleColumn("a", "x", "y")));
            assertEquals(1, w.addTable(TestData.singleColumn("b", "x", "y", "z")));
        }
    }

    @Test
    void dropsTokensLongerThanTheLimit() {
        String longValue = "a".repeat(IndexFields.MAX_TOKEN_LENGTH + 1);
        Column c = new Column("t", 0, "h", List.of(longValue, "short"));
        assertEquals(Set.of("short"), IndexFields.indexableTokens(c, Normalizers.standard()));
    }

    @Test
    void addAllReportsProgressAndHonoursLimit() throws IOException {
        List<Table> tables = IntStream.range(0, ColumnIndexWriter.PROGRESS_STEP + 5)
                .mapToObj(i -> TestData.singleColumn("t" + i, "v" + (i % 7)))
                .toList();
        List<Long> progress = new ArrayList<>();
        Directory dir = new ByteBuffersDirectory();
        try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard())) {
            ColumnIndexWriter.IndexingReport report = w.addAll(TableSource.of(tables), 0, progress::add);
            assertEquals(tables.size(), report.tables());
            assertEquals(tables.size(), report.columns());
            assertTrue(report.elapsedNanos() > 0);
            assertEquals(List.of((long) ColumnIndexWriter.PROGRESS_STEP), progress);

            ColumnIndexWriter.IndexingReport limited = w.addAll(TableSource.of(tables), 10, progress::add);
            assertEquals(10, limited.tables());
        }
        try (DirectoryReader reader = DirectoryReader.open(dir)) {
            assertEquals(tables.size(), reader.numDocs(), "la seconda passata fa upsert");
            assertFalse(reader.hasDeletions() && reader.numDocs() != tables.size());
        }
    }

    @Test
    void parallelBulkIndexingSkipsEmptyTablesAndRejectsInvalidThreads() throws IOException {
        List<Table> tables = new ArrayList<>();
        tables.add(new Table("empty", "ctx", 1, List.of(new Column("empty", 0, "h", List.of("-")))));
        for (int i = 0; i < 50; i++) {
            tables.add(TestData.singleColumn("p" + i, "v" + (i % 5)));
        }
        Directory dir = new ByteBuffersDirectory();
        try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard())) {
            assertThrows(IllegalArgumentException.class, () -> w.addAll(TableSource.of(tables), 0, 0, n -> { }));
            ColumnIndexWriter.IndexingReport r = w.addAll(TableSource.of(tables), 0, 2, n -> { });
            assertEquals(51, r.tables());
            assertEquals(50, r.columns());
        }
        try (DirectoryReader reader = DirectoryReader.open(dir)) {
            assertEquals(50, reader.numDocs());
        }
    }

    @Test
    void parallelIndexerPropagatesWorkerErrorsAndInterruptions() throws Exception {
        try (ParallelIndexer p = new ParallelIndexer(1)) {
            p.submit(() -> {
                throw new IOException("io-boom");
            });
            // attende completamento worker per esercitare rethrowIfFailed dentro submit e dentro await
            Thread.sleep(50);
            assertThrows(IOException.class, () -> p.submit(() -> { }));
            assertThrows(IOException.class, p::await);
        }
        try (ParallelIndexer p = new ParallelIndexer(1)) {
            p.submit(() -> {
                throw new IllegalStateException("rt-boom");
            });
            assertThrows(IllegalStateException.class, p::await);
        }
        try (ParallelIndexer p = new ParallelIndexer(1)) {
            Thread.currentThread().interrupt();
            try {
                assertThrows(IOException.class, () -> p.submit(() -> { }));
            } finally {
                Thread.interrupted();
            }
        }
        try (ParallelIndexer p = new ParallelIndexer(1)) {
            Thread caller = Thread.currentThread();
            p.submit(() -> {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException ignored) {
                }
                caller.interrupt();
            });
            try {
                assertThrows(IOException.class, p::await);
            } finally {
                Thread.interrupted();
            }
        }
    }
}
