package it.uniroma3.idd.jts;

import it.uniroma3.idd.jts.JoinableTableSearch.Algorithm;
import it.uniroma3.idd.jts.index.ColumnIndexWriter;
import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.normalize.Normalizers;
import it.uniroma3.idd.jts.search.JoinResult;
import it.uniroma3.idd.jts.search.LuceneQuerySearcher;
import it.uniroma3.idd.jts.search.MergeListSearcher;
import it.uniroma3.idd.jts.search.SearchResult;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JoinableTableSearchTest {

    @TempDir
    Path tmp;

    private Path buildToyIndex(boolean storeTokens) throws IOException {
        Path indexDir = tmp.resolve("index-" + storeTokens);
        try (Directory dir = FSDirectory.open(indexDir);
             ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard(), true, 1, storeTokens)) {
            w.addAll(TableSource.open(TestData.resource("toy")), 0, n -> { });
        }
        return indexDir;
    }

    @Test
    void searchesByRawValuesOnToyDataset() throws IOException {
        try (JoinableTableSearch jts = JoinableTableSearch.open(buildToyIndex(true), Normalizers.standard())) {
            SearchResult r = jts.search(List.of("ROMA", "Milano", "Napoli", "Torino", "La Spezia", "Firenze"), 3);
            JoinResult best = r.hits().getFirst();
            assertEquals("italian_cities#0", best.columnId());
            assertEquals(6, best.overlap());
            assertEquals(1.0, best.containment());
            assertEquals("regions#1", r.hits().get(1).columnId());
            assertEquals(5, r.hits().get(1).overlap());
            assertTrue(jts.numColumns() > 10);
            assertEquals(Set.of("roma", "milano"), jts.tokens(List.of("Roma [2]", " MILANO ", "-")));
        }
    }

    @Test
    void searchesByIndexedColumnExcludingItsTable() throws IOException {
        try (JoinableTableSearch jts = JoinableTableSearch.open(buildToyIndex(true), Normalizers.standard())) {
            for (Algorithm a : Algorithm.values()) {
                SearchResult r = jts.searchByColumn("weather#0", 5, a).orElseThrow();
                assertTrue(r.hits().stream().noneMatch(h -> h.tableId().equals("weather")), a.name());
                assertEquals("italian_cities#0", r.hits().getFirst().columnId(), a.name());
                assertEquals(4, r.hits().getFirst().overlap(), a.name());
            }
            assertEquals(Optional.empty(), jts.searchByColumn("missing#0", 5, Algorithm.MERGE_LIST));
            assertEquals(Optional.of(Set.of("roma", "milano", "napoli", "la spezia")), jts.tokensOf("weather#0"));
            assertEquals(Optional.empty(), jts.tokensOf("missing#0"));
            assertInstanceOf(MergeListSearcher.class, jts.searcher(Algorithm.MERGE_LIST));
            assertInstanceOf(LuceneQuerySearcher.class, jts.searcher(Algorithm.LUCENE));
        }
    }

    @Test
    void searchByColumnRequiresStoredTokens() throws IOException {
        try (JoinableTableSearch jts = JoinableTableSearch.open(buildToyIndex(false), Normalizers.standard())) {
            assertEquals(Optional.empty(), jts.searchByColumn("weather#0", 5, Algorithm.MERGE_LIST));
            assertEquals(Optional.empty(), jts.tokensOf("weather#0"));
        }
    }

    @Test
    void refreshSeesDynamicUpdates() throws IOException {
        try (Directory dir = new ByteBuffersDirectory()) {
            try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard())) {
                w.addTable(TestData.singleColumn("a", "Roma", "Milano"));
                w.commit();
                try (JoinableTableSearch jts = JoinableTableSearch.open(dir, Normalizers.standard())) {
                    assertEquals(1, jts.search(List.of("Roma"), 10).hits().size());
                    assertFalse(jts.refresh());

                    w.addTable(TestData.singleColumn("b", "Roma"));
                    w.commit();
                    assertTrue(jts.refresh());
                    assertEquals(2, jts.search(List.of("Roma"), 10).hits().size());
                    assertEquals(2, jts.reader().numDocs());

                    w.deleteTable("a");
                    w.commit();
                    assertTrue(jts.refresh());
                    assertEquals(List.of("b"), jts.search(List.of("Roma", "Milano"), 10).hits().stream()
                            .map(JoinResult::tableId).toList());
                }
            }
        }
    }

    @Test
    void openingAMissingIndexFails() throws IOException {
        assertEquals(Algorithm.MERGE_OPT, Algorithm.parse("mergeopt"));
        assertEquals(Algorithm.MERGE_OPT, Algorithm.parse("opt"));
        try (JoinableTableSearch jts = JoinableTableSearch.open(buildToyIndex(true), Normalizers.standard())) {
            assertEquals("MergeList-SmallCol-SameType",
                    jts.searcher(Algorithm.MERGE_LIST, it.uniroma3.idd.jts.search.TieBreaker.SMALLEST_COLUMN, true).name());
            assertEquals("MergeOpt-SmallCol",
                    jts.searcher(Algorithm.MERGE_OPT, it.uniroma3.idd.jts.search.TieBreaker.SMALLEST_COLUMN, false).name());
            assertEquals("LuceneBooleanQuery",
                    jts.searcher(Algorithm.LUCENE, it.uniroma3.idd.jts.search.TieBreaker.DOC_ID, false).name());
            assertThrows(IllegalArgumentException.class,
                    () -> jts.searcher(Algorithm.LUCENE, it.uniroma3.idd.jts.search.TieBreaker.SMALLEST_COLUMN, false));
            assertThrows(IllegalArgumentException.class,
                    () -> jts.searcher(Algorithm.LUCENE, it.uniroma3.idd.jts.search.TieBreaker.DOC_ID, true));
        }
        Path empty = Files.createDirectories(tmp.resolve("empty"));
        assertThrows(IOException.class, () -> JoinableTableSearch.open(empty, Normalizers.standard()));
    }
}
