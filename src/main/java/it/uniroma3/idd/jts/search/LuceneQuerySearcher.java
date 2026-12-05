package it.uniroma3.idd.jts.search;

import it.uniroma3.idd.jts.index.IndexFields;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.BooleanClause;
import org.apache.lucene.search.BooleanQuery;
import org.apache.lucene.search.ConstantScoreQuery;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.search.TopScoreDocCollectorManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Baseline: stessa semantica di MergeList ma delegata al motore di query di Lucene.
 *
 * <p>La query è un {@link BooleanQuery} con una clausola SHOULD
 * {@code ConstantScoreQuery(values:token)} per ogni token: ogni clausola soddisfatta vale
 * esattamente 1, quindi lo score di un documento è proprio |Q ∩ X|. Lucene unisce le
 * posting list in modo document-at-a-time e mantiene un heap dei top-k (a parità di score
 * vince il docId minore, come in {@link MergeListSearcher}).</p>
 */
public final class LuceneQuerySearcher implements JoinSearcher {

    static {
        // una colonna query può avere migliaia di valori distinti
        IndexSearcher.setMaxClauseCount(Integer.MAX_VALUE);
    }

    private final IndexReader reader;
    private final IndexSearcher searcher;

    public LuceneQuerySearcher(IndexReader reader) {
        this.reader = Objects.requireNonNull(reader);
        this.searcher = new IndexSearcher(reader);
        this.searcher.setQueryCache(null);
    }

    @Override
    public String name() {
        return "LuceneBooleanQuery";
    }

    @Override
    public SearchResult search(Set<String> queryTokens, int k, String excludeTableId) throws IOException {
        TopK.checkK(k);
        long start = System.nanoTime();
        BooleanQuery.Builder builder = new BooleanQuery.Builder();
        int tokensFound = 0;
        long postings = 0;
        for (String token : queryTokens) {
            Term term = new Term(IndexFields.VALUES, token);
            int df = reader.docFreq(term);
            if (df > 0) {
                tokensFound++;
                postings += df;
            }
            builder.add(new ConstantScoreQuery(new TermQuery(term)), BooleanClause.Occur.SHOULD);
        }
        if (excludeTableId != null) {
            builder.add(new TermQuery(new Term(IndexFields.TABLE, excludeTableId)), BooleanClause.Occur.MUST_NOT);
        }
        TopDocs top = searcher.search(builder.build(), new TopScoreDocCollectorManager(k, Integer.MAX_VALUE));
        List<JoinResult> hits = new ArrayList<>(top.scoreDocs.length);
        for (ScoreDoc sd : top.scoreDocs) {
            hits.add(StoredColumns.toResult(reader, sd.doc, Math.round(sd.score), queryTokens.size()));
        }
        return new SearchResult(hits, queryTokens.size(), tokensFound, postings,
                (int) top.totalHits.value(), System.nanoTime() - start);
    }
}
