package it.uniroma3.idd.jts.normalize;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Trasforma il testo grezzo di una cella nel token usato per calcolare l'overlap.
 *
 * <p>È un'interfaccia funzionale: in altri progetti basta passare una lambda
 * (es. {@code raw -> Optional.ofNullable(raw).map(String::strip)}) per cambiare la
 * semantica di "valore uguale" senza toccare indice e algoritmo.</p>
 *
 * <p>Lo stesso normalizzatore DEVE essere usato in indicizzazione e in interrogazione.</p>
 */
@FunctionalInterface
public interface ValueNormalizer {

    /**
     * @param raw testo grezzo (può essere {@code null})
     * @return il token normalizzato, oppure vuoto se il valore va considerato nullo
     */
    Optional<String> normalize(String raw);

    /** @return {@code true} se il valore grezzo viene considerato nullo da questo normalizzatore */
    default boolean isNull(String raw) {
        return normalize(raw).isEmpty();
    }

    /** @return l'insieme (ordinato per prima occorrenza) dei token distinti non nulli */
    default Set<String> normalizeAll(Collection<String> rawValues) {
        Set<String> tokens = new LinkedHashSet<>();
        for (String raw : rawValues) {
            normalize(raw).ifPresent(tokens::add);
        }
        return tokens;
    }
}
