package it.uniroma3.idd.jts.search;

import it.uniroma3.idd.jts.index.IndexFields;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.index.NumericDocValues;

import java.io.IOException;

import static org.apache.lucene.search.DocIdSetIterator.NO_MORE_DOCS;

/**
 * Pure Fabrication che carica una volta per reader le cardinalità {@code |X|}
 * dal {@code NumericDocValuesField} {@link IndexFields#SIZE} per lookup in {@code O(1)}.
 */
final class ColumnSizes {

    private ColumnSizes() {
    }

    static int[] load(IndexReader reader) throws IOException {
        int[] sizes = new int[reader.maxDoc()];
        for (LeafReaderContext leaf : reader.leaves()) {
            NumericDocValues dv = leaf.reader().getNumericDocValues(IndexFields.SIZE);
            if (dv == null) {
                continue;
            }
            for (int doc = dv.nextDoc(); doc != NO_MORE_DOCS; doc = dv.nextDoc()) {
                sizes[leaf.docBase + doc] = (int) dv.longValue();
            }
        }
        return sizes;
    }
}
