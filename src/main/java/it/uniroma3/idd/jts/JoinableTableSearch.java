package it.uniroma3.idd.jts;

import it.uniroma3.idd.jts.index.IndexFields;
import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.normalize.ValueNormalizer;
import it.uniroma3.idd.jts.search.JoinSearcher;
import it.uniroma3.idd.jts.search.LuceneQuerySearcher;
import it.uniroma3.idd.jts.search.MergeListSearcher;
import it.uniroma3.idd.jts.search.SearchResult;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Facciata pensata per il riuso in altri progetti: apre un indice di colonne e risponde a
 * query di joinable table search con MergeList (o con la baseline Lucene).
 *
 * <pre>{@code
 * try (JoinableTableSearch jts = JoinableTableSearch.open(Path.of("index"), Normalizers.standard())) {
 *     SearchResult r = jts.search(List.of("Roma", "Milano", "La Spezia"), 10);
 *     r.hits().forEach(System.out::println);
 * }
 * }</pre>
 *
 * <p>Se l'indice viene aggiornato da un {@code ColumnIndexWriter}, {@link #refresh()} rende
 * visibili le modifiche senza riaprire la facciata.</p>
 */
public final class JoinableTableSearch implements Closeable {

    /** Algoritmo da usare per la ricerca. */
    public enum Algorithm {
        /** MergeList sulle posting list (algoritmo dell'homework). */
        MERGE_LIST,
        /** BooleanQuery di Lucene con clausole a score costante (baseline). */
        LUCENE
    }

    private final Directory directory;
    private final ValueNormalizer normalizer;
    private final boolean ownsDirectory;
    private DirectoryReader reader;
    private MergeListSearcher mergeList;
    private LuceneQuerySearcher lucene;

    private JoinableTableSearch(Directory directory, ValueNormalizer normalizer, boolean ownsDirectory)
            throws IOException {
        this.directory = directory;
        this.normalizer = Objects.requireNonNull(normalizer);
        this.ownsDirectory = ownsDirectory;
        setReader(DirectoryReader.open(directory));
    }

    private void setReader(DirectoryReader newReader) {
        reader = newReader;
        mergeList = new MergeListSearcher(newReader);
        lucene = new LuceneQuerySearcher(newReader);
    }

    /** Apre l'indice memorizzato nella cartella indicata. */
    public static JoinableTableSearch open(Path indexDir, ValueNormalizer normalizer) throws IOException {
        Directory dir = FSDirectory.open(indexDir);
        try {
            return new JoinableTableSearch(dir, normalizer, true);
        } catch (IOException e) {
            dir.close();
            throw e;
        }
    }

    /** Apre l'indice contenuto in una {@link Directory} Lucene (che resta di proprietà del chiamante). */
    public static JoinableTableSearch open(Directory directory, ValueNormalizer normalizer) throws IOException {
        return new JoinableTableSearch(directory, normalizer, false);
    }

    /** Ricarica il reader se l'indice è cambiato. @return {@code true} se c'erano modifiche */
    public boolean refresh() throws IOException {
        DirectoryReader changed = DirectoryReader.openIfChanged(reader);
        if (changed == null) {
            return false;
        }
        reader.close();
        setReader(changed);
        return true;
    }

    /** @return il searcher per l'algoritmo richiesto sul reader corrente */
    public JoinSearcher searcher(Algorithm algorithm) {
        return algorithm == Algorithm.MERGE_LIST ? mergeList : lucene;
    }

    /** Normalizza dei valori grezzi nell'insieme di token Q. */
    public Set<String> tokens(Collection<String> rawValues) {
        return new Column("query", 0, "", rawValues.stream().toList()).tokens(normalizer);
    }

    /** Top-k con MergeList a partire da valori grezzi (vengono normalizzati). */
    public SearchResult search(Collection<String> rawValues, int k) throws IOException {
        return searcher(Algorithm.MERGE_LIST).search(tokens(rawValues), k);
    }

    /**
     * Top-k usando come query una colonna già indicizzata (le colonne della sua tabella
     * vengono escluse dai risultati).
     *
     * @return vuoto se la colonna non esiste o se l'indice non memorizza i token
     */
    public Optional<SearchResult> searchByColumn(String columnId, int k, Algorithm algorithm) throws IOException {
        Optional<Document> doc = storedColumn(columnId);
        if (doc.isEmpty() || doc.get().get(IndexFields.TOKENS) == null) {
            return Optional.empty();
        }
        Set<String> tokens = new LinkedHashSet<>(
                Arrays.asList(doc.get().get(IndexFields.TOKENS).split(IndexFields.TOKEN_SEPARATOR)));
        return Optional.of(searcher(algorithm).search(tokens, k, doc.get().get(IndexFields.TABLE)));
    }

    /** @return i token memorizzati della colonna, se presenti */
    public Optional<Set<String>> tokensOf(String columnId) throws IOException {
        return storedColumn(columnId)
                .map(d -> d.get(IndexFields.TOKENS))
                .map(t -> new LinkedHashSet<>(Arrays.asList(t.split(IndexFields.TOKEN_SEPARATOR))));
    }

    /** @return numero di colonne indicizzate (documenti vivi) */
    public int numColumns() {
        return reader.numDocs();
    }

    /** @return il reader Lucene corrente (per analisi avanzate) */
    public DirectoryReader reader() {
        return reader;
    }

    private Optional<Document> storedColumn(String columnId) throws IOException {
        TopDocs top = new IndexSearcher(reader).search(new TermQuery(new Term(IndexFields.ID, columnId)), 1);
        if (top.scoreDocs.length == 0) {
            return Optional.empty();
        }
        return Optional.of(reader.storedFields().document(top.scoreDocs[0].doc));
    }

    @Override
    public void close() throws IOException {
        reader.close();
        if (ownsDirectory) {
            directory.close();
        }
    }
}
