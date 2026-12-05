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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static org.apache.lucene.search.DocIdSetIterator.NO_MORE_DOCS;

/**
 * Algoritmo <b>MergeList</b> per la top-k overlap set similarity search, implementato
 * direttamente sulle strutture di basso livello di Apache Lucene.
 *
 * <ol>
 *   <li>si inizializza la mappa {@code set2count} (colonna → numero di token in comune);</li>
 *   <li>per ogni token della query si consulta il <b>dizionario</b> dei termini
 *       ({@link TermsEnum#seekExact(BytesRef)});</li>
 *   <li>se il token esiste si legge <b>l'intera posting list</b> ({@link PostingsEnum})
 *       incrementando il contatore di ogni colonna candidata;</li>
 *   <li>letti tutti i token, si ordinano i candidati per contatore e si restituiscono i primi k.</li>
 * </ol>
 *
 * <p>Costo: Σ<sub>x ∈ Q ∩ U</sub> L(f<sub>x</sub>), cioè la somma delle lunghezze delle posting
 * list dei token della query, più l'ordinamento dei candidati. L'ordinamento finale usa un
 * heap di dimensione k (O(n log k)); a parità di overlap vince il docId minore.</p>
 */
public final class MergeListSearcher implements JoinSearcher {

    private final IndexReader reader;

    public MergeListSearcher(IndexReader reader) {
        this.reader = Objects.requireNonNull(reader);
    }

    @Override
    public String name() {
        return "MergeList";
    }

    @Override
    public SearchResult search(Set<String> queryTokens, int k, String excludeTableId) throws IOException {
        TopK.checkK(k);
        long start = System.nanoTime();
        Set<Integer> excluded = excludeTableId == null ? Set.of() : docsWithTerm(reader, IndexFields.TABLE, excludeTableId);

        List<LeafReaderContext> leaves = reader.leaves();
        List<TermsEnum> dictionaries = new ArrayList<>(leaves.size());
        for (LeafReaderContext leaf : leaves) {
            // Terms.getTerms restituisce un dizionario vuoto se il segmento non ha il campo
            dictionaries.add(Terms.getTerms(leaf.reader(), IndexFields.VALUES).iterator());
        }

        Map<Integer, int[]> set2count = new HashMap<>();
        int tokensFound = 0;
        long postingsRead = 0;
        PostingsEnum postings = null;
        for (String token : queryTokens) {
            BytesRef term = new BytesRef(token);
            boolean exists = false;
            for (int i = 0; i < leaves.size(); i++) {
                TermsEnum dictionary = dictionaries.get(i);
                if (!dictionary.seekExact(term)) {
                    continue;
                }
                exists = true;
                LeafReaderContext leaf = leaves.get(i);
                Bits live = leaf.reader().getLiveDocs();
                postings = dictionary.postings(postings, PostingsEnum.NONE);
                for (int doc = postings.nextDoc(); doc != NO_MORE_DOCS; doc = postings.nextDoc()) {
                    if (live != null && !live.get(doc)) {
                        continue;
                    }
                    postingsRead++;
                    int global = leaf.docBase + doc;
                    if (!excluded.contains(global)) {
                        set2count.computeIfAbsent(global, d -> new int[1])[0]++;
                    }
                }
            }
            if (exists) {
                tokensFound++;
            }
        }

        List<TopK.Hit> top = TopK.select(set2count, k);
        List<JoinResult> hits = new ArrayList<>(top.size());
        for (TopK.Hit hit : top) {
            hits.add(StoredColumns.toResult(reader, hit.doc(), hit.count(), queryTokens.size()));
        }
        return new SearchResult(hits, queryTokens.size(), tokensFound, postingsRead, set2count.size(),
                System.nanoTime() - start);
    }

    /** @return docId globali (vivi) dei documenti che contengono il termine {@code field:value} */
    static Set<Integer> docsWithTerm(IndexReader reader, String field, String value) throws IOException {
        Set<Integer> docs = new HashSet<>();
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
                    docs.add(leaf.docBase + doc);
                }
            }
        }
        return docs;
    }
}
