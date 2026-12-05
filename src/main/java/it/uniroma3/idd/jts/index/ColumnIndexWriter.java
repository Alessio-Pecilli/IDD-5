package it.uniroma3.idd.jts.index;

import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Column;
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
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.stream.Stream;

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

    /**
     * Lunghezza massima (in caratteri) di un token indicizzabile: Lucene limita i termini a
     * 32766 byte; valori così lunghi sono testi descrittivi e non chiavi di join.
     */
    public static final int MAX_TOKEN_LENGTH = 1000;

    /** Ogni quante tabelle viene invocata la callback di avanzamento. */
    public static final int PROGRESS_STEP = 10_000;

    private final IndexWriter writer;
    private final ValueNormalizer normalizer;
    private final int minDistinctValues;
    private final boolean storeTokens;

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
        List<Document> docs = new ArrayList<>();
        for (Column column : table.columns()) {
            Set<String> tokens = indexableTokens(column, normalizer);
            if (tokens.size() >= minDistinctValues) {
                docs.add(toDocument(table, column, tokens));
            }
        }
        writer.updateDocuments(new Term(IndexFields.TABLE, table.id()), docs);
        return docs.size();
    }

    /**
     * Token di una colonna che finiscono nell'indice: valori distinti normalizzati non nulli,
     * esclusi quelli più lunghi di {@link #MAX_TOKEN_LENGTH}.
     */
    public static Set<String> indexableTokens(Column column, ValueNormalizer normalizer) {
        Set<String> tokens = column.tokens(normalizer);
        tokens.removeIf(t -> t.length() > MAX_TOKEN_LENGTH);
        return tokens;
    }

    /**
     * Indicizza tutte le tabelle di una sorgente ed effettua il commit.
     *
     * @param limit    numero massimo di tabelle da leggere ({@code <= 0} = tutte)
     * @param progress callback invocata ogni {@link #PROGRESS_STEP} tabelle con il numero di tabelle lette
     * @return statistiche dell'indicizzazione
     */
    public IndexingReport addAll(TableSource source, long limit, LongConsumer progress) throws IOException {
        long start = System.nanoTime();
        long tables = 0;
        long columns = 0;
        try (Stream<Table> stream = source.stream()) {
            Iterator<Table> it = (limit > 0 ? stream.limit(limit) : stream).iterator();
            while (it.hasNext()) {
                columns += addTable(it.next());
                tables++;
                if (tables % PROGRESS_STEP == 0) {
                    progress.accept(tables);
                }
            }
        }
        commit();
        return new IndexingReport(tables, columns, System.nanoTime() - start);
    }

    /** Rimuove dall'indice tutte le colonne della tabella indicata. */
    public void deleteTable(String tableId) throws IOException {
        writer.deleteDocuments(new Term(IndexFields.TABLE, tableId));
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
        if (storeTokens) {
            doc.add(new StoredField(IndexFields.TOKENS, String.join(IndexFields.TOKEN_SEPARATOR, tokens)));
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
