package it.uniroma3.idd.jts.cli;

import com.fasterxml.jackson.databind.JsonNode;
import it.uniroma3.idd.jts.JoinableTableSearch.Algorithm;
import it.uniroma3.idd.jts.TestData;
import it.uniroma3.idd.jts.web.JtsHttpServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MainTest {

    @TempDir
    Path tmp;

    private ByteArrayOutputStream out;
    private ByteArrayOutputStream err;
    private Path index;
    private final String toy = TestData.resource("toy").toString();

    @BeforeEach
    void setUp() {
        index = tmp.resolve("index");
    }

    private int runWithInput(String input, String... args) {
        out = new ByteArrayOutputStream();
        err = new ByteArrayOutputStream();
        Main main = new Main(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
        return main.run(args);
    }

    private int run(String... args) {
        return runWithInput("", args);
    }

    private String out() {
        return out.toString(StandardCharsets.UTF_8);
    }

    private String err() {
        return err.toString(StandardCharsets.UTF_8);
    }

    private void buildIndex(String... extra) {
        List<String> args = new ArrayList<>(List.of("index", "--data", toy, "--index", index.toString()));
        args.addAll(List.of(extra));
        assertEquals(0, run(args.toArray(String[]::new)), err());
    }

    @Test
    void helpAndErrors() {
        assertEquals(0, run());
        assertTrue(out().contains("MergeList"));
        assertEquals(0, run("--help"));
        assertEquals(0, run("-h"));
        assertEquals(0, run("help"));
        assertEquals(2, run("boh"));
        assertTrue(err().contains("Comando sconosciuto"));
        assertEquals(2, run("stats", "posizionale"));
        assertEquals(2, run("stats"));
        assertTrue(err().contains("--data"));
        assertEquals(2, run("search", "--index", "x", "--normalizer", "nope"));
        assertEquals(1, run("search", "--index", tmp.resolve("missing").toString(), "--values", "a"));
        assertTrue(err().startsWith("Errore: "));
    }

    @Test
    void mainUsesExitHook() {
        IntConsumer previous = Main.exit;
        List<Integer> codes = new ArrayList<>();
        PrintStream sysOut = System.out;
        PrintStream sysErr = System.err;
        try {
            System.setOut(new PrintStream(new ByteArrayOutputStream()));
            System.setErr(new PrintStream(new ByteArrayOutputStream()));
            Main.exit = codes::add;
            Main.main(new String[]{"help"});
            Main.main(new String[]{"unknown"});
        } finally {
            Main.exit = previous;
            System.setOut(sysOut);
            System.setErr(sysErr);
        }
        assertEquals(List.of(0, 2), codes);
    }

    @Test
    void statsCommandWritesReport() throws IOException {
        Path outDir = tmp.resolve("out");
        assertEquals(0, run("stats", "--data", toy, "--out", outDir.toString(), "--limit", "0"), err());
        assertTrue(out().contains("Tabelle: 6"));
        JsonNode json = Reports.JSON.readTree(outDir.resolve("dataset-stats.json").toFile());
        assertEquals(6, json.get("tables").asInt());
        assertTrue(json.has("distributions"));
    }

    @Test
    void indexAppendMergeAndIndexStats() throws IOException {
        Path outDir = tmp.resolve("out");
        buildIndex("--out", outDir.toString(), "--merge", "--min-distinct", "2", "--threads", "2");
        assertTrue(out().contains("Indicizzate"));
        JsonNode json = Reports.JSON.readTree(outDir.resolve("indexing.json").toFile());
        assertEquals(6, json.get("tables").asInt());
        assertEquals(2, json.get("minDistinct").asInt());
        assertEquals(2, json.get("threads").asInt());

        buildIndex("--append", "--no-tokens");
        assertFalse(out().contains("Report"));

        assertEquals(0, run("index-stats", "--index", index.toString(), "--out", outDir.toString(), "--top", "3"), err());
        JsonNode stats = Reports.JSON.readTree(outDir.resolve("index-stats.json").toFile());
        assertEquals(3, stats.get("mostFrequentTokens").size());
        assertTrue(stats.get("distinctTokens").asInt() > 10);
        assertTrue(Main.directorySize(index) > 0);
    }

    @Test
    void searchByValuesColumnAndCsv() throws IOException {
        buildIndex();
        assertEquals(0, run("search", "--index", index.toString(), "--values", "Roma|Milano|La Spezia", "--k", "3"));
        assertTrue(out().contains("italian_cities#0"), out());
        assertEquals(0, run("search", "--index", index.toString(), "--column", "weather#0", "--algo", "lucene"));
        assertTrue(out().contains("italian_cities#0"));
        assertEquals(0, run("search", "--index", index.toString(), "--column", "weather#0", "--algo", "opt"));
        assertTrue(out().contains("italian_cities#0"));
        assertFalse(out().contains("weather#0"));
        assertEquals(0, run("search", "--index", index.toString(), "--values", "Roma|Milano",
                "--tie-break", "size", "--same-type"));
        assertTrue(out().contains("italian_cities#0"));
        assertEquals(0, run("search", "--index", index.toString(), "--values", "Atlantide"));
        assertTrue(out().contains("Nessuna colonna"));

        Path csv = Files.writeString(tmp.resolve("q.csv"), "id,città\n1,Roma\n2,Pisa\n3,Genova\n");
        assertEquals(0, run("search", "--index", index.toString(), "--csv", csv.toString(), "--col", "1", "--algo", "ML"));
        assertTrue(out().contains("universities#1"), out());
        assertEquals(0, run("search", "--index", index.toString(), "--csv", csv.toString()));

        assertEquals(2, run("search", "--index", index.toString(), "--csv", csv.toString(), "--col", "5"));
        assertEquals(2, run("search", "--index", index.toString(), "--csv", csv.toString(), "--col", "-1"));
        assertEquals(2, run("search", "--index", index.toString(), "--column", "missing#0"));
        assertEquals(2, run("search", "--index", index.toString()));
        assertEquals(2, run("search", "--index", index.toString(), "--values", "a", "--algo", "x"));
    }

    @Test
    void evalWritesAllReports() throws IOException {
        buildIndex();
        Path outDir = tmp.resolve("eval");
        assertEquals(0, run("eval", "--index", index.toString(), "--out", outDir.toString(), "--queries", "10",
                "--min-size", "2", "--k", "3", "--warmup", "2", "--data", toy, "--subset", "6"), err());
        JsonNode json = Reports.JSON.readTree(outDir.resolve("evaluation.json").toFile());
        assertEquals(1.0, json.at("/correctnessFullIndex/searchers/MergeList/exactMatchRate").asDouble());
        assertEquals(1.0, json.at("/correctnessBruteForce/searchers/MergeList/exactMatchRate").asDouble());
        assertEquals(1.0, json.at("/correctnessBruteForce/searchers/LuceneBooleanQuery/exactMatchRate").asDouble());
        assertTrue(json.has("efficiency") && json.has("effectiveness") && json.has("latencyVsK")
                && json.has("effectivenessAblation"));
        for (String f : List.of("correctness-full.csv", "efficiency.csv", "effectiveness.csv",
                "ablation-effectiveness.csv", "correctness-bruteforce.csv")) {
            assertTrue(Files.size(outDir.resolve(f)) > 0, f);
        }

        Path outDir2 = tmp.resolve("eval2");
        assertEquals(0, run("eval", "--index", index.toString(), "--out", outDir2.toString(), "--queries", "3"), err());
        assertTrue(out().contains("saltata"));
    }

    @Test
    void interactiveDemo() {
        buildIndex();
        String script = String.join("\n",
                "", "values Roma | Milano", "use 1", "use 9", "use 0", "k 2", "algo lucene", "column weather#0", "column nope#0",
                "sample", "algo boh", "k x", "ciao", "quit", "values never-reached") + "\n";
        assertEquals(0, runWithInput(script, "demo", "--index", index.toString()));
        String o = out();
        assertTrue(o.contains("Indice aperto"));
        assertTrue(o.contains("italian_cities#0"));
        assertTrue(o.contains("Colonna non trovata: nope#0"));
        assertTrue(o.contains("Colonna query:"));
        assertTrue(o.contains("Errore: Algoritmo sconosciuto"));
        assertTrue(o.contains("Comando sconosciuto: ciao"));
        assertTrue(o.contains("Errore: Nessun risultato numero 9"));
        assertTrue(o.contains("Colonna query: italian_cities#0") || o.contains("Colonna query: airports#1"), o);
        assertEquals(0, runWithInput("x", "demo", "--index", index.toString()), "termina anche a fine input");
    }

    @Test
    void demoEndsAtEofAndHandlesEmptySample() throws IOException {
        // indice con colonne troppo piccole per essere campionate (|Q| < 5)
        Path small = Files.createDirectories(tmp.resolve("small"));
        Files.writeString(small.resolve("a.csv"), "h\nx\n");
        assertEquals(0, run("index", "--data", small.toString(), "--index", index.toString()));
        assertEquals(0, runWithInput("sample\nexit\n", "demo", "--index", index.toString()));
        assertTrue(out().contains("Nessuna colonna campionabile"));
    }

    @Test
    void serveCommandStartsAndStopsCleanly() throws IOException {
        buildIndex();
        Consumer<JtsHttpServer> previous = Main.awaitServer;
        Path staticDir = Files.createDirectories(tmp.resolve("dist"));
        try {
            Main.awaitServer = server -> assertTrue(server.port() > 0);
            assertEquals(0, run("serve", "--index", index.toString(), "--port", "0"), err());
            assertTrue(out().contains("Server HTTP avviato su http://127.0.0.1:"), out());
            assertFalse(out().contains("frontend:"), out());

            assertEquals(0, run("serve", "--index", index.toString(), "--port", "0",
                    "--host", "127.0.0.1", "--static", staticDir.toString()), err());
            assertTrue(out().contains("frontend: " + staticDir), out());
        } finally {
            Main.awaitServer = previous;
        }
    }

    @Test
    void helpers() {
        run("help");
        ResultPrinter printer = new ResultPrinter(new PrintStream(out, true, StandardCharsets.UTF_8));
        printer.progress(12345);
        assertTrue(out().contains("12,345") || out().contains("12.345"), out());
        assertEquals("abc", ResultPrinter.abbreviate("abc", 3));
        assertEquals("Page ref=1_2#0", ResultPrinter.displayId("http://dbpedia.org/resource/Page?dbpv=2016-10&nif=table&ref=1_2#0"));
        assertEquals("Page#3", ResultPrinter.displayId("https://example.org/x/Page#3"));
        assertEquals("plain#1", ResultPrinter.displayId("plain#1"));
        assertEquals("u#1", ResultPrinter.displayId("http://a/b/u#1"));
        assertEquals("ab…", ResultPrinter.abbreviate("abcd", 3));
        assertEquals(Algorithm.MERGE_LIST, Algorithm.parse("merge-list"));
        assertEquals(Algorithm.LUCENE, Algorithm.parse("LUCENE"));
        assertThrows(IllegalArgumentException.class, () -> Algorithm.parse("x"));
    }

    @Test
    void argsParsing() {
        Args a = new Args(new String[]{"cmd", "--k", "5", "--flag", "--n", "7"});
        assertEquals("cmd", a.command());
        assertEquals(5, a.intValue("k", 1));
        assertEquals(1, a.intValue("missing", 1));
        assertEquals(7L, a.longValue("n", 0));
        assertEquals(3L, a.longValue("missing", 3));
        assertTrue(a.flag("flag"));
        assertTrue(a.has("flag"));
        assertTrue(a.has("k"));
        assertFalse(a.has("zzz"));
        assertEquals("d", a.get("zzz", "d"));
        assertThrows(IllegalArgumentException.class, () -> a.require("zzz"));
        assertEquals(Path.of("5"), a.path("k"));
    }
}
