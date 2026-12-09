package it.uniroma3.idd.jts.cli;

import it.uniroma3.idd.jts.JoinableTableSearch;
import it.uniroma3.idd.jts.JoinableTableSearch.Algorithm;
import it.uniroma3.idd.jts.eval.Experiments;
import it.uniroma3.idd.jts.eval.QuerySampler;
import it.uniroma3.idd.jts.eval.QuerySampler.QueryColumn;
import it.uniroma3.idd.jts.index.ColumnIndexWriter;
import it.uniroma3.idd.jts.io.CsvTableSource;
import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.Normalizers;
import it.uniroma3.idd.jts.normalize.ValueNormalizer;
import it.uniroma3.idd.jts.search.BruteForceSearcher;
import it.uniroma3.idd.jts.search.JoinResult;
import it.uniroma3.idd.jts.search.JoinSearcher;
import it.uniroma3.idd.jts.search.LuceneQuerySearcher;
import it.uniroma3.idd.jts.search.MergeListSearcher;
import it.uniroma3.idd.jts.search.SearchResult;
import it.uniroma3.idd.jts.stats.DatasetStatistics;
import it.uniroma3.idd.jts.stats.IndexStatistics;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Interfaccia a riga di comando. Esegui {@code java -jar target/jts.jar help} per l'elenco dei comandi.
 */
public final class Main {

    /** Terminazione del processo (sostituibile nei test). */
    static IntConsumer exit = System::exit;

    static final String USAGE = """
            Joinable Table Search — MergeList su Apache Lucene

            Uso: java -jar target/jts.jar <comando> [opzioni]

            Comandi:
              stats   --data <file|dir> --out <dir> [--limit N]
                      statistiche del dataset (righe, colonne, nulli, valori distinti, tipi, ...)
              index   --data <file|dir> --index <dir> [--limit N] [--min-distinct 1]
                      [--append] [--no-tokens] [--merge] [--out <dir>]
                      costruisce (o aggiorna) l'indice invertito valore -> colonne
              index-stats --index <dir> --out <dir> [--top 50]
                      dizionario e distribuzione delle lunghezze delle posting list
              search  --index <dir> (--values "a|b|c" | --column <tableId#i> | --csv <file> --col <i>)
                      [--k 10] [--algo mergelist|lucene]
                      top-k colonne joinabili
              eval    --index <dir> --out <dir> [--queries 1000] [--k 10] [--min-size 5]
                      [--max-size 1000000] [--seed 42] [--warmup 50] [--data <file|dir> --subset 20000]
                      esperimenti di correttezza, efficienza ed efficacia
              demo    --index <dir> [--k 10]
                      sessione interattiva
              help    questo messaggio

            Opzione comune: --normalizer standard|lowercase|exact (default: standard)
            Formati supportati: dataset "tables" di Mentor (.json, .json.gz, .tar.gz) e CSV/TSV (file o cartella).
            """;

    private static final Pattern URL_QUERY_REF = Pattern.compile("\\?[^#]*?ref=");

    private final InputStream in;
    private final PrintStream out;
    private final PrintStream err;
    /** Ultimi risultati stampati (per il comando {@code use <n>} della demo). */
    private List<JoinResult> lastHits = List.of();

    Main(InputStream in, PrintStream out, PrintStream err) {
        this.in = in;
        this.out = out;
        this.err = err;
    }

    public static void main(String[] argv) {
        PrintStream utf8Out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        PrintStream utf8Err = new PrintStream(System.err, true, StandardCharsets.UTF_8);
        exit.accept(new Main(System.in, utf8Out, utf8Err).run(argv));
    }

    /** Esegue un comando. @return codice di uscita (0 = successo) */
    int run(String[] argv) {
        try {
            Args args = new Args(argv);
            ValueNormalizer normalizer = Normalizers.byName(args.get("normalizer", "standard"));
            switch (args.command()) {
                case "stats" -> stats(args, normalizer);
                case "index" -> index(args, normalizer);
                case "index-stats" -> indexStats(args);
                case "search" -> search(args, normalizer);
                case "eval" -> eval(args, normalizer);
                case "demo" -> demo(args, normalizer);
                case "help", "--help", "-h" -> out.print(USAGE);
                default -> throw new IllegalArgumentException("Comando sconosciuto: " + args.command());
            }
            return 0;
        } catch (IllegalArgumentException e) {
            err.println("Errore: " + e.getMessage());
            err.println("Usa 'help' per l'elenco dei comandi.");
            return 2;
        } catch (IOException | RuntimeException e) {
            err.println("Errore: " + e);
            return 1;
        }
    }

    // ------------------------------------------------------------------ stats

    private void stats(Args args, ValueNormalizer normalizer) throws IOException {
        TableSource source = TableSource.open(args.path("data"));
        long start = System.nanoTime();
        DatasetStatistics stats = DatasetStatistics.compute(source, normalizer, args.longValue("limit", 0),
                50_000, this::progress);
        Map<String, Object> report = stats.toReport();
        report.put("elapsedSeconds", seconds(start));
        Path file = Reports.writeJson(args.path("out"), "dataset-stats.json", report);
        out.printf(Locale.ROOT, "Tabelle: %,d  Colonne: %,d  Celle: %,d  Nulli: %,d%n",
                stats.tables(), stats.columns(), stats.cells(), stats.nullCells());
        out.printf(Locale.ROOT, "Righe medie: %.2f  Colonne medie: %.2f  Nulli medi per tabella: %.2f%n",
                stats.rowsPerTable().mean(), stats.columnsPerTable().mean(), stats.nullsPerTable().mean());
        out.println("Report: " + file);
    }

    /** Stampa l'avanzamento delle operazioni lunghe. */
    void progress(long tables) {
        out.printf("  ... %,d tabelle%n", tables);
    }

    // ------------------------------------------------------------------ index

    private void index(Args args, ValueNormalizer normalizer) throws IOException {
        TableSource source = TableSource.open(args.path("data"));
        Path indexDir = args.path("index");
        ColumnIndexWriter.IndexingReport report;
        long mergeStart;
        try (Directory dir = FSDirectory.open(indexDir);
             ColumnIndexWriter writer = new ColumnIndexWriter(dir, normalizer, !args.flag("append"),
                     args.intValue("min-distinct", 1), !args.flag("no-tokens"))) {
            report = writer.addAll(source, args.longValue("limit", 0), this::progress);
            mergeStart = System.nanoTime();
            if (args.flag("merge")) {
                writer.forceMerge();
                writer.commit();
            }
        }
        double mergeSeconds = seconds(mergeStart);
        long bytes = directorySize(indexDir);
        out.printf(Locale.ROOT, "Indicizzate %,d colonne da %,d tabelle in %.1f s (indice: %.1f MB)%n",
                report.columns(), report.tables(), report.elapsedNanos() / 1e9, bytes / 1e6);
        if (args.has("out")) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("tables", report.tables());
            r.put("columns", report.columns());
            r.put("indexingSeconds", report.elapsedNanos() / 1e9);
            r.put("forceMergeSeconds", mergeSeconds);
            r.put("indexBytes", bytes);
            r.put("normalizer", args.get("normalizer", "standard"));
            r.put("minDistinct", args.intValue("min-distinct", 1));
            out.println("Report: " + Reports.writeJson(args.path("out"), "indexing.json", r));
        }
    }

    static long directorySize(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum();
        }
    }

    private void indexStats(Args args) throws IOException {
        try (Directory dir = FSDirectory.open(args.path("index")); DirectoryReader reader = DirectoryReader.open(dir)) {
            IndexStatistics stats = IndexStatistics.compute(reader, args.intValue("top", 50));
            Map<String, Object> report = stats.toReport();
            report.put("columns", reader.numDocs());
            report.put("segments", reader.leaves().size());
            Path file = Reports.writeJson(args.path("out"), "index-stats.json", report);
            out.printf(Locale.ROOT, "Colonne: %,d  Token distinti |U|: %,d  Postings: %,d  Lunghezza media: %.2f%n",
                    reader.numDocs(), stats.distinctTokens(), stats.totalPostings(), stats.postingListLengths().mean());
            out.println("Report: " + file);
        }
    }

    // ------------------------------------------------------------------ search / demo

    private void search(Args args, ValueNormalizer normalizer) throws IOException {
        int k = args.intValue("k", 10);
        Algorithm algorithm = algorithm(args.get("algo", "mergelist"));
        try (JoinableTableSearch jts = JoinableTableSearch.open(args.path("index"), normalizer)) {
            SearchResult result;
            if (args.has("column")) {
                result = jts.searchByColumn(args.require("column"), k, algorithm).orElseThrow(
                        () -> new IllegalArgumentException("Colonna non trovata (o token non memorizzati): "
                                + args.require("column")));
            } else {
                Set<String> tokens = jts.tokens(queryValues(args));
                result = jts.searcher(algorithm).search(tokens, k);
            }
            print(result);
        }
    }

    private List<String> queryValues(Args args) throws IOException {
        if (args.has("values")) {
            return Arrays.asList(args.require("values").split("\\|"));
        }
        if (args.has("csv")) {
            int col = args.intValue("col", 0);
            try (Stream<Table> tables = new CsvTableSource(args.path("csv")).stream()) {
                Table table = tables.findFirst().orElseThrow();
                if (col < 0 || col >= table.numColumns()) {
                    throw new IllegalArgumentException("Colonna " + col + " inesistente nel CSV");
                }
                return table.columns().get(col).rawValues();
            }
        }
        throw new IllegalArgumentException("Specificare --values, --column oppure --csv");
    }

    static Algorithm algorithm(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "mergelist", "merge-list", "ml" -> Algorithm.MERGE_LIST;
            case "lucene" -> Algorithm.LUCENE;
            default -> throw new IllegalArgumentException("Algoritmo sconosciuto: " + name);
        };
    }

    private void print(SearchResult r) {
        out.printf(Locale.ROOT, "|Q| = %d, token nel dizionario = %d, postings letti = %,d, candidati = %,d, tempo = %.2f ms%n",
                r.querySize(), r.tokensFound(), r.postingsRead(), r.candidates(), r.elapsedMillis());
        lastHits = r.hits();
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

    private void searchColumn(JoinableTableSearch jts, String columnId, int k, Algorithm algorithm) throws IOException {
        Optional<SearchResult> r = jts.searchByColumn(columnId, k, algorithm);
        if (r.isPresent()) {
            out.println("Colonna query: " + displayId(columnId));
            out.println("Q = " + abbreviate(String.valueOf(jts.tokensOf(columnId).orElseThrow()), 200));
            print(r.get());
        } else {
            out.println("Colonna non trovata: " + columnId);
        }
    }

    static String abbreviate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }

    private void demo(Args args, ValueNormalizer normalizer) throws IOException {
        int k = args.intValue("k", 10);
        Algorithm algorithm = Algorithm.MERGE_LIST;
        try (JoinableTableSearch jts = JoinableTableSearch.open(args.path("index"), normalizer)) {
            out.printf("Indice aperto: %,d colonne. Comandi: values a | b | c  —  sample  —  use <n>  —"
                    + "  column <id>  —  k <n>  —  algo mergelist|lucene  —  quit%n", jts.numColumns());
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            long seed = 1;
            String line;
            boolean running = true;
            out.print("jts> ");
            while (running && (line = reader.readLine()) != null) {
                String cmd = line.strip();
                int space = cmd.indexOf(' ');
                String verb = space < 0 ? cmd : cmd.substring(0, space);
                String arg = space < 0 ? "" : cmd.substring(space + 1).strip();
                try {
                    switch (verb) {
                        case "quit", "exit" -> running = false;
                        case "" -> {
                            // riga vuota
                        }
                        case "k" -> k = Integer.parseInt(arg);
                        case "algo" -> algorithm = algorithm(arg);
                        case "values" -> print(jts.searcher(algorithm).search(
                                jts.tokens(Arrays.asList(arg.split("\\|"))), k));
                        case "column" -> searchColumn(jts, arg, k, algorithm);
                        case "use" -> {
                            int n = Integer.parseInt(arg);
                            if (n < 1 || n > lastHits.size()) {
                                throw new IllegalArgumentException("Nessun risultato numero " + n);
                            }
                            searchColumn(jts, lastHits.get(n - 1).columnId(), k, algorithm);
                        }
                        case "sample" -> {
                            List<QueryColumn> q = QuerySampler.sample(jts.reader(), 1, 5, 50, seed++);
                            if (q.isEmpty()) {
                                out.println("Nessuna colonna campionabile.");
                            } else {
                                out.println("Colonna query: " + displayId(q.getFirst().columnId())
                                        + " [" + q.getFirst().header() + "]");
                                out.println("Q = " + abbreviate(String.valueOf(q.getFirst().tokens()), 200));
                                print(jts.searcher(algorithm).search(q.getFirst().tokens(), k, q.getFirst().tableId()));
                            }
                        }
                        default -> out.println("Comando sconosciuto: " + verb);
                    }
                } catch (IllegalArgumentException e) {
                    out.println("Errore: " + e.getMessage());
                }
                if (running) {
                    out.print("jts> ");
                }
            }
        }
    }

    // ------------------------------------------------------------------ eval

    private void eval(Args args, ValueNormalizer normalizer) throws IOException {
        Path outDir = args.path("out");
        int k = args.intValue("k", 10);
        int n = args.intValue("queries", 1000);
        int minSize = args.intValue("min-size", 5);
        int maxSize = args.intValue("max-size", 1_000_000);
        long seed = args.longValue("seed", 42);
        Map<String, Object> all = new LinkedHashMap<>();

        try (Directory dir = FSDirectory.open(args.path("index")); DirectoryReader reader = DirectoryReader.open(dir)) {
            List<QueryColumn> queries = QuerySampler.sample(reader, n, minSize, maxSize, seed);
            out.printf("Query campionate: %d (|Q| in [%d, %d])%n", queries.size(), minSize, maxSize);
            JoinSearcher mergeList = new MergeListSearcher(reader);
            JoinSearcher mergeListHash = new MergeListSearcher(reader, MergeListSearcher.Counts.HASH_MAP);
            JoinSearcher lucene = new LuceneQuerySearcher(reader);

            out.println("[1/4] Correttezza: MergeList vs Lucene BooleanQuery sull'indice completo");
            Experiments.Report c = Experiments.correctness(lucene, List.of(mergeList, mergeListHash), queries, k);
            Reports.writeCsv(outDir, "correctness-full.csv", c.csvHeader(), c.rows());
            all.put("correctnessFullIndex", c.summary());

            out.println("[2/4] Efficienza");
            Experiments.Report e = Experiments.efficiency(List.of(mergeList, mergeListHash, lucene), queries, k,
                    args.intValue("warmup", 50));
            Reports.writeCsv(outDir, "efficiency.csv", e.csvHeader(), e.rows());
            all.put("efficiency", e.summary());
            all.put("latencyVsK", Experiments.latencyVsK(List.of(mergeList, mergeListHash, lucene),
                    queries.subList(0, Math.min(200, queries.size())), new int[]{1, 5, 10, 50, 100}));

            out.println("[3/4] Efficacia");
            Experiments.Report q = Experiments.effectiveness(mergeList, queries, k);
            Reports.writeCsv(outDir, "effectiveness.csv", q.csvHeader(), q.rows());
            all.put("effectiveness", q.summary());
        }

        if (args.has("data")) {
            int subset = args.intValue("subset", 20_000);
            out.printf("[4/4] Correttezza vs brute force su %,d tabelle%n", subset);
            TableSource source = TableSource.open(args.path("data"));
            List<Table> tables;
            try (Stream<Table> s = source.stream()) {
                tables = s.limit(subset).toList();
            }
            BruteForceSearcher brute = new BruteForceSearcher(TableSource.of(tables), normalizer, 1);
            try (Directory mem = new ByteBuffersDirectory()) {
                try (ColumnIndexWriter w = new ColumnIndexWriter(mem, normalizer)) {
                    w.addAll(TableSource.of(tables), 0, this::progress);
                }
                try (DirectoryReader reader = DirectoryReader.open(mem)) {
                    List<QueryColumn> queries = QuerySampler.sample(reader, Math.min(n, 500), minSize, maxSize, seed);
                    Experiments.Report c = Experiments.correctness(brute,
                            List.of(new MergeListSearcher(reader),
                                    new MergeListSearcher(reader, MergeListSearcher.Counts.HASH_MAP),
                                    new LuceneQuerySearcher(reader)), queries, k);
                    Reports.writeCsv(outDir, "correctness-bruteforce.csv", c.csvHeader(), c.rows());
                    Map<String, Object> s = new LinkedHashMap<>(c.summary());
                    s.put("tables", tables.size());
                    s.put("columns", brute.size());
                    all.put("correctnessBruteForce", s);
                }
            }
        } else {
            out.println("[4/4] Correttezza vs brute force saltata (specificare --data)");
        }
        out.println("Report: " + Reports.writeJson(outDir, "evaluation.json", all));
    }

    private static double seconds(long startNanos) {
        return (System.nanoTime() - startNanos) / 1e9;
    }
}
