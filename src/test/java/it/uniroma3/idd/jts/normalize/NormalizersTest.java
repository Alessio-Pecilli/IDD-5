package it.uniroma3.idd.jts.normalize;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NormalizersTest {

    private final ValueNormalizer standard = Normalizers.standard();

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Roma|roma",
            "  ROMA  |roma",
            "Roma [1]|roma",
            "La   Spezia|la spezia",
            "La Spezia|la spezia",
            "\"Roma\"|roma",
            "(Milano).|milano",
            "Ｒｏｍａ|roma",
            "%|%",
            "+/-|+/-",
            "3.14|3.14",
            "Roma [note 2]|roma"
    })
    void standardNormalizesValues(String raw, String expected) {
        assertEquals(Optional.of(expected), standard.normalize(raw));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "-", "—", "–", "N/A", "n/a", "?", "TBD", "unknown", "null", "[1]", "×"})
    void standardTreatsPlaceholdersAsNull(String raw) {
        assertTrue(standard.isNull(raw));
    }

    @Test
    void nullInputIsNullForEveryNormalizer() {
        assertTrue(standard.isNull(null));
        assertTrue(Normalizers.lowercase().isNull(null));
        assertTrue(Normalizers.exact().isNull(null));
    }

    @Test
    void lowercaseOnlyTrimsAndLowercases() {
        assertEquals(Optional.of("roma [1]"), Normalizers.lowercase().normalize("  Roma [1] "));
        assertTrue(Normalizers.lowercase().isNull("  "));
        assertFalse(Normalizers.lowercase().isNull("-"));
    }

    @Test
    void exactKeepsValueAsIs() {
        assertEquals(Optional.of(" Roma "), Normalizers.exact().normalize(" Roma "));
        assertTrue(Normalizers.exact().isNull(""));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Café|cafe",
            "Città [1]|citta",
            "1,234,567|1234567",
            "1,234.56|1234.56",
            "HUN 23x15px|hun",
            "Roma, Milano|roma, milano",
            "%|%"
    })
    void enhancedNormalizesDiacriticsNumbersAndWikiArtifacts(String raw, String expected) {
        assertEquals(Optional.of(expected), Normalizers.enhanced().normalize(raw));
    }

    @Test
    void enhancedTreatsStandaloneWikiPixelArtifactAsNull() {
        assertTrue(Normalizers.enhanced().isNull("23x15px"));
        assertTrue(Normalizers.enhanced().isNull(null));
    }

    @Test
    void byNameResolvesKnownNormalizers() {
        assertSame(Normalizers.standard(), Normalizers.byName("STANDARD"));
        assertSame(Normalizers.enhanced(), Normalizers.byName("enhanced"));
        assertSame(Normalizers.lowercase(), Normalizers.byName("lowercase"));
        assertSame(Normalizers.exact(), Normalizers.byName("Exact"));
        assertThrows(IllegalArgumentException.class, () -> Normalizers.byName("foo"));
    }

    @Test
    void customNormalizerAsLambda() {
        ValueNormalizer upper = raw -> Optional.ofNullable(raw).map(String::toUpperCase);
        assertEquals(Optional.of("ROMA"), upper.normalize("roma"));
        assertFalse(upper.isNull("x"));
    }
}
