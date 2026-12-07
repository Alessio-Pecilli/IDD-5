package it.uniroma3.idd.jts.search;

import it.uniroma3.idd.jts.index.IndexFields;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexReader;

import java.io.IOException;
import java.util.Set;

/** Conversione dei documenti Lucene memorizzati in {@link JoinResult}. */
final class StoredColumns {

    /** Sottoinsieme dei campi memorizzati necessari a {@link JoinResult} (esclude {@code tokens}). */
    private static final Set<String> RESULT_FIELDS = Set.of(
            IndexFields.ID, IndexFields.TABLE, IndexFields.COLUMN,
            IndexFields.HEADER, IndexFields.CONTEXT, IndexFields.SIZE);

    private StoredColumns() {
    }

    static JoinResult toResult(IndexReader reader, int doc, int overlap, int querySize) throws IOException {
        Document d = reader.storedFields().document(doc, RESULT_FIELDS);
        return new JoinResult(
                d.get(IndexFields.ID),
                d.get(IndexFields.TABLE),
                d.getField(IndexFields.COLUMN).numericValue().intValue(),
                d.get(IndexFields.HEADER),
                d.get(IndexFields.CONTEXT),
                overlap,
                d.getField(IndexFields.SIZE).numericValue().intValue(),
                querySize);
    }
}
