package it.uniroma3.idd.jts.io;

import it.uniroma3.idd.jts.model.Table;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.function.LongConsumer;
import java.util.stream.Stream;

/**
 * Sorgente di tabelle: astrae il formato del dataset in modo che indicizzazione,
 * statistiche e valutazione funzionino su qualunque collezione di tabelle.
 *
 * <p>Per supportare un nuovo formato in un altro progetto basta implementare
 * {@link #stream()}.</p>
 */
@FunctionalInterface
public interface TableSource {

    /** Consumatore di tabelle che può lanciare {@link IOException}. */
    @FunctionalInterface
    interface TableConsumer {
        void accept(Table table) throws IOException;
    }

    /**
     * Apre uno stream (lazy) delle tabelle. Lo stream va chiuso dal chiamante
     * (try-with-resources) per rilasciare i file sottostanti.
     */
    Stream<Table> stream() throws IOException;

    /**
     * Elabora le tabelle in streaming con limite opzionale e callback di avanzamento.
     *
     * @param limit        numero massimo di tabelle ({@code <= 0} = tutte)
     * @param progressStep ogni quante tabelle invocare {@code progress}
     * @param progress     callback di avanzamento
     * @param action       operazione su ogni tabella
     * @return numero di tabelle elaborate
     */
    default long forEach(long limit, long progressStep, LongConsumer progress, TableConsumer action)
            throws IOException {
        long count = 0;
        try (Stream<Table> s = stream()) {
            Iterator<Table> it = (limit > 0 ? s.limit(limit) : s).iterator();
            while (it.hasNext()) {
                action.accept(it.next());
                count++;
                if (count % progressStep == 0) {
                    progress.accept(count);
                }
            }
        }
        return count;
    }

    /** @return una sorgente in memoria sulle tabelle date */
    static TableSource of(List<Table> tables) {
        List<Table> copy = List.copyOf(tables);
        return copy::stream;
    }

    /**
     * Sceglie automaticamente il lettore in base al percorso:
     * <ul>
     *   <li>directory, {@code .csv}, {@code .tsv} → {@link CsvTableSource}</li>
     *   <li>{@code .json}, {@code .jsonl}, {@code .json.gz}, {@code .tar.gz}, {@code .tgz}
     *       → {@link WikiTablesJsonSource} (formato "tables" del progetto Mentor)</li>
     * </ul>
     *
     * @throws IllegalArgumentException se il formato non è riconosciuto
     */
    static TableSource open(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (Files.isDirectory(path) || name.endsWith(".csv") || name.endsWith(".tsv")) {
            return new CsvTableSource(path);
        }
        if (name.endsWith(".json") || name.endsWith(".jsonl") || name.endsWith(".gz")
                || name.endsWith(".tgz")) {
            return new WikiTablesJsonSource(path);
        }
        throw new IllegalArgumentException("Formato non riconosciuto: " + path);
    }

    /** Converte un'{@link IOException} in eccezione unchecked (uso interno negli stream). */
    static UncheckedIOException unchecked(IOException e) {
        return new UncheckedIOException(e);
    }
}
