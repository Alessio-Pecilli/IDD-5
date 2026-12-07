package it.uniroma3.idd.jts.search;

import it.uniroma3.idd.jts.index.IndexFields;
import it.uniroma3.idd.jts.model.ColumnType;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.index.NumericDocValues;

import java.io.IOException;
import java.util.Arrays;

import static org.apache.lucene.search.DocIdSetIterator.NO_MORE_DOCS;

/**
 * Pure Fabrication che carica in memoria i tipi colonna ({@link ColumnType})
 * dal {@code NumericDocValuesField} {@link IndexFields#TYPE} ({@code 1 byte/colonna}).
 */
final class ColumnTypes {

    private ColumnTypes() {
    }

    /** @return array {@code byte[maxDoc]} con l'ordinale di {@link ColumnType}, oppure {@code -1} se assente */
    static byte[] load(IndexReader reader) throws IOException {
        byte[] types = new byte[reader.maxDoc()];
        Arrays.fill(types, (byte) -1);
        for (LeafReaderContext leaf : reader.leaves()) {
            NumericDocValues dv = leaf.reader().getNumericDocValues(IndexFields.TYPE);
            if (dv == null) {
                continue;
            }
            for (int doc = dv.nextDoc(); doc != NO_MORE_DOCS; doc = dv.nextDoc()) {
                types[leaf.docBase + doc] = (byte) dv.longValue();
            }
        }
        return types;
    }

    static boolean matches(byte[] columnTypes, int doc, byte expectedOrdinal) {
        byte actual = columnTypes[doc];
        return actual < 0 || actual == expectedOrdinal;
    }
}
