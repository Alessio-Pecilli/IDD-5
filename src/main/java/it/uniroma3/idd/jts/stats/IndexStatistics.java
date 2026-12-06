package it.uniroma3.idd.jts.stats;

import it.uniroma3.idd.jts.index.IndexFields;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.MultiTerms;
import org.apache.lucene.index.Terms;
import org.apache.lucene.index.TermsEnum;
import org.apache.lucene.util.BytesRef;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Statistiche dell'indice invertito: dimensione del dizionario, distribuzione delle lunghezze
 * delle posting list (cioè della frequenza f<sub>x</sub> dei valori, che determina il costo di
 * MergeList) e valori più frequenti.
 *
 * @param distinctTokens       |U|, numero di token distinti nel dizionario
 * @param totalPostings        Σ f<sub>x</sub>, numero totale di elementi nelle posting list
 * @param postingListLengths   distribuzione delle lunghezze delle posting list
 * @param mostFrequent         i token più frequenti (token → f<sub>x</sub>), in ordine decrescente
 */
public record IndexStatistics(long distinctTokens, long totalPostings, Histogram postingListLengths,
                              Map<String, Integer> mostFrequent) {

    /** Analizza il campo dei valori dell'indice. */
    public static IndexStatistics compute(IndexReader reader, int topN) throws IOException {
        Histogram lengths = new Histogram();
        PriorityQueue<Map.Entry<String, Integer>> heap =
                new PriorityQueue<>(Comparator.comparingInt(Map.Entry::getValue));
        long distinct = 0;
        long postings = 0;
        Terms terms = MultiTerms.getTerms(reader, IndexFields.VALUES);
        if (terms != null) {
            TermsEnum te = terms.iterator();
            for (BytesRef term = te.next(); term != null; term = te.next()) {
                int df = te.docFreq();
                distinct++;
                postings += df;
                lengths.add(df);
                if (heap.size() < topN) {
                    heap.add(Map.entry(term.utf8ToString(), df));
                } else if (topN > 0 && df > heap.peek().getValue()) {
                    heap.poll();
                    heap.add(Map.entry(term.utf8ToString(), df));
                }
            }
        }
        List<Map.Entry<String, Integer>> top = new ArrayList<>(heap);
        top.sort(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
        Map<String, Integer> mostFrequent = new LinkedHashMap<>();
        top.forEach(e -> mostFrequent.put(e.getKey(), e.getValue()));
        return new IndexStatistics(distinct, postings, lengths, mostFrequent);
    }

    /** @return report serializzabile in JSON */
    public Map<String, Object> toReport() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("distinctTokens", distinctTokens);
        r.put("totalPostings", totalPostings);
        r.put("avgPostingListLength", postingListLengths.mean());
        r.put("postingListLengthSummary", postingListLengths.summary());
        r.put("postingListLengthDistribution", postingListLengths.counts());
        r.put("mostFrequentTokens", mostFrequent);
        return r;
    }
}
