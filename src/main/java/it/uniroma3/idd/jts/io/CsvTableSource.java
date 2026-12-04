package it.uniroma3.idd.jts.io;

import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.model.Table;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Legge tabelle da file CSV/TSV: un singolo file oppure una directory (visitata
 * ricorsivamente). Ogni file è una tabella; l'id è il percorso relativo senza estensione.
 *
 * <p>È il formato più semplice per riusare il sistema in altri progetti o per costruire
 * piccoli dataset di test a mano.</p>
 */
public final class CsvTableSource implements TableSource {

    private final Path root;
    private final boolean hasHeader;

    /** Sorgente CSV con la prima riga di ogni file usata come intestazione. */
    public CsvTableSource(Path root) {
        this(root, true);
    }

    /**
     * @param root      file o directory
     * @param hasHeader se {@code true} la prima riga di ogni file è l'intestazione
     */
    public CsvTableSource(Path root, boolean hasHeader) {
        this.root = Objects.requireNonNull(root);
        this.hasHeader = hasHeader;
    }

    @Override
    public Stream<Table> stream() throws IOException {
        List<Path> files;
        if (Files.isDirectory(root)) {
            try (Stream<Path> walk = Files.walk(root)) {
                files = walk.filter(Files::isRegularFile).filter(CsvTableSource::isDelimited).sorted().toList();
            }
        } else {
            files = List.of(root);
        }
        Path abs = root.toAbsolutePath().normalize();
        Path base = Files.isDirectory(abs) ? abs : abs.getParent();
        return files.stream().map(f -> {
            try {
                return read(f, tableId(base, f));
            } catch (IOException e) {
                throw TableSource.unchecked(e);
            }
        });
    }

    static boolean isDelimited(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        return n.endsWith(".csv") || n.endsWith(".tsv");
    }

    private static String tableId(Path base, Path file) {
        String rel = base.relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
        int dot = rel.lastIndexOf('.');
        return dot > 0 ? rel.substring(0, dot) : rel;
    }

    private Table read(Path file, String id) throws IOException {
        boolean tsv = file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".tsv");
        CSVFormat format = (tsv ? CSVFormat.TDF : CSVFormat.DEFAULT).builder()
                .setIgnoreEmptyLines(true).setTrim(true).build();
        List<List<String>> rows = new ArrayList<>();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8);
             CSVParser parser = CSVParser.parse(reader, format)) {
            for (CSVRecord rec : parser) {
                rows.add(rec.toList());
            }
        }
        int width = rows.stream().mapToInt(List::size).max().orElse(0);
        List<String> header = hasHeader && !rows.isEmpty() ? rows.removeFirst() : List.of();
        List<Column> columns = new ArrayList<>(width);
        for (int c = 0; c < width; c++) {
            List<String> values = new ArrayList<>(rows.size());
            for (List<String> row : rows) {
                values.add(c < row.size() ? row.get(c) : null);
            }
            columns.add(new Column(id, c, c < header.size() ? header.get(c) : "", values));
        }
        return new Table(id, file.getFileName().toString(), rows.size(), columns);
    }
}
