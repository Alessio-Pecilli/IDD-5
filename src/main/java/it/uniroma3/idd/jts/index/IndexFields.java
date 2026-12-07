package it.uniroma3.idd.jts.index;

import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.normalize.ValueNormalizer;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/** Schema, limiti e codifica dei campi Lucene usati dall'indice delle colonne. */
public final class IndexFields {

    /** Id univoco della colonna ({@code tableId#indice}). */
    public static final String ID = "id";
    /** Id della tabella di appartenenza. */
    public static final String TABLE = "table";
    /** Indice della colonna nella tabella. */
    public static final String COLUMN = "column";
    /** Intestazione della colonna. */
    public static final String HEADER = "header";
    /** Contesto (pagina Wikipedia / nome file) della tabella. */
    public static final String CONTEXT = "context";
    /** Numero di valori distinti della colonna (|X|). */
    public static final String SIZE = "size";
    /** Tipo prevalente della colonna ({@code NUMERIC}, {@code DATE}, {@code TEXT}). */
    public static final String TYPE = "type";
    /** Token della colonna memorizzati (per usare la colonna come query). */
    public static final String TOKENS = "tokens";
    /** Campo indicizzato: un termine per ogni valore distinto normalizzato. */
    public static final String VALUES = "values";

    /** Separatore dei token nel campo memorizzato {@link #TOKENS}. */
    public static final String TOKEN_SEPARATOR = "\u001f";

    /**
     * Lunghezza massima (in caratteri) di un token indicizzabile: Lucene limita i termini a
     * 32766 byte; valori così lunghi sono testi descrittivi e non chiavi di join.
     */
    public static final int MAX_TOKEN_LENGTH = 1000;

    private IndexFields() {
    }

    /** Token distinti normalizzati della colonna entro {@link #MAX_TOKEN_LENGTH}. */
    public static Set<String> indexableTokens(Column column, ValueNormalizer normalizer) {
        Set<String> tokens = column.tokens(normalizer);
        tokens.removeIf(t -> t.length() > MAX_TOKEN_LENGTH);
        return tokens;
    }

    /** Codifica i token nel formato memorizzato nel campo {@link #TOKENS}. */
    public static String encodeTokens(Set<String> tokens) {
        return String.join(TOKEN_SEPARATOR, tokens);
    }

    /** Decodifica i token dal formato memorizzato nel campo {@link #TOKENS}. */
    public static Set<String> decodeTokens(String stored) {
        return new LinkedHashSet<>(Arrays.asList(stored.split(TOKEN_SEPARATOR)));
    }
}
