package it.uniroma3.idd.jts.io;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.model.Table;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Lettore del dataset "tables" del progetto Mentor (una tabella JSON per riga, esportata
 * da MongoDB). Ricostruisce la griglia della tabella dalle coordinate delle celle.
 *
 * <p>Regole di ricostruzione:</p>
 * <ul>
 *   <li>una riga è di <b>intestazione</b> se tutte le sue celle hanno {@code isHeader=true};</li>
 *   <li>l'intestazione di una colonna è l'unione (senza duplicati, separata da {@code " / "})
 *       dei testi delle righe di intestazione;</li>
 *   <li>tutte le altre righe sono righe <b>dati</b>; una cella mancante vale {@code null}.</li>
 * </ul>
 */
public final class WikiTablesJsonSource implements TableSource {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Path path;

    public WikiTablesJsonSource(Path path) {
        this.path = Objects.requireNonNull(path);
    }

    @Override
    public Stream<Table> stream() throws IOException {
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(InputStreams.open(path), StandardCharsets.UTF_8), InputStreams.BUFFER);
        return reader.lines()
                .filter(line -> !line.isBlank())
                .map(WikiTablesJsonSource::parseLine)
                .onClose(() -> {
                    try {
                        reader.close();
                    } catch (IOException e) {
                        throw TableSource.unchecked(e);
                    }
                });
    }

    /** Effettua il parsing di una singola riga JSON. */
    public static Table parseLine(String json) {
        try {
            return parse(MAPPER.readTree(json));
        } catch (IOException e) {
            throw TableSource.unchecked(e);
        }
    }

    /** Converte un nodo JSON del dataset in una {@link Table}. */
    public static Table parse(JsonNode node) {
        String id = node.path("id").asText("");
        if (id.isEmpty()) {
            id = node.path("_id").path("$oid").asText("");
        }
        String context = node.path("referenceContext").asText("");

        JsonNode cells = node.path("cells");
        int rows = node.path("maxDimensions").path("row").asInt(-1) + 1;
        int cols = node.path("maxDimensions").path("column").asInt(-1) + 1;
        for (JsonNode cell : cells) {
            rows = Math.max(rows, cell.path("Coordinates").path("row").asInt(0) + 1);
            cols = Math.max(cols, cell.path("Coordinates").path("column").asInt(0) + 1);
        }

        String[][] text = new String[rows][cols];
        boolean[] present = new boolean[rows];
        boolean[] allHeader = new boolean[rows];
        Arrays.fill(allHeader, true);
        for (JsonNode cell : cells) {
            int r = cell.path("Coordinates").path("row").asInt(0);
            int c = cell.path("Coordinates").path("column").asInt(0);
            if (r < 0 || c < 0) {
                continue;
            }
            text[r][c] = cell.path("cleanedText").asText("");
            present[r] = true;
            allHeader[r] &= cell.path("isHeader").asBoolean(false);
        }

        List<Set<String>> headers = new ArrayList<>();
        List<List<String>> values = new ArrayList<>();
        for (int c = 0; c < cols; c++) {
            headers.add(new LinkedHashSet<>());
            values.add(new ArrayList<>());
        }
        int dataRows = 0;
        for (int r = 0; r < rows; r++) {
            if (!present[r]) {
                continue;
            }
            for (int c = 0; c < cols; c++) {
                if (allHeader[r]) {
                    if (text[r][c] != null && !text[r][c].isBlank()) {
                        headers.get(c).add(text[r][c].strip());
                    }
                } else {
                    values.get(c).add(text[r][c]);
                }
            }
            if (!allHeader[r]) {
                dataRows++;
            }
        }

        List<Column> columns = new ArrayList<>(cols);
        for (int c = 0; c < cols; c++) {
            columns.add(new Column(id, c, String.join(" / ", headers.get(c)), values.get(c)));
        }
        return new Table(id, context, dataRows, columns);
    }
}
