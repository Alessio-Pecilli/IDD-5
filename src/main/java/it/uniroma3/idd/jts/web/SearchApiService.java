package it.uniroma3.idd.jts.web;

import it.uniroma3.idd.jts.JoinableTableSearch;
import it.uniroma3.idd.jts.JoinableTableSearch.Algorithm;
import it.uniroma3.idd.jts.eval.QuerySampler;
import it.uniroma3.idd.jts.eval.QuerySampler.QueryColumn;
import it.uniroma3.idd.jts.index.IndexFields;
import it.uniroma3.idd.jts.model.ColumnType;
import it.uniroma3.idd.jts.normalize.Normalizers;
import it.uniroma3.idd.jts.search.JoinResult;
import it.uniroma3.idd.jts.search.JoinSearcher;
import it.uniroma3.idd.jts.search.SearchResult;
import it.uniroma3.idd.jts.search.TieBreaker;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.IndexReader;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.index.MultiBits;
import org.apache.lucene.index.Term;
import org.apache.lucene.index.Terms;
import org.apache.lucene.index.TermsEnum;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TermQuery;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.util.Bits;
import org.apache.lucene.util.BytesRef;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Servizio applicativo per le API REST della demo interattiva.
 * Mantiene una cache thread-safe dei {@link JoinSearcher} configurati per garantire latenze
 * nell'ordine del millisecondo su indici di milioni di colonne.
 */
public final class SearchApiService {

    private static final Pattern URL_QUERY_REF = Pattern.compile("\\?[^#]*?ref=");
    private static final int MAX_PREVIEW_TOKENS = 200;
    private static final int MAX_MATCHED_TOKENS = 80;
    private static final int MAX_EXTRA_TOKENS = 16;
    private static final int MAX_SIBLING_COLUMNS = 24;
    private static final int BROWSE_SCAN_LIMIT = 5_000;
    private static final Set<String> META_FIELDS = Set.of(
            IndexFields.ID, IndexFields.TABLE, IndexFields.COLUMN,
            IndexFields.HEADER, IndexFields.CONTEXT, IndexFields.SIZE, IndexFields.TYPE);

    /** Parametri di una richiesta di ricerca o confronto algoritmi. */
    public record SearchRequest(
            List<String> values,
            String columnId,
            String excludeTableId,
            Integer k,
            String algorithm,
            String tieBreaker,
            Boolean sameType,
            String normalizer) {
    }

    private record SearcherKey(Algorithm algorithm, TieBreaker tieBreaker, boolean sameType) {
    }

    private record ResolvedQuery(
            String columnId,
            String tableId,
            String header,
            String context,
            int rawCount,
            Set<String> tokens,
            String excludeTableId) {
    }

    private final JoinableTableSearch jts;
    private final String indexName;
    private final String defaultNormalizer;
    private final int browseScanLimit;
    private final Map<SearcherKey, JoinSearcher> searchers = new ConcurrentHashMap<>();

    public SearchApiService(JoinableTableSearch jts, String indexName, String defaultNormalizer) {
        this(jts, indexName, defaultNormalizer, BROWSE_SCAN_LIMIT);
    }

    SearchApiService(JoinableTableSearch jts, String indexName, String defaultNormalizer, int browseScanLimit) {
        this.jts = Objects.requireNonNull(jts);
        this.indexName = Objects.requireNonNull(indexName);
        this.defaultNormalizer = Objects.requireNonNull(defaultNormalizer);
        this.browseScanLimit = browseScanLimit;
    }

    /** Metadati sull'indice aperto e sulle opzioni disponibili. */
    public Map<String, Object> info() throws IOException {
        IndexReader reader = jts.reader();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("indexName", indexName);
        out.put("numColumns", jts.numColumns());
        out.put("segments", reader.leaves().size());
        out.put("defaultNormalizer", defaultNormalizer);
        out.put("hasStoredTokens", hasStoredTokens(reader));
        out.put("algorithms", List.of("mergeopt", "mergelist", "lucene"));
        out.put("tieBreakers", List.of("docid", "size"));
        out.put("normalizers", List.of("standard", "enhanced", "lowercase", "exact"));
        return out;
    }

    /** Esegue una singola ricerca top-k con statistiche, docFreq dei token e preview dei match. */
    public Map<String, Object> search(SearchRequest req) throws IOException {
        int k = positiveOrDefault(req.k(), 10);
        Algorithm algo = Algorithm.parse(textOrDefault(req.algorithm(), "mergeopt"));
        TieBreaker tieBreaker = TieBreaker.parse(textOrDefault(req.tieBreaker(), "docid"));
        boolean sameType = Boolean.TRUE.equals(req.sameType());
        ResolvedQuery query = resolveQuery(req);
        JoinSearcher searcher = getSearcher(algo, tieBreaker, sameType);
        SearchResult result = searcher.search(query.tokens(), k, query.excludeTableId());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("algorithm", searcher.name());
        out.put("algorithmKey", algo.name());
        out.put("tieBreaker", tieBreaker.name());
        out.put("sameType", sameType);
        out.put("k", k);
        out.put("query", queryPayload(query));
        out.put("stats", statsPayload(result));
        out.put("hits", enrichHits(result.hits(), query.tokens()));
        return out;
    }

    /** Confronta MergeOpt, MergeList e Lucene BooleanQuery sulla stessa query. */
    public Map<String, Object> compare(SearchRequest req) throws IOException {
        int k = positiveOrDefault(req.k(), 10);
        TieBreaker tieBreaker = TieBreaker.parse(textOrDefault(req.tieBreaker(), "docid"));
        boolean sameType = Boolean.TRUE.equals(req.sameType());
        ResolvedQuery query = resolveQuery(req);

        JoinSearcher mergeOpt = getSearcher(Algorithm.MERGE_OPT, tieBreaker, sameType);
        JoinSearcher mergeList = getSearcher(Algorithm.MERGE_LIST, tieBreaker, sameType);
        JoinSearcher lucene = getSearcher(Algorithm.LUCENE, TieBreaker.DOC_ID, false);

        SearchResult optRes = mergeOpt.search(query.tokens(), k, query.excludeTableId());
        SearchResult mlRes = mergeList.search(query.tokens(), k, query.excludeTableId());
        SearchResult lucRes = lucene.search(query.tokens(), k, query.excludeTableId());

        boolean luceneBaselineOnly = tieBreaker != TieBreaker.DOC_ID || sameType;
        long saved = mlRes.postingsRead() - optRes.postingsRead();
        double savedRatio = mlRes.postingsRead() == 0 ? 0.0 : (double) saved / mlRes.postingsRead();

        List<Map<String, Object>> runs = List.of(
                runPayload("mergeopt", mergeOpt.name(), optRes, false),
                runPayload("mergelist", mergeList.name(), mlRes, false),
                runPayload("lucene", lucene.name(), lucRes, luceneBaselineOnly)
        );

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("exactMatchOptVsList", sameRanking(optRes, mlRes));
        summary.put("exactMatchOptVsLucene", sameRanking(optRes, lucRes));
        summary.put("luceneBaselineOnly", luceneBaselineOnly);
        summary.put("postingsSaved", saved);
        summary.put("postingsSavedRatio", savedRatio);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("k", k);
        out.put("tieBreaker", tieBreaker.name());
        out.put("sameType", sameType);
        out.put("query", queryPayload(query));
        out.put("summary", summary);
        out.put("runs", runs);
        out.put("hits", enrichHits(optRes.hits(), query.tokens()));
        return out;
    }

    /** Campiona casualmente colonne dell'indice (riproducibile tramite seed). */
    public List<Map<String, Object>> sample(int minSize, int maxSize, long seed, int count) throws IOException {
        int clampedCount = Math.max(1, Math.min(count, 20));
        List<QueryColumn> sampled = QuerySampler.sample(jts.reader(), clampedCount, minSize, maxSize, seed);
        List<Map<String, Object>> out = new ArrayList<>(sampled.size());
        for (QueryColumn qc : sampled) {
            Document doc = findColumnDoc(qc.columnId()).orElseThrow();
            Map<String, Object> item = columnMetaPayload(doc);
            item.put("tokens", limitList(qc.tokens(), MAX_PREVIEW_TOKENS));
            out.add(item);
        }
        return out;
    }

    /** Cerca/sfoglia colonne indicizzate per id esatto o sottostringa su id, header o contesto. */
    public List<Map<String, Object>> browseColumns(String query, int limit) throws IOException {
        int clamped = Math.max(1, Math.min(limit, 50));
        String needle = hasText(query) ? query.strip().toLowerCase(Locale.ROOT) : "";
        List<Map<String, Object>> out = new ArrayList<>();
        String exactId = null;

        if (!needle.isEmpty()) {
            Optional<Document> exact = findColumnDoc(query.strip());
            if (exact.isPresent()) {
                exactId = exact.get().get(IndexFields.ID);
                out.add(columnMetaPayload(exact.get()));
            }
        }

        IndexReader reader = jts.reader();
        Bits live = MultiBits.getLiveDocs(reader);
        int scanned = 0;
        for (int docId = 0; docId < reader.maxDoc() && out.size() < clamped && scanned < browseScanLimit; docId++) {
            if (live != null && !live.get(docId)) {
                continue;
            }
            scanned++;
            Document d = reader.storedFields().document(docId, META_FIELDS);
            String id = d.get(IndexFields.ID);
            if (id.equals(exactId)) {
                continue;
            }
            if (needle.isEmpty() || matchesColumn(d, needle)) {
                out.add(columnMetaPayload(d));
            }
        }
        return out;
    }

    /** Ispeziona una colonna indicizzata, i suoi token e le colonne sorelle nella stessa tabella. */
    public Optional<Map<String, Object>> inspectColumn(String columnId) throws IOException {
        Optional<Document> found = findColumnDoc(columnId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Document doc = found.get();
        Map<String, Object> out = columnMetaPayload(doc);
        String encoded = doc.get(IndexFields.TOKENS);
        Set<String> tokens = encoded == null ? Set.of() : IndexFields.decodeTokens(encoded);
        out.put("hasStoredTokens", encoded != null);
        out.put("tokens", limitList(tokens, MAX_PREVIEW_TOKENS));
        out.put("siblingColumns", siblingColumns(doc.get(IndexFields.TABLE)));
        return Optional.of(out);
    }

    private JoinSearcher getSearcher(Algorithm algo, TieBreaker tieBreaker, boolean sameType) throws IOException {
        SearcherKey key = new SearcherKey(algo, tieBreaker, sameType);
        JoinSearcher cached = searchers.get(key);
        if (cached != null) {
            return cached;
        }
        JoinSearcher created = jts.searcher(algo, tieBreaker, sameType);
        searchers.put(key, created);
        return created;
    }

    private ResolvedQuery resolveQuery(SearchRequest req) throws IOException {
        if (hasText(req.columnId())) {
            String cid = req.columnId().strip();
            Document doc = findColumnDoc(cid)
                    .orElseThrow(() -> new IllegalArgumentException("Colonna non trovata: " + cid));
            String encoded = doc.get(IndexFields.TOKENS);
            if (encoded == null) {
                throw new IllegalArgumentException("Token non memorizzati per la colonna: " + cid);
            }
            Set<String> tokens = IndexFields.decodeTokens(encoded);
            return new ResolvedQuery(
                    cid, doc.get(IndexFields.TABLE), doc.get(IndexFields.HEADER),
                    doc.get(IndexFields.CONTEXT), tokens.size(), tokens, doc.get(IndexFields.TABLE));
        }
        List<String> raw = req.values() == null ? List.of() : req.values();
        String normName = textOrDefault(req.normalizer(), defaultNormalizer);
        Set<String> tokens = Normalizers.byName(normName).normalizeAll(raw);
        String exclude = hasText(req.excludeTableId()) ? req.excludeTableId().strip() : null;
        return new ResolvedQuery(null, null, null, null, raw.size(), tokens, exclude);
    }

    private Map<String, Object> queryPayload(ResolvedQuery q) throws IOException {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("columnId", q.columnId());
        map.put("displayId", q.columnId() == null ? null : displayId(q.columnId()));
        map.put("tableId", q.tableId());
        map.put("header", q.header());
        map.put("context", q.context());
        map.put("rawCount", q.rawCount());
        map.put("tokenCount", q.tokens().size());
        map.put("columnType", ColumnType.ofValues(q.tokens()).name());
        map.put("tokens", limitList(q.tokens(), MAX_PREVIEW_TOKENS));
        map.put("tokenStats", tokenDocFreqs(q.tokens()));
        return map;
    }

    private List<Map<String, Object>> tokenDocFreqs(Set<String> tokens) throws IOException {
        List<TermsEnum> dicts = new ArrayList<>();
        for (LeafReaderContext leaf : jts.reader().leaves()) {
            Terms terms = Terms.getTerms(leaf.reader(), IndexFields.VALUES);
            dicts.add(terms.iterator());
        }
        List<Map<String, Object>> stats = new ArrayList<>(Math.min(tokens.size(), MAX_PREVIEW_TOKENS));
        int count = 0;
        for (String token : tokens) {
            if (count++ >= MAX_PREVIEW_TOKENS) {
                break;
            }
            BytesRef ref = new BytesRef(token);
            int df = 0;
            for (TermsEnum dict : dicts) {
                if (dict.seekExact(ref)) {
                    df += dict.docFreq();
                }
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("token", token);
            entry.put("docFreq", df);
            stats.add(entry);
        }
        return stats;
    }

    private List<Map<String, Object>> enrichHits(List<JoinResult> hits, Set<String> queryTokens) throws IOException {
        List<Map<String, Object>> out = new ArrayList<>(hits.size());
        int rank = 1;
        for (JoinResult hit : hits) {
            Map<String, Object> item = hitPayload(rank++, hit);
            Document doc = findColumnDoc(hit.columnId()).orElseThrow();
            item.put("columnType", doc.get(IndexFields.TYPE));
            String encoded = doc.get(IndexFields.TOKENS);
            List<String> matched = new ArrayList<>();
            List<String> extra = new ArrayList<>();
            if (encoded != null) {
                for (String token : IndexFields.decodeTokens(encoded)) {
                    if (queryTokens.contains(token)) {
                        if (matched.size() < MAX_MATCHED_TOKENS) {
                            matched.add(token);
                        }
                    } else if (extra.size() < MAX_EXTRA_TOKENS) {
                        extra.add(token);
                    }
                }
            }
            item.put("matchedTokens", matched);
            item.put("extraTokens", extra);
            item.put("siblingHeaders", siblingHeaders(hit.tableId(), hit.columnIndex()));
            out.add(item);
        }
        return out;
    }

    private List<String> siblingHeaders(String tableId, int excludeColumnIndex) throws IOException {
        List<Map<String, Object>> siblings = siblingColumns(tableId);
        List<String> headers = new ArrayList<>();
        for (Map<String, Object> col : siblings) {
            if (((Integer) col.get("columnIndex")) == excludeColumnIndex) {
                continue;
            }
            String header = (String) col.get("header");
            headers.add(header.isEmpty() ? "col#" + col.get("columnIndex") : header);
        }
        return headers;
    }

    private List<Map<String, Object>> siblingColumns(String tableId) throws IOException {
        IndexReader reader = jts.reader();
        TopDocs top = new IndexSearcher(reader).search(
                new TermQuery(new Term(IndexFields.TABLE, tableId)), MAX_SIBLING_COLUMNS);
        List<Map<String, Object>> cols = new ArrayList<>(top.scoreDocs.length);
        for (ScoreDoc sd : top.scoreDocs) {
            Document d = reader.storedFields().document(sd.doc, META_FIELDS);
            cols.add(columnMetaPayload(d));
        }
        cols.sort(Comparator.comparingInt(m -> (Integer) m.get("columnIndex")));
        return cols;
    }

    private Optional<Document> findColumnDoc(String columnId) throws IOException {
        IndexReader reader = jts.reader();
        TopDocs top = new IndexSearcher(reader).search(new TermQuery(new Term(IndexFields.ID, columnId)), 1);
        if (top.scoreDocs.length == 0) {
            return Optional.empty();
        }
        return Optional.of(reader.storedFields().document(top.scoreDocs[0].doc));
    }

    private static boolean hasStoredTokens(IndexReader reader) throws IOException {
        Bits live = MultiBits.getLiveDocs(reader);
        for (int docId = 0; docId < reader.maxDoc(); docId++) {
            if (live == null || live.get(docId)) {
                return reader.storedFields().document(docId).get(IndexFields.TOKENS) != null;
            }
        }
        return false;
    }

    private static boolean matchesColumn(Document d, String needle) {
        return d.get(IndexFields.ID).toLowerCase(Locale.ROOT).contains(needle)
                || d.get(IndexFields.HEADER).toLowerCase(Locale.ROOT).contains(needle)
                || d.get(IndexFields.CONTEXT).toLowerCase(Locale.ROOT).contains(needle);
    }

    private static Map<String, Object> columnMetaPayload(Document d) {
        String id = d.get(IndexFields.ID);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("columnId", id);
        m.put("displayId", displayId(id));
        m.put("tableId", d.get(IndexFields.TABLE));
        m.put("columnIndex", d.getField(IndexFields.COLUMN).numericValue().intValue());
        m.put("header", d.get(IndexFields.HEADER));
        m.put("context", d.get(IndexFields.CONTEXT));
        m.put("size", d.getField(IndexFields.SIZE).numericValue().intValue());
        m.put("columnType", d.get(IndexFields.TYPE));
        return m;
    }

    private static Map<String, Object> runPayload(String key, String name, SearchResult res, boolean baselineOnly) {
        Map<String, Object> run = new LinkedHashMap<>();
        run.put("key", key);
        run.put("name", name);
        run.put("baselineOnly", baselineOnly);
        run.put("stats", statsPayload(res));
        List<Map<String, Object>> compactHits = new ArrayList<>(res.hits().size());
        int rank = 1;
        for (JoinResult hit : res.hits()) {
            compactHits.add(hitPayload(rank++, hit));
        }
        run.put("hits", compactHits);
        return run;
    }

    private static Map<String, Object> statsPayload(SearchResult r) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("querySize", r.querySize());
        s.put("tokensFound", r.tokensFound());
        s.put("postingsRead", r.postingsRead());
        s.put("candidates", r.candidates());
        s.put("elapsedMillis", r.elapsedMillis());
        s.put("elapsedMicros", Math.round(r.elapsedNanos() / 1_000.0));
        return s;
    }

    private static Map<String, Object> hitPayload(int rank, JoinResult h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("rank", rank);
        m.put("columnId", h.columnId());
        m.put("displayId", displayId(h.columnId()));
        m.put("tableId", h.tableId());
        m.put("columnIndex", h.columnIndex());
        m.put("header", h.header());
        m.put("context", h.context());
        m.put("overlap", h.overlap());
        m.put("columnSize", h.columnSize());
        m.put("querySize", h.querySize());
        m.put("containment", h.containment());
        m.put("jaccard", h.jaccard());
        return m;
    }

    private static boolean sameRanking(SearchResult a, SearchResult b) {
        List<String> idsA = a.hits().stream().map(JoinResult::columnId).toList();
        List<String> idsB = b.hits().stream().map(JoinResult::columnId).toList();
        return idsA.equals(idsB);
    }

    private static List<String> limitList(Set<String> tokens, int max) {
        return tokens.stream().limit(max).toList();
    }

    static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    static String textOrDefault(String value, String fallback) {
        return hasText(value) ? value.strip() : fallback;
    }

    static int positiveOrDefault(Integer value, int fallback) {
        return value == null ? fallback : value;
    }

    /** Abbrevia gli id URL di DBpedia/Mentor per la visualizzazione compatta. */
    public static String displayId(String id) {
        if (!id.startsWith("http")) {
            return id;
        }
        int q = id.indexOf('?');
        String s = id.substring(id.lastIndexOf('/', q < 0 ? id.length() - 1 : q) + 1);
        return URL_QUERY_REF.matcher(s).replaceFirst(" ref=");
    }
}
