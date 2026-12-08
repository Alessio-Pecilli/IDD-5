package it.uniroma3.idd.jts.cli;

import it.uniroma3.idd.jts.JoinableTableSearch;
import it.uniroma3.idd.jts.JoinableTableSearch.Algorithm;
import it.uniroma3.idd.jts.eval.EvaluationSuite;
import it.uniroma3.idd.jts.index.ColumnIndexWriter;
import it.uniroma3.idd.jts.io.CsvTableSource;
import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.Normalizers;
import it.uniroma3.idd.jts.normalize.ValueNormalizer;
import it.uniroma3.idd.jts.search.JoinSearcher;
import it.uniroma3.idd.jts.search.SearchResult;
import it.uniroma3.idd.jts.search.TieBreaker;
import it.uniroma3.idd.jts.stats.DatasetStatistics;
import it.uniroma3.idd.jts.stats.IndexStatistics;
import it.uniroma3.idd.jts.web.JtsHttpServer;
import it.uniroma3.idd.jts.web.SearchApiService;
import org.apache.lucene.index.DirectoryReader;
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
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.Stream;

/**
 * Facade Controller stateless dell'interfaccia a riga di comando.
 */
public final class Main {

    /** Terminazione del processo (sostituibile nei test). */
    static IntConsumer exit = System::exit;
    /** Attesa sul ciclo di vita del server HTTP (sostituibile nei test). */
    static Consumer<JtsHttpServer> awaitServer = JtsHttpServer::awaitShutdown;

    static final String USAGE = """
            Joinable Table Search — MergeList su Apache Lucene

            Uso: java -jar target/jts.jar <comando> [opzioni]

            Comandi:
              stats   --data <file|dir> --out <dir> [--limit N]
                      statistiche del dataset (righe, colonne, nulli, valori distinti, tipi, ...)
              index   --data <file|dir> --index <dir> [--limit N] [--min-distinct 1]
                      [--append] [--no-tokens] [--threads 1] [--merge] [--out <dir>]
                      costruisce (o aggiorna) l'indice invertito valore -> colonne
              index-stats --index <dir> --out <dir> [--top 50]
                      dizionario e distribuzione delle lunghezze delle posting list
              search  --index <dir> (--values "a|b|c" | --column <tableId#i> | --csv <file> --col <i>)
                      [--k 10] [--algo mergelist|mergeopt|lucene] [--tie-break docid|size] [--same-type]
                      top-k colonne joinabili
              eval    --index <dir> --out <dir> [--queries 1000] [--k 10] [--min-size 5]
                      [--max-size 1000000] [--seed 42] [--warmup 50] [--data <file|dir> --subset 20000]
                      esperimenti di correttezza, efficienza ed efficacia
              demo    --index <dir> [--k 10]
                      sessione interattiva
              serve   --index <dir> [--port 8080] [--host 127.0.0.1] [--static <dir>]
                      avvia il server HTTP con API REST (e frontend statico opzionale) per la demo web
              help    questo messaggio

            Opzione comune: --normalizer standard|enhanced|lowercase|exact (default: standard)
            Formati supportati: dataset "tables" di Mentor (.json, .json.gz, .tar.gz) e CSV/TSV (file o cartella).
            """;

    private final InputStream in;
    private final PrintStream out;
    private final PrintStream err;
    private final ResultPrinter printer;

    Main(InputStream in, PrintStream out, PrintStream err) {
        this.in = in;
        this.out = out;
        this.err = err;
        this.printer = new ResultPrinter(out);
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
                case "serve" -> serve(args, normalizer);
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

    private void stats(Args args, ValueNormalizer normalizer) throws IOException {
        TableSource source = TableSource.open(args.path("data"));
        long start = System.nanoTime();
        DatasetStatistics stats = DatasetStatistics.compute(source, normalizer, args.longValue("limit", 0),
                50_000, printer::progress);
        Map<String, Object> report = stats.toReport();
        report.put("elapsedSeconds", (System.nanoTime() - start) / 1e9);
        Path file = Reports.writeJson(args.path("out"), "dataset-stats.json", report);
        out.printf(Locale.ROOT, "Tabelle: %,d  Colonne: %,d  Celle: %,d  Nulli: %,d%n",
                stats.tables(), stats.columns(), stats.cells(), stats.nullCells());
        out.printf(Locale.ROOT, "Righe medie: %.2f  Colonne medie: %.2f  Nulli medi per tabella: %.2f%n",
                stats.rowsPerTable().mean(), stats.columnsPerTable().mean(), stats.nullsPerTable().mean());
        out.println("Report: " + file);
    }

    private void index(Args args, ValueNormalizer normalizer) throws IOException {
        TableSource source = TableSource.open(args.path("data"));
        Path indexDir = args.path("index");
        int threads = args.intValue("threads", 1);
        ColumnIndexWriter.IndexingReport report;
        long mergeStart;
        try (Directory dir = FSDirectory.open(indexDir);
             ColumnIndexWriter writer = new ColumnIndexWriter(dir, normalizer, !args.flag("append"),
                     args.intValue("min-distinct", 1), !args.flag("no-tokens"))) {
            report = writer.addAll(source, args.longValue("limit", 0), threads, printer::progress);
            mergeStart = System.nanoTime();
            if (args.flag("merge")) {
                writer.forceMerge();
                writer.commit();
            }
        }
        double mergeSeconds = (System.nanoTime() - mergeStart) / 1e9;
        long bytes = directorySize(indexDir);
        out.printf(Locale.ROOT, "Indicizzate %,d colonne da %,d tabelle in %.1f s (indice: %.1f MB)%n",
                report.columns(), report.tables(), report.elapsedNanos() / 1e9, bytes / 1e6);
        if (args.has("out")) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("tables", report.tables());
            r.put("columns", report.columns());
            r.put("threads", threads);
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

    private void search(Args args, ValueNormalizer normalizer) throws IOException {
        int k = args.intValue("k", 10);
        Algorithm algorithm = Algorithm.parse(args.get("algo", "mergelist"));
        TieBreaker tieBreaker = TieBreaker.parse(args.get("tie-break", "docid"));
        boolean sameType = args.flag("same-type");
        try (JoinableTableSearch jts = JoinableTableSearch.open(args.path("index"), normalizer)) {
            JoinSearcher searcher = jts.searcher(algorithm, tieBreaker, sameType);
            SearchResult result;
            if (args.has("column")) {
                result = jts.searchByColumn(args.require("column"), k, searcher).orElseThrow(
                        () -> new IllegalArgumentException("Colonna non trovata (o token non memorizzati): "
                                + args.require("column")));
            } else {
                result = searcher.search(jts.tokens(queryValues(args)), k);
            }
            printer.print(result);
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

    private void eval(Args args, ValueNormalizer normalizer) throws IOException {
        Path outDir = args.path("out");
        EvaluationSuite.Config config = new EvaluationSuite.Config(
                args.path("index"), args.intValue("k", 10), args.intValue("queries", 1000),
                args.intValue("min-size", 5), args.intValue("max-size", 1_000_000),
                args.longValue("seed", 42), args.intValue("warmup", 50),
                args.has("data") ? args.path("data") : null, args.intValue("subset", 20_000));
        EvaluationSuite.Result result = EvaluationSuite.run(config, normalizer, out::println, printer::progress);
        for (EvaluationSuite.CsvFile csv : result.csvFiles()) {
            Reports.writeCsv(outDir, csv.name(), csv.header(), csv.rows());
        }
        out.println("Report: " + Reports.writeJson(outDir, "evaluation.json", result.summary()));
    }

    private void demo(Args args, ValueNormalizer normalizer) throws IOException {
        try (JoinableTableSearch jts = JoinableTableSearch.open(args.path("index"), normalizer);
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            new DemoSession(jts, printer, out, args.intValue("k", 10)).run(reader);
        }
    }

    private void serve(Args args, ValueNormalizer normalizer) throws IOException {
        Path indexDir = args.path("index");
        String host = args.get("host", "127.0.0.1");
        int port = args.intValue("port", 8080);
        Path staticDir = args.has("static") ? args.path("static") : null;
        String normName = args.get("normalizer", "standard");
        try (JoinableTableSearch jts = JoinableTableSearch.open(indexDir, normalizer);
             JtsHttpServer server = new JtsHttpServer(
                     new SearchApiService(jts, indexDir.toAbsolutePath().normalize().getFileName().toString(), normName),
                     host, port, staticDir)) {
            server.start();
            out.printf(Locale.ROOT, "Server HTTP avviato su %s (indice: %,d colonne%s)%n",
                    server.baseUrl(), jts.numColumns(),
                    staticDir == null ? "" : ", frontend: " + staticDir);
            awaitServer.accept(server);
        }
    }
}
