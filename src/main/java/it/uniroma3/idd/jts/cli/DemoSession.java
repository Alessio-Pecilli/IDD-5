package it.uniroma3.idd.jts.cli;

import it.uniroma3.idd.jts.JoinableTableSearch;
import it.uniroma3.idd.jts.JoinableTableSearch.Algorithm;
import it.uniroma3.idd.jts.eval.QuerySampler;
import it.uniroma3.idd.jts.eval.QuerySampler.QueryColumn;
import it.uniroma3.idd.jts.search.JoinResult;
import it.uniroma3.idd.jts.search.SearchResult;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Use Case Controller per la sessione interattiva {@code demo}.
 * Mantiene lo stato di sessione (k, algoritmo, seed, ultimi risultati) isolandolo da {@link Main}.
 */
final class DemoSession {

    private final JoinableTableSearch jts;
    private final ResultPrinter printer;
    private final PrintStream out;
    private int k;
    private Algorithm algorithm = Algorithm.MERGE_LIST;
    private long seed = 1;
    private List<JoinResult> lastHits = List.of();
    private boolean running = true;

    DemoSession(JoinableTableSearch jts, ResultPrinter printer, PrintStream out, int k) {
        this.jts = jts;
        this.printer = printer;
        this.out = out;
        this.k = k;
    }

    void run(BufferedReader reader) throws IOException {
        out.printf("Indice aperto: %,d colonne. Comandi: values a | b | c  —  sample  —  use <n>  —"
                + "  column <id>  —  k <n>  —  algo mergelist|lucene  —  quit%n", jts.numColumns());
        out.print("jts> ");
        String line;
        while (running && (line = reader.readLine()) != null) {
            try {
                dispatch(line.strip());
            } catch (IllegalArgumentException e) {
                out.println("Errore: " + e.getMessage());
            }
            if (running) {
                out.print("jts> ");
            }
        }
    }

    private void dispatch(String cmd) throws IOException {
        int space = cmd.indexOf(' ');
        String verb = space < 0 ? cmd : cmd.substring(0, space);
        String arg = space < 0 ? "" : cmd.substring(space + 1).strip();
        switch (verb) {
            case "quit", "exit" -> running = false;
            case "" -> { }
            case "k" -> k = Integer.parseInt(arg);
            case "algo" -> algorithm = Algorithm.parse(arg);
            case "values" -> show(jts.searcher(algorithm).search(jts.tokens(Arrays.asList(arg.split("\\|"))), k));
            case "column" -> searchColumn(arg);
            case "use" -> useHit(Integer.parseInt(arg));
            case "sample" -> sampleQuery();
            default -> out.println("Comando sconosciuto: " + verb);
        }
    }

    private void searchColumn(String columnId) throws IOException {
        Optional<SearchResult> r = jts.searchByColumn(columnId, k, algorithm);
        if (r.isPresent()) {
            out.println("Colonna query: " + ResultPrinter.displayId(columnId));
            out.println("Q = " + ResultPrinter.abbreviate(String.valueOf(jts.tokensOf(columnId).orElseThrow()), 200));
            show(r.get());
        } else {
            out.println("Colonna non trovata: " + columnId);
        }
    }

    private void useHit(int n) throws IOException {
        if (n < 1 || n > lastHits.size()) {
            throw new IllegalArgumentException("Nessun risultato numero " + n);
        }
        searchColumn(lastHits.get(n - 1).columnId());
    }

    private void sampleQuery() throws IOException {
        List<QueryColumn> q = QuerySampler.sample(jts.reader(), 1, 5, 50, seed++);
        if (q.isEmpty()) {
            out.println("Nessuna colonna campionabile.");
            return;
        }
        QueryColumn qc = q.getFirst();
        out.println("Colonna query: " + ResultPrinter.displayId(qc.columnId()) + " [" + qc.header() + "]");
        out.println("Q = " + ResultPrinter.abbreviate(String.valueOf(qc.tokens()), 200));
        show(jts.searcher(algorithm).search(qc.tokens(), k, qc.tableId()));
    }

    private void show(SearchResult result) {
        lastHits = result.hits();
        printer.print(result);
    }
}
