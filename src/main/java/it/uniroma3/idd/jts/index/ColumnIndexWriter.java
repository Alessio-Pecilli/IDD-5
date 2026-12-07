package it.uniroma3.idd.jts.index;

import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.model.ColumnType;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.ValueNormalizer;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.FieldType;
import org.apache.lucene.document.NumericDocValuesField;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.index.IndexOptions;
import org.apache.lucene.index.IndexWriter;
import org.apache.lucene.index.IndexWriterConfig;
import org.apache.lucene.index.Term;
import org.apache.lucene.store.Directory;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;

/**
 * Costruisce l'indice invertito <i>valore → posting list di colonne</i> su cui opera
 * MergeList, usando Apache Lucene.
 *
 * <p>Ogni colonna è un documento Lucene; ogni valore distinto normalizzato della colonna
 * è un termine (non analizzato) del campo {@link IndexFields#VALUES}. Il dizionario dei
 * termini di Lucene è quindi esattamente il dizionario dei token e la posting list di un
 * termine è la lista delle colonne che contengono quel valore.</p>
 *
 * <p>L'indice è <b>dinamico</b>: {@link #addTable(Table)} fa un upsert (le colonne di una
 * tabella con lo stesso id vengono sostituite), {@link #deleteTable(String)} la rimuove,
 * e un indice esistente può essere riaperto in append.</p>
 */
public final class ColumnIndexWriter implements Closeable {

    /** Tipo del campo dei valori: solo docId nelle posting list (niente freq/posizioni/norme). */
    static final FieldType VALUES_TYPE = new FieldType();

    static {
        VALUES_TYPE.setIndexOptions(IndexOptions.DOCS);
        VALUES_TYPE.setTokenized(false);
        VALUES_TYPE.setOmitNorms(true);
        VALUES_TYPE.setStored(false);
        VALUES_TYPE.freeze();
    }

    /** Alias di {@link IndexFields#MAX_TOKEN_LENGTH} per compatibilità. */
    public static final int MAX_TOKEN_LENGTH = IndexFields.MAX_TOKEN_LENGTH;

    /** Ogni quante tabelle viene invocata la callback di avanzamento. */
    public static final int PROGRESS_STEP = 10_000;

    private final IndexWriter writer;
    private final ValueNormalizer normalizer;
    private final int minDistinctValues;
    private final boolean storeTokens;
    private boolean freshIndex;

    /**
     * @param directory         directory Lucene in cui scrivere
     * @param normalizer        normalizzatore dei valori (lo stesso va usato in ricerca)
     * @param create            {@code true} per ricreare l'indice da zero, {@code false} per append
     * @param minDistinctValues colonne con meno valori distinti non vengono indicizzate
     * @param storeTokens       se {@code true} memorizza i token della colonna, permettendo
     *                          di usare una colonna indicizzata come query
     */
    public ColumnIndexWriter(Directory directory, ValueNormalizer normalizer, boolean create,
                             int minDistinctValues, boolean storeTokens) throws IOException {
        this.normalizer = Objects.requireNonNull(normalizer);
        this.minDistinctValues = Math.max(1, minDistinctValues);
        this.storeTokens = storeTokens;
        this.freshIndex = create;
        IndexWriterConfig config = new IndexWriterConfig()
                .setOpenMode(create ? IndexWriterConfig.OpenMode.CREATE : IndexWriterConfig.OpenMode.CREATE_OR_APPEND)
                .setRAMBufferSizeMB(256);
        this.writer = new IndexWriter(directory, config);
    }

    /** Writer con impostazioni predefinite: ricrea l'indice, min 1 valore, token memorizzati. */
    public ColumnIndexWriter(Directory directory, ValueNormalizer normalizer) throws IOException {
        this(directory, normalizer, true, 1, true);
    }

    /**
     * Indicizza (o reindicizza) tutte le colonne di una tabella.
     *
     * @return numero di colonne effettivamente indicizzate
     */
    public int addTable(Table table) throws IOException {
        freshIndex = false;
        return indexTable(table, false);
    }

    /**
     * Indicizza tutte le tabelle di una sorgente ed effettua il commit (single-thread).
     *
     * @param limit    numero massimo di tabelle da leggere ({@code <= 0} = tutte)
     * @param progress callback invocata ogni {@link #PROGRESS_STEP} tabelle con il numero di tabelle lette
     * @return statistiche dell'indicizzazione
     */
    public IndexingReport addAll(TableSource source, long limit, LongConsumer progress) throws IOException {
        return addAll(source, limit, 1, progress);
    }

    /**
     * Indicizza tutte le tabelle di una sorgente con {@code threads} worker ed effettua il commit.
     * Su indice nuovo usa {@code addDocuments} (bulk senza delete-by-term).
     */
    public IndexingReport addAll(TableSource source, long limit, int threads, LongConsumer progress)
            throws IOException {
        if (threads < 1) {
            throw new IllegalArgumentException("threads deve essere >= 1: " + threads);
        }
        long start = System.nanoTime();
        AtomicLong columns = new AtomicLong();
        boolean bulk = freshIndex;
        freshIndex = false;
        long tables;
        if (threads == 1) {
            tables = source.forEach(limit, PROGRESS_STEP, progress,
                    table -> columns.addAndGet(indexTable(table, bulk)));
        } else {
            try (ParallelIndexer indexer = new ParallelIndexer(threads)) {
                tables = source.forEach(limit, PROGRESS_STEP, progress,
                        table -> indexer.submit(() -> columns.addAndGet(indexTable(table, bulk))));
                indexer.await();
            }
        }
        commit();
        return new IndexingReport(tables, columns.get(), System.nanoTime() - start);
    }

    /** Rimuove dall'indice tutte le colonne della tabella indicata. */
    public void deleteTable(String tableId) throws IOException {
        freshIndex = false;
        writer.deleteDocuments(new Term(IndexFields.TABLE, tableId));
    }

    private int indexTable(Table table, boolean bulk) throws IOException {
        List<Document> docs = toDocuments(table);
        if (bulk) {
            if (!docs.isEmpty()) {
                writer.addDocuments(docs);
            }
        } else {
            writer.updateDocuments(new Term(IndexFields.TABLE, table.id()), docs);
        }
        return docs.size();
    }

    private List<Document> toDocuments(Table table) {
        List<Document> docs = new ArrayList<>();
        for (Column column : table.columns()) {
            Set<String> tokens = IndexFields.indexableTokens(column, normalizer);
            if (tokens.size() >= minDistinctValues) {
                docs.add(toDocument(table, column, tokens));
            }
        }
        return docs;
    }

    /** Rende visibili ai lettori le modifiche effettuate. */
    public void commit() throws IOException {
        writer.commit();
    }

    /** Unisce i segmenti in uno solo (ricerca leggermente più veloce su indici statici). */
    public void forceMerge() throws IOException {
        writer.forceMerge(1);
    }

    @Override
    public void close() throws IOException {
        writer.close();
    }

    private Document toDocument(Table table, Column column, Set<String> tokens) {
        Document doc = new Document();
        doc.add(new StringField(IndexFields.ID, column.id(), Field.Store.YES));
        doc.add(new StringField(IndexFields.TABLE, table.id(), Field.Store.YES));
        doc.add(new StoredField(IndexFields.COLUMN, column.index()));
        doc.add(new StoredField(IndexFields.HEADER, column.header()));
        doc.add(new StoredField(IndexFields.CONTEXT, table.context()));
        doc.add(new StoredField(IndexFields.SIZE, tokens.size()));
        doc.add(new NumericDocValuesField(IndexFields.SIZE, tokens.size()));
        ColumnType type = ColumnType.ofValues(tokens);
        doc.add(new StoredField(IndexFields.TYPE, type.name()));
        doc.add(new NumericDocValuesField(IndexFields.TYPE, type.ordinal()));
        if (storeTokens) {
            doc.add(new StoredField(IndexFields.TOKENS, IndexFields.encodeTokens(tokens)));
        }
        for (String token : tokens) {
            doc.add(new Field(IndexFields.VALUES, token, VALUES_TYPE));
        }
        return doc;
    }

    /**
     * Esito di un'indicizzazione massiva.
     *
     * @param tables       tabelle lette
     * @param columns      colonne indicizzate
     * @param elapsedNanos tempo impiegato
     */
    public record IndexingReport(long tables, long columns, long elapsedNanos) {
    }
}
