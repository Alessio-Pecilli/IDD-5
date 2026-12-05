package it.uniroma3.idd.jts.search;

import it.uniroma3.idd.jts.index.IndexFields;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexReader;

import java.io.IOException;

/** Conversione dei documenti Lucene memorizzati in {@link JoinResult}. */
final class StoredColumns {

    private StoredColumns() {
    }

    static JoinResult toResult(IndexReader reader, int doc, int overlap, int querySize) throws IOException {
        Document d = reader.storedFields().document(doc);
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
