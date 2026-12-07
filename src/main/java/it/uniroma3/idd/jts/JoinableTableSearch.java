package it.uniroma3.idd.jts;

import it.uniroma3.idd.jts.index.IndexFields;
import it.uniroma3.idd.jts.normalize.ValueNormalizer;
import it.uniroma3.idd.jts.search.JoinSearcher;
import it.uniroma3.idd.jts.search.LuceneQuerySearcher;
import it.uniroma3.idd.jts.search.MergeListSearcher;
import it.uniroma3.idd.jts.search.MergeOptSearcher;
import it.uniroma3.idd.jts.search.SearchResult;
import it.uniroma3.idd.jts.search.TieBreaker;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Facciata pensata per il riuso in altri progetti: apre un indice di colonne e risponde a
 * query di joinable table search con MergeList (o con la baseline Lucene).
 */
public final class JoinableTableSearch implements Closeable {

    /** Algoritmo da usare per la ricerca. */
    public enum Algorithm {
        /** MergeList sulle posting list (algoritmo dell'homework). */
        MERGE_LIST(MergeListSearcher::new) {
            @Override
            JoinSearcher create(IndexReader reader, TieBreaker tieBreaker, boolean sameType) throws IOException {
                return new MergeListSearcher(reader, MergeListSearcher.Counts.ARRAY, tieBreaker, sameType);
            }
        },
        /** MergeOpt: variante esatta con ordinamento per docFreq crescente e upper-bound pruning. */
        MERGE_OPT(MergeOptSearcher::new) {
            @Override
            JoinSearcher create(IndexReader reader, TieBreaker tieBreaker, boolean sameType) throws IOException {
                return new MergeOptSearcher(reader, tieBreaker, sameType);
            }
        },
        /** BooleanQuery di Lucene con clausole a score costante (baseline). */
        LUCENE(LuceneQuerySearcher::new) {
            @Override
            JoinSearcher create(IndexReader reader, TieBreaker tieBreaker, boolean sameType) {
                if (tieBreaker != TieBreaker.DOC_ID || sameType) {
                    throw new IllegalArgumentException(
                            "Lucene baseline supporta solo tie-break docid senza --same-type");
                }
                return new LuceneQuerySearcher(reader);
            }
        };

        private final Function<IndexReader, JoinSearcher> factory;

        Algorithm(Function<IndexReader, JoinSearcher> factory) {
            this.factory = factory;
        }

        JoinSearcher create(IndexReader reader) {
            return factory.apply(reader);
        }

        abstract JoinSearcher create(IndexReader reader, TieBreaker tieBreaker, boolean sameType) throws IOException;

        /** Converte il nome testuale dell'algoritmo ({@code mergelist}, {@code mergeopt}, {@code lucene}). */
        public static Algorithm parse(String name) {
            return switch (name.toLowerCase(Locale.ROOT)) {
                case "mergelist", "merge-list", "ml" -> MERGE_LIST;
                case "mergeopt", "merge-opt", "opt" -> MERGE_OPT;
                case "lucene" -> LUCENE;
                default -> throw new IllegalArgumentException("Algoritmo sconosciuto: " + name);
            };
        }
    }

    private final Directory directory;
    private final ValueNormalizer normalizer;
    private final boolean ownsDirectory;
    private final EnumMap<Algorithm, JoinSearcher> searchers = new EnumMap<>(Algorithm.class);
    private DirectoryReader reader;

    private JoinableTableSearch(Directory directory, ValueNormalizer normalizer, boolean ownsDirectory)
            throws IOException {
        this.directory = directory;
        this.normalizer = Objects.requireNonNull(normalizer);
        this.ownsDirectory = ownsDirectory;
        setReader(DirectoryReader.open(directory));
    }

    private void setReader(DirectoryReader newReader) {
        reader = newReader;
        for (Algorithm a : Algorithm.values()) {
            searchers.put(a, a.create(newReader));
        }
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
        return searchers.get(algorithm);
    }

    /** @return un searcher configurato con {@link TieBreaker} e filtro opzionale {@code sameType} */
    public JoinSearcher searcher(Algorithm algorithm, TieBreaker tieBreaker, boolean sameType) throws IOException {
        return algorithm.create(reader, tieBreaker, sameType);
    }

    /** Normalizza dei valori grezzi nell'insieme di token Q. */
    public Set<String> tokens(Collection<String> rawValues) {
        return normalizer.normalizeAll(rawValues);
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
        return searchByColumn(columnId, k, searcher(algorithm));
    }

    /** Variante di {@link #searchByColumn(String, int, Algorithm)} con un {@link JoinSearcher} configurato. */
    public Optional<SearchResult> searchByColumn(String columnId, int k, JoinSearcher searcher) throws IOException {
        Optional<Document> doc = storedColumn(columnId);
        if (doc.isEmpty() || doc.get().get(IndexFields.TOKENS) == null) {
            return Optional.empty();
        }
        Set<String> tokens = IndexFields.decodeTokens(doc.get().get(IndexFields.TOKENS));
        return Optional.of(searcher.search(tokens, k, doc.get().get(IndexFields.TABLE)));
    }

    /** @return i token memorizzati della colonna, se presenti */
    public Optional<Set<String>> tokensOf(String columnId) throws IOException {
        return storedColumn(columnId)
                .map(d -> d.get(IndexFields.TOKENS))
                .map(IndexFields::decodeTokens);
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
