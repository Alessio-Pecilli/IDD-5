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
import java.util.HashSet;
import java.util.List;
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
 *
 * <p>{@code set2count} può essere una {@code HashMap} (versione letterale) o un array denso di
 * contatori riutilizzato tra le query ({@link Counts#ARRAY}, default): stessi risultati, ma senza
 * boxing né allocazioni per candidato. Se l'indice cambia va creato un nuovo searcher sul nuovo reader.</p>
 */
public final class MergeListSearcher implements JoinSearcher {

    /** Implementazione della mappa {@code set2count}. */
    public enum Counts {
        /** Array denso di contatori riutilizzato tra le query (default, nessun boxing). */
        ARRAY,
        /** {@code HashMap<Integer, int[]>}: la versione letterale dell'algoritmo. */
        HASH_MAP
    }

    private final IndexReader reader;
    private final Counts counts;
    /** Un array di contatori per thread: il searcher è thread-safe e non rialloca a ogni query. */
    private final ThreadLocal<Set2Count.ArrayCounts> arrays;

    /** MergeList con {@code set2count} ad array denso. */
    public MergeListSearcher(IndexReader reader) {
        this(reader, Counts.ARRAY);
    }

    public MergeListSearcher(IndexReader reader, Counts counts) {
        this.reader = Objects.requireNonNull(reader);
        this.counts = Objects.requireNonNull(counts);
        this.arrays = ThreadLocal.withInitial(() -> new Set2Count.ArrayCounts(reader.maxDoc()));
    }

    @Override
    public String name() {
        return counts == Counts.ARRAY ? "MergeList" : "MergeList-HashMap";
    }

    private Set2Count newCounts() {
        return counts == Counts.ARRAY ? arrays.get() : new Set2Count.HashMapCounts();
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

        Set2Count set2count = newCounts();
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
                        set2count.increment(global);
                    }
                }
            }
            if (exists) {
                tokensFound++;
            }
        }

        List<TopK.Hit> top = set2count.top(k);
        int candidates = set2count.size();
        set2count.reset();
        List<JoinResult> hits = new ArrayList<>(top.size());
        for (TopK.Hit hit : top) {
            hits.add(StoredColumns.toResult(reader, hit.doc(), hit.count(), queryTokens.size()));
        }
        return new SearchResult(hits, queryTokens.size(), tokensFound, postingsRead, candidates,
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
