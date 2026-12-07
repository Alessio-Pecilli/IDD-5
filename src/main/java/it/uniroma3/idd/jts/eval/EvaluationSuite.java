package it.uniroma3.idd.jts.eval;

import it.uniroma3.idd.jts.eval.QuerySampler.QueryColumn;
import it.uniroma3.idd.jts.index.ColumnIndexWriter;
import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.ValueNormalizer;
import it.uniroma3.idd.jts.search.BruteForceSearcher;
import it.uniroma3.idd.jts.search.JoinSearcher;
import it.uniroma3.idd.jts.search.LuceneQuerySearcher;
import it.uniroma3.idd.jts.search.MergeListSearcher;
import it.uniroma3.idd.jts.search.MergeOptSearcher;
import it.uniroma3.idd.jts.search.TieBreaker;
import org.apache.lucene.index.DirectoryReader;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.stream.Stream;

/**
 * Pure Fabrication / Use Case Controller che orchestra l'intera suite di valutazione
 * (correttezza su indice completo, efficienza, efficacia e ground truth brute force),
 * disaccoppiandola dalla CLI e dalla serializzazione su disco.
 */
public final class EvaluationSuite {

    /** Parametri della suite di valutazione. */
    public record Config(Path indexDir, int k, int queries, int minSize, int maxSize,
                         long seed, int warmup, Path dataPath, int subset) {
    }

    /** Un file CSV prodotto da un esperimento. */
    public record CsvFile(String name, List<String> header, List<List<Object>> rows) {
    }

    /** Esito completo della suite: riepilogo JSON + file CSV per-query. */
    public record Result(Map<String, Object> summary, List<CsvFile> csvFiles) {
    }

    private EvaluationSuite() {
    }

    /** Esegue i 4 esperimenti (il quarto viene saltato se {@code config.dataPath() == null}). */
    public static Result run(Config config, ValueNormalizer normalizer,
                             Consumer<String> log, LongConsumer progress) throws IOException {
        Map<String, Object> all = new LinkedHashMap<>();
        List<CsvFile> csvFiles = new ArrayList<>();
        runFullIndex(config, all, csvFiles, log);
        runBruteForce(config, normalizer, all, csvFiles, log, progress);
        return new Result(all, csvFiles);
    }

    private static void runFullIndex(Config config, Map<String, Object> all, List<CsvFile> csvFiles,
                                     Consumer<String> log) throws IOException {
        try (Directory dir = FSDirectory.open(config.indexDir());
             DirectoryReader reader = DirectoryReader.open(dir)) {
            List<QueryColumn> queries = QuerySampler.sample(
                    reader, config.queries(), config.minSize(), config.maxSize(), config.seed());
            log.accept(String.format("Query campionate: %d (|Q| in [%d, %d])",
                    queries.size(), config.minSize(), config.maxSize()));

            JoinSearcher mergeList = new MergeListSearcher(reader);
            JoinSearcher mergeListHash = new MergeListSearcher(reader, MergeListSearcher.Counts.HASH_MAP);
            JoinSearcher mergeOpt = new MergeOptSearcher(reader);
            JoinSearcher lucene = new LuceneQuerySearcher(reader);
            List<JoinSearcher> allSearchers = List.of(mergeList, mergeListHash, mergeOpt, lucene);

            log.accept("[1/4] Correttezza: MergeList & MergeOpt vs Lucene BooleanQuery sull'indice completo");
            addReport(all, csvFiles, "correctnessFullIndex", "correctness-full.csv",
                    Experiments.correctness(lucene, List.of(mergeList, mergeListHash, mergeOpt), queries, config.k()));

            log.accept("[2/4] Efficienza");
            addReport(all, csvFiles, "efficiency", "efficiency.csv",
                    Experiments.efficiency(allSearchers, queries, config.k(), config.warmup()));
            all.put("latencyVsK", Experiments.latencyVsK(allSearchers,
                    queries.subList(0, Math.min(200, queries.size())), new int[]{1, 5, 10, 50, 100}));

            log.accept("[3/4] Efficacia + Ablation Study (TieBreaker, SameType)");
            addReport(all, csvFiles, "effectiveness", "effectiveness.csv",
                    Experiments.effectiveness(mergeList, queries, config.k()));
            JoinSearcher smallCol = new MergeListSearcher(reader, MergeListSearcher.Counts.ARRAY,
                    TieBreaker.SMALLEST_COLUMN, false);
            JoinSearcher sameType = new MergeListSearcher(reader, MergeListSearcher.Counts.ARRAY,
                    TieBreaker.SMALLEST_COLUMN, true);
            addReport(all, csvFiles, "effectivenessAblation", "ablation-effectiveness.csv",
                    Experiments.effectivenessAblation(List.of(mergeList, smallCol, sameType), queries, config.k()));
        }
    }

    private static void runBruteForce(Config config, ValueNormalizer normalizer, Map<String, Object> all,
                                      List<CsvFile> csvFiles, Consumer<String> log, LongConsumer progress)
            throws IOException {
        if (config.dataPath() == null) {
            log.accept("[4/4] Correttezza vs brute force saltata (specificare --data)");
            return;
        }
        log.accept(String.format("[4/4] Correttezza vs brute force su %,d tabelle", config.subset()));
        List<Table> tables;
        try (Stream<Table> s = TableSource.open(config.dataPath()).stream()) {
            tables = s.limit(config.subset()).toList();
        }
        BruteForceSearcher brute = new BruteForceSearcher(TableSource.of(tables), normalizer, 1);
        try (Directory mem = new ByteBuffersDirectory()) {
            try (ColumnIndexWriter w = new ColumnIndexWriter(mem, normalizer)) {
                w.addAll(TableSource.of(tables), 0, progress);
            }
            try (DirectoryReader reader = DirectoryReader.open(mem)) {
                List<QueryColumn> queries = QuerySampler.sample(
                        reader, Math.min(config.queries(), 500), config.minSize(), config.maxSize(), config.seed());
                Experiments.Report c = Experiments.correctness(brute,
                        List.of(new MergeListSearcher(reader),
                                new MergeListSearcher(reader, MergeListSearcher.Counts.HASH_MAP),
                                new MergeOptSearcher(reader),
                                new LuceneQuerySearcher(reader)),
                        queries, config.k());
                csvFiles.add(new CsvFile("correctness-bruteforce.csv", c.csvHeader(), c.rows()));
                Map<String, Object> s = new LinkedHashMap<>(c.summary());
                s.put("tables", tables.size());
                s.put("columns", brute.size());
                all.put("correctnessBruteForce", s);
            }
        }
    }

    private static void addReport(Map<String, Object> all, List<CsvFile> csvFiles,
                                  String key, String csvName, Experiments.Report report) {
        csvFiles.add(new CsvFile(csvName, report.csvHeader(), report.rows()));
        all.put(key, report.summary());
    }
}
