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
 */
public final class WikiTablesJsonSource implements TableSource {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private record Grid(String[][] text, boolean[] present, boolean[] allHeader, int cols) {
    }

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
                .onClose(InputStreams.closer(reader));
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
        String id = extractId(node);
        Grid grid = buildGrid(node);
        List<Set<String>> headers = new ArrayList<>(grid.cols());
        List<List<String>> values = new ArrayList<>(grid.cols());
        for (int c = 0; c < grid.cols(); c++) {
            headers.add(new LinkedHashSet<>());
            values.add(new ArrayList<>());
        }
        int dataRows = collectRows(grid, headers, values);
        return new Table(id, node.path("referenceContext").asText(""), dataRows, buildColumns(id, headers, values));
    }

    private static String extractId(JsonNode node) {
        String id = node.path("id").asText("");
        return id.isEmpty() ? node.path("_id").path("$oid").asText("") : id;
    }

    private static Grid buildGrid(JsonNode node) {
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
            if (r >= 0 && c >= 0) {
                text[r][c] = cell.path("cleanedText").asText("");
                present[r] = true;
                allHeader[r] &= cell.path("isHeader").asBoolean(false);
            }
        }
        return new Grid(text, present, allHeader, cols);
    }

    private static int collectRows(Grid grid, List<Set<String>> headers, List<List<String>> values) {
        int dataRows = 0;
        for (int r = 0; r < grid.text().length; r++) {
            if (!grid.present()[r]) {
                continue;
            }
            for (int c = 0; c < grid.cols(); c++) {
                String cellText = grid.text()[r][c];
                if (grid.allHeader()[r]) {
                    if (cellText != null && !cellText.isBlank()) {
                        headers.get(c).add(cellText.strip());
                    }
                } else {
                    values.get(c).add(cellText);
                }
            }
            if (!grid.allHeader()[r]) {
                dataRows++;
            }
        }
        return dataRows;
    }

    private static List<Column> buildColumns(String id, List<Set<String>> headers, List<List<String>> values) {
        List<Column> columns = new ArrayList<>(headers.size());
        for (int c = 0; c < headers.size(); c++) {
            columns.add(new Column(id, c, String.join(" / ", headers.get(c)), values.get(c)));
        }
        return columns;
    }
}
