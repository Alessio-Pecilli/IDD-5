package it.uniroma3.idd.jts.search;

import it.uniroma3.idd.jts.index.IndexFields;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.index.PostingsEnum;
import org.apache.lucene.index.Terms;
import org.apache.lucene.index.TermsEnum;
import org.apache.lucene.util.Bits;
import org.apache.lucene.util.BytesRef;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.apache.lucene.search.DocIdSetIterator.NO_MORE_DOCS;

/**
 * Pure Fabrication condivisa tra {@link MergeListSearcher} e {@link MergeOptSearcher}:
 * isola l'accesso al dizionario dei termini, l'esclusione per tabella e la conversione dei top-k.
 */
final class IndexLookups {

    static final int[] NO_EXCLUDED = new int[0];

    private IndexLookups() {
    }

    /** Apre un {@link TermsEnum} sul campo {@link IndexFields#VALUES} per ciascun segmento. */
    static List<TermsEnum> dictionaries(List<LeafReaderContext> leaves) throws IOException {
        List<TermsEnum> dicts = new ArrayList<>(leaves.size());
        for (LeafReaderContext leaf : leaves) {
            dicts.add(Terms.getTerms(leaf.reader(), IndexFields.VALUES).iterator());
        }
        return dicts;
    }

    /** @return docId globali (vivi) dei documenti della tabella esclusa, oppure {@link #NO_EXCLUDED} */
    static int[] excludedDocs(IndexReader reader, String excludeTableId) throws IOException {
        return excludeTableId == null ? NO_EXCLUDED : docsWithTerm(reader, IndexFields.TABLE, excludeTableId);
    }

    /** @return docId globali (vivi) dei documenti che contengono il termine {@code field:value} */
    static int[] docsWithTerm(IndexReader reader, String field, String value) throws IOException {
        int[] docs = new int[8];
        int n = 0;
        BytesRef term = new BytesRef(value);
        for (LeafReaderContext leaf : reader.leaves()) {
            TermsEnum te = Terms.getTerms(leaf.reader(), field).iterator();
            if (!te.seekExact(term)) {
                continue;
            }
            Bits live = leaf.reader().getLiveDocs();
            PostingsEnum pe = te.postings(null, PostingsEnum.NONE);
            for (int doc = pe.nextDoc(); doc != NO_MORE_DOCS; doc = pe.nextDoc()) {
                if (live == null || live.get(doc)) {
                    if (n == docs.length) {
                        docs = Arrays.copyOf(docs, n * 2);
                    }
                    docs[n++] = leaf.docBase + doc;
                }
            }
        }
        return n == 0 ? NO_EXCLUDED : Arrays.copyOf(docs, n);
    }

    /** Scansiona interamente la posting list di {@code term} su tutti i segmenti (con filtro tipo opzionale). */
    static long scanFullTerm(BytesRef term, List<LeafReaderContext> leaves, List<TermsEnum> dictionaries,
                             Set2Count set2count, byte[] columnTypes, byte expectedType) throws IOException {
        boolean exists = false;
        long read = 0;
        PostingsEnum postings = null;
        for (int i = 0; i < leaves.size(); i++) {
            TermsEnum dict = dictionaries.get(i);
            if (!dict.seekExact(term)) {
                continue;
            }
            exists = true;
            LeafReaderContext leaf = leaves.get(i);
            Bits live = leaf.reader().getLiveDocs();
            postings = dict.postings(postings, PostingsEnum.NONE);
            for (int doc = postings.nextDoc(); doc != NO_MORE_DOCS; doc = postings.nextDoc()) {
                if (live != null && !live.get(doc)) {
                    continue;
                }
                read++;
                int global = leaf.docBase + doc;
                if (columnTypes == null || ColumnTypes.matches(columnTypes, global, expectedType)) {
                    set2count.increment(global);
                }
            }
        }
        return exists ? read : -1;
    }

    /** Materializza i {@link TopK.Hit} in {@link JoinResult} caricando solo i campi necessari. */
    static List<JoinResult> toResults(IndexReader reader, List<TopK.Hit> top, int querySize) throws IOException {
        List<JoinResult> hits = new ArrayList<>(top.size());
        for (TopK.Hit hit : top) {
            hits.add(StoredColumns.toResult(reader, hit.doc(), hit.count(), querySize));
        }
        return hits;
    }
}
