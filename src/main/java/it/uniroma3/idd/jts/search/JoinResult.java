package it.uniroma3.idd.jts.search;

/**
 * Una colonna candidata restituita dalla ricerca di tabelle joinabili.
 *
 * @param columnId    id della colonna ({@code tableId#indice})
 * @param tableId     id della tabella
 * @param columnIndex indice della colonna nella tabella
 * @param header      intestazione della colonna
 * @param context     contesto della tabella (pagina Wikipedia / nome file)
 * @param overlap     |Q ∩ X|: numero di valori distinti in comune con la query
 * @param columnSize  |X|: numero di valori distinti della colonna
 * @param querySize   |Q|: numero di valori distinti della query
 */
public record JoinResult(String columnId, String tableId, int columnIndex, String header, String context,
                         int overlap, int columnSize, int querySize) {

    /** @return containment |Q ∩ X| / |Q| (frazione della query coperta dalla colonna) */
    public double containment() {
        return querySize == 0 ? 0 : (double) overlap / querySize;
    }

    /** @return Jaccard |Q ∩ X| / |Q ∪ X| */
    public double jaccard() {
        int union = querySize + columnSize - overlap;
        return union == 0 ? 0 : (double) overlap / union;
    }
}
