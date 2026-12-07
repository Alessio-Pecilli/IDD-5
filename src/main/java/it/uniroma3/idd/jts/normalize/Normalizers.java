package it.uniroma3.idd.jts.normalize;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Normalizzatori predefiniti, selezionabili anche per nome da riga di comando.
 */
public final class Normalizers {

    /** Valori che, dopo la normalizzazione standard, rappresentano un dato mancante. */
    public static final Set<String> NULL_MARKERS = Set.of(
            "", "-", "--", "---", "–", "—", "n/a", "na", "n.a.", "none", "null", "nil",
            "?", "tbd", "tba", "unknown", "×");

    private static final Pattern REFERENCES = Pattern.compile("\\[[^\\]]{0,10}]");
    private static final Pattern WIKI_IMG_PX = Pattern.compile("\\b\\d+x\\d+px\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u00a0]+");
    private static final Pattern EDGE_PUNCT = Pattern.compile("^[\\p{Punct}\\s]+|[\\p{Punct}\\s]+$");
    private static final Pattern THOUSAND_NUMBER = Pattern.compile("^[+-]?\\d{1,3}(,\\d{3})+(\\.\\d+)?$");

    private static final ValueNormalizer STANDARD = raw -> normalizeCore(raw, false);
    private static final ValueNormalizer ENHANCED = raw -> normalizeCore(raw, true);
    private static final ValueNormalizer LOWERCASE = raw -> nonBlank(raw)
            .map(s -> s.strip().toLowerCase(Locale.ROOT));
    private static final ValueNormalizer EXACT = Normalizers::nonBlank;

    private Normalizers() {
    }

    /**
     * Normalizzazione consigliata: Unicode NFKC, minuscolo, rimozione dei riferimenti
     * Wikipedia ({@code [1]}, {@code [note 2]}), spazi compattati, punteggiatura ai bordi
     * rimossa e valori segnaposto ({@code -}, {@code n/a}, ...) considerati nulli.
     */
    public static ValueNormalizer standard() {
        return STANDARD;
    }

    /**
     * Normalizzazione avanzata: estende {@link #standard()} rimuovendo artefatti immagine wiki
     * ({@code 23x15px}), segni diacritici Unicode (NFD) e separatori delle migliaia su numeri
     * ({@code 1,234,567} → {@code 1234567}).
     */
    public static ValueNormalizer enhanced() {
        return ENHANCED;
    }

    /** Solo trim e minuscolo; i valori vuoti sono nulli. */
    public static ValueNormalizer lowercase() {
        return LOWERCASE;
    }

    /** Nessuna trasformazione: solo i valori vuoti/blank sono nulli. */
    public static ValueNormalizer exact() {
        return EXACT;
    }

    /**
     * Restituisce un normalizzatore predefinito a partire dal nome.
     *
     * @param name {@code standard}, {@code enhanced}, {@code lowercase} oppure {@code exact}
     * @throws IllegalArgumentException se il nome non è riconosciuto
     */
    public static ValueNormalizer byName(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "standard" -> standard();
            case "enhanced" -> enhanced();
            case "lowercase" -> lowercase();
            case "exact" -> exact();
            default -> throw new IllegalArgumentException(
                    "Normalizzatore sconosciuto: " + name + " (validi: standard, enhanced, lowercase, exact)");
        };
    }

    private static Optional<String> nonBlank(String raw) {
        return raw == null || raw.isBlank() ? Optional.empty() : Optional.of(raw);
    }

    private static Optional<String> normalizeCore(String raw, boolean enhanced) {
        if (raw == null) {
            return Optional.empty();
        }
        String s = Normalizer.normalize(raw, Normalizer.Form.NFKC);
        s = REFERENCES.matcher(s).replaceAll(" ");
        if (enhanced) {
            s = WIKI_IMG_PX.matcher(s).replaceAll(" ");
            s = DIACRITICS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("");
        }
        s = WHITESPACE.matcher(s).replaceAll(" ").strip().toLowerCase(Locale.ROOT);
        if (NULL_MARKERS.contains(s)) {
            return Optional.empty();
        }
        String trimmed = EDGE_PUNCT.matcher(s).replaceAll("");
        // valori fatti di sola punteggiatura (es. "%", "+") vengono mantenuti così come sono
        String result = trimmed.isEmpty() ? s : trimmed;
        if (enhanced && THOUSAND_NUMBER.matcher(result).matches()) {
            result = result.replace(",", "");
        }
        return Optional.of(result);
    }
}
