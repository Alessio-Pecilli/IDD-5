package it.uniroma3.idd.jts.model;

import java.util.Collection;
import java.util.Locale;
import java.util.regex.Pattern;

/** Tipo (euristico) di una colonna, deciso dal tipo prevalente dei suoi valori non nulli. */
public enum ColumnType {
    /** Numeri, anni, percentuali, valute semplici. */
    NUMERIC,
    /** Date in formati comuni (2016-10-01, 01/10/2016, 1 October 2016, October 2016). */
    DATE,
    /** Testo libero / entità. */
    TEXT,
    /** Nessun valore non nullo. */
    EMPTY;

    private static final Pattern NUMBER = Pattern.compile("^[-+−]?[$€£¥]?\\d[\\d.,\\s]*%?$");
    private static final String MONTHS = "(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\.?";
    private static final Pattern DATE_PATTERN = Pattern.compile(
            "^(\\d{4}-\\d{1,2}-\\d{1,2}|\\d{1,2}[/.-]\\d{1,2}[/.-]\\d{2,4}"
                    + "|\\d{1,2} " + MONTHS + ",? \\d{4}|" + MONTHS + " \\d{1,2},? \\d{4}|" + MONTHS + " \\d{4})$");

    /** Classifica un singolo valore già normalizzato. */
    public static ColumnType ofValue(String value) {
        String v = value.strip().toLowerCase(Locale.ROOT);
        if (DATE_PATTERN.matcher(v).matches()) {
            return DATE;
        }
        return NUMBER.matcher(v).matches() ? NUMERIC : TEXT;
    }

    /** Classifica una colonna dal tipo di maggioranza (a parità: TEXT &gt; NUMERIC &gt; DATE). */
    public static ColumnType ofValues(Collection<String> nonNullValues) {
        int numeric = 0;
        int date = 0;
        int text = 0;
        for (String v : nonNullValues) {
            switch (ofValue(v)) {
                case NUMERIC -> numeric++;
                case DATE -> date++;
                default -> text++;
            }
        }
        if (nonNullValues.isEmpty()) {
            return EMPTY;
        }
        if (text >= numeric && text >= date) {
            return TEXT;
        }
        return numeric >= date ? NUMERIC : DATE;
    }
}
