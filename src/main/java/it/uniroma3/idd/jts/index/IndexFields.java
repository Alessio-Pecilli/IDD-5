package it.uniroma3.idd.jts.index;

/** Nomi dei campi Lucene usati dall'indice delle colonne. */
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
    /** Token della colonna memorizzati (per usare la colonna come query). */
    public static final String TOKENS = "tokens";
    /** Campo indicizzato: un termine per ogni valore distinto normalizzato. */
    public static final String VALUES = "values";

    /** Separatore dei token nel campo memorizzato {@link #TOKENS}. */
    public static final String TOKEN_SEPARATOR = "\u001f";

    private IndexFields() {
    }
}
