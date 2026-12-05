package it.uniroma3.idd.jts;

import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.model.Table;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/** Dati di test condivisi. */
public final class TestData {

    private TestData() {
    }

    /** Percorso di una risorsa di test. */
    public static Path resource(String name) {
        try {
            return Path.of(Objects.requireNonNull(TestData.class.getResource("/" + name)).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Tabella con una sola colonna. */
    public static Table singleColumn(String id, String... values) {
        return new Table(id, "ctx-" + id, values.length, List.of(new Column(id, 0, "h-" + id, Arrays.asList(values))));
    }

    /**
     * L'esempio delle slide del corso: posting list di Roma, La Spezia e Milano.
     * Ogni insieme Xi è una tabella "Xi" con una colonna.
     */
    public static List<Table> slideExample() {
        Map<String, List<String>> postings = new LinkedHashMap<>();
        postings.put("Roma", List.of("X4", "X45", "X1", "X2", "X11", "X31", "X73", "X74"));
        postings.put("La Spezia", List.of("X34", "X73", "X1", "X22", "X35", "X36", "X83", "X92"));
        postings.put("Milano", List.of("X6", "X40", "X1", "X5", "X9", "X11", "X45", "X73"));
        Map<String, List<String>> sets = new java.util.TreeMap<>(
                (a, b) -> Integer.compare(Integer.parseInt(a.substring(1)), Integer.parseInt(b.substring(1))));
        postings.forEach((value, xs) -> xs.forEach(x -> sets.computeIfAbsent(x, k -> new ArrayList<>()).add(value)));
        List<Table> tables = new ArrayList<>();
        sets.forEach((x, values) -> {
            List<String> v = new ArrayList<>(values);
            v.add("other-" + x); // un valore privato per ogni insieme
            tables.add(singleColumn(x, v.toArray(String[]::new)));
        });
        return tables;
    }

    /** Collezione casuale (riproducibile) di tabelle con valori da un vocabolario piccolo. */
    public static List<Table> random(long seed, int numTables, int vocabulary) {
        Random rnd = new Random(seed);
        List<Table> tables = new ArrayList<>();
        for (int t = 0; t < numTables; t++) {
            int cols = 1 + rnd.nextInt(4);
            int rows = 1 + rnd.nextInt(15);
            List<Column> columns = new ArrayList<>();
            for (int c = 0; c < cols; c++) {
                List<String> values = new ArrayList<>();
                for (int r = 0; r < rows; r++) {
                    values.add(rnd.nextInt(10) == 0 ? null : "v" + rnd.nextInt(vocabulary));
                }
                columns.add(new Column("T" + t, c, "col" + c, values));
            }
            tables.add(new Table("T" + t, "random", rows, columns));
        }
        return tables;
    }
}
