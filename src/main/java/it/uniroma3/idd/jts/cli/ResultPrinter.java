package it.uniroma3.idd.jts.cli;

import it.uniroma3.idd.jts.search.JoinResult;
import it.uniroma3.idd.jts.search.SearchResult;

import java.io.PrintStream;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pure Fabrication per la formattazione e stampa dei risultati CLI (Model-View Separation).
 */
final class ResultPrinter {

    private static final Pattern URL_QUERY_REF = Pattern.compile("\\?[^#]*?ref=");

    private final PrintStream out;

    ResultPrinter(PrintStream out) {
        this.out = out;
    }

    /** Stampa l'avanzamento delle operazioni lunghe. */
    void progress(long tables) {
        out.printf("  ... %,d tabelle%n", tables);
    }

    /** Stampa le statistiche di ricerca e la tabella dei top-k risultati. */
    void print(SearchResult r) {
        out.printf(Locale.ROOT, "|Q| = %d, token nel dizionario = %d, postings letti = %,d, candidati = %,d, tempo = %.2f ms%n",
                r.querySize(), r.tokensFound(), r.postingsRead(), r.candidates(), r.elapsedMillis());
        if (r.hits().isEmpty()) {
            out.println("Nessuna colonna joinabile trovata.");
            return;
        }
        out.printf("%-4s %-8s %-8s %-8s %-8s %-28s %s%n", "#", "overlap", "|X|", "contain", "jaccard", "header", "colonna");
        int i = 1;
        for (JoinResult h : r.hits()) {
            out.printf(Locale.ROOT, "%-4d %-8d %-8d %-8.3f %-8.3f %-28s %s%n", i++, h.overlap(), h.columnSize(),
                    h.containment(), h.jaccard(), abbreviate(h.header(), 28), abbreviate(displayId(h.columnId()), 70));
        }
    }

    /**
     * Abbrevia gli id che sono URL (es. le risorse DBpedia del dataset Mentor) per la stampa:
     * {@code http://dbpedia.org/resource/Pagina?dbpv=...&ref=1_2#0} → {@code Pagina ref=1_2#0}.
     */
    static String displayId(String id) {
        if (!id.startsWith("http")) {
            return id;
        }
        int q = id.indexOf('?');
        String s = id.substring(id.lastIndexOf('/', q < 0 ? id.length() - 1 : q) + 1);
        return URL_QUERY_REF.matcher(s).replaceFirst(" ref=");
    }

    static String abbreviate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
