package it.uniroma3.idd.jts.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import it.uniroma3.idd.jts.JoinableTableSearch;
import it.uniroma3.idd.jts.TestData;
import it.uniroma3.idd.jts.index.ColumnIndexWriter;
import it.uniroma3.idd.jts.io.TableSource;
import it.uniroma3.idd.jts.model.Column;
import it.uniroma3.idd.jts.model.Table;
import it.uniroma3.idd.jts.normalize.Normalizers;
import it.uniroma3.idd.jts.web.SearchApiService.SearchRequest;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebServerTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();

    @TempDir
    Path tmp;

    private Path buildToyIndex(boolean storeTokens) throws IOException {
        Path dir = tmp.resolve("toy-index-" + storeTokens);
        try (Directory d = FSDirectory.open(dir);
             ColumnIndexWriter w = new ColumnIndexWriter(d, Normalizers.standard(), true, 1, storeTokens)) {
            w.addAll(TableSource.open(TestData.resource("toy")), 0, n -> { });
        }
        return dir;
    }

    private HttpResponse<String> get(String url) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String url, String body) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> method(String verb, String url) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create(url))
                .method(verb, HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void apiEndpointsWorkEndToEndOnToyIndex() throws Exception {
        try (JoinableTableSearch jts = JoinableTableSearch.open(buildToyIndex(true), Normalizers.standard());
             JtsHttpServer server = new JtsHttpServer(
                     new SearchApiService(jts, "toy-index", "standard"), "127.0.0.1", 0, null)) {
            server.start();
            String base = server.baseUrl();

            // OPTIONS CORS preflight
            HttpResponse<String> opt = method("OPTIONS", base + "/api/search");
            assertEquals(204, opt.statusCode());
            assertEquals("*", opt.headers().firstValue("Access-Control-Allow-Origin").orElse(""));

            // GET /api/info
            HttpResponse<String> infoRes = get(base + "/api/info");
            assertEquals(200, infoRes.statusCode());
            JsonNode info = JSON.readTree(infoRes.body());
            assertEquals("toy-index", info.get("indexName").asText());
            assertTrue(info.get("numColumns").asInt() > 10);
            assertTrue(info.get("hasStoredTokens").asBoolean());

            // POST /api/search by values (defaults + custom options + cache reuse)
            HttpResponse<String> searchRes = post(base + "/api/search",
                    "{\"values\":[\"Roma\",\"Milano\",\"Napoli\",\"La Spezia\",\"Inesistente\"]}");
            assertEquals(200, searchRes.statusCode());
            JsonNode search = JSON.readTree(searchRes.body());
            assertEquals("MergeOpt", search.get("algorithm").asText());
            assertEquals("italian_cities#0", search.at("/hits/0/columnId").asText());
            assertEquals(4, search.at("/hits/0/overlap").asInt());
            assertTrue(search.at("/hits/0/matchedTokens").size() == 4);
            assertTrue(search.at("/hits/0/extraTokens").size() > 0);
            assertTrue(search.at("/hits/0/siblingHeaders").size() == 2);

            // Second search reuses cached searcher and tests excludeTableId + tieBreaker=size + sameType
            HttpResponse<String> search2 = post(base + "/api/search",
                    "{\"values\":[\"Roma\",\"Milano\"],\"excludeTableId\":\"italian_cities\","
                            + "\"k\":3,\"algorithm\":\"mergelist\",\"tieBreaker\":\"size\",\"sameType\":true,"
                            + "\"normalizer\":\"enhanced\"}");
            assertEquals(200, search2.statusCode());
            JsonNode s2 = JSON.readTree(search2.body());
            assertEquals("MergeList-SmallCol-SameType", s2.get("algorithm").asText());
            for (JsonNode hit : s2.get("hits")) {
                assertFalse("italian_cities".equals(hit.get("tableId").asText()));
            }

            // POST /api/search by columnId
            HttpResponse<String> byCol = post(base + "/api/search",
                    "{\"columnId\":\"weather#0\",\"k\":5,\"algorithm\":\"mergeopt\"}");
            assertEquals(200, byCol.statusCode());
            JsonNode byColJson = JSON.readTree(byCol.body());
            assertEquals("weather#0", byColJson.at("/query/columnId").asText());
            assertEquals("italian_cities#0", byColJson.at("/hits/0/columnId").asText());

            // POST /api/compare (default docid: exact match across all 3)
            HttpResponse<String> cmp1 = post(base + "/api/compare",
                    "{\"values\":[\"Roma\",\"Milano\",\"Napoli\",\"Torino\"],\"k\":5}");
            assertEquals(200, cmp1.statusCode());
            JsonNode cmp1Json = JSON.readTree(cmp1.body());
            assertTrue(cmp1Json.at("/summary/exactMatchOptVsList").asBoolean());
            assertTrue(cmp1Json.at("/summary/exactMatchOptVsLucene").asBoolean());
            assertFalse(cmp1Json.at("/summary/luceneBaselineOnly").asBoolean());
            assertEquals(3, cmp1Json.get("runs").size());

            // POST /api/compare (size tie-break & sameType: luceneBaselineOnly = true) + zero postings case
            HttpResponse<String> cmp2 = post(base + "/api/compare",
                    "{\"values\":[\"Roma\",\"Milano\"],\"tieBreaker\":\"size\",\"sameType\":false}");
            assertEquals(200, cmp2.statusCode());
            assertTrue(JSON.readTree(cmp2.body()).at("/summary/luceneBaselineOnly").asBoolean());

            HttpResponse<String> cmp3 = post(base + "/api/compare",
                    "{\"values\":[\"zz_unknown_token_zz\"],\"tieBreaker\":\"docid\",\"sameType\":true}");
            assertEquals(200, cmp3.statusCode());
            JsonNode cmp3Json = JSON.readTree(cmp3.body());
            assertTrue(cmp3Json.at("/summary/luceneBaselineOnly").asBoolean());
            assertEquals(0.0, cmp3Json.at("/summary/postingsSavedRatio").asDouble());

            // GET /api/sample (with default params and explicit params)
            assertEquals(200, get(base + "/api/sample").statusCode());
            HttpResponse<String> samp = get(base + "/api/sample?minSize=3&maxSize=20&seed=42&count=2");
            assertEquals(200, samp.statusCode());
            assertEquals(2, JSON.readTree(samp.body()).get("samples").size());

            // GET /api/columns (no filter, exact ID match, header match, context match, id substring match)
            assertEquals(200, get(base + "/api/columns").statusCode());
            JsonNode exactCol = JSON.readTree(get(base + "/api/columns?q=italian_cities%230&limit=5").body());
            assertEquals("italian_cities#0", exactCol.at("/columns/0/columnId").asText());
            assertTrue(JSON.readTree(get(base + "/api/columns?q=capoluogo").body()).get("columns").size() >= 1);
            assertTrue(JSON.readTree(get(base + "/api/columns?q=weather.tsv").body()).get("columns").size() >= 1);
            assertTrue(JSON.readTree(get(base + "/api/columns?q=airports").body()).get("columns").size() >= 1);

            // GET /api/column (found, missing, missing param)
            String encodedId = URLEncoder.encode("italian_cities#0", StandardCharsets.UTF_8);
            HttpResponse<String> colRes = get(base + "/api/column?id=" + encodedId);
            assertEquals(200, colRes.statusCode());
            JsonNode colJson = JSON.readTree(colRes.body());
            assertEquals("city", colJson.get("header").asText());
            assertEquals(3, colJson.get("siblingColumns").size());

            assertEquals(404, get(base + "/api/column?id=missing%239").statusCode());
            assertEquals(400, get(base + "/api/column").statusCode());
            assertEquals(400, get(base + "/api/column?id=").statusCode());

            // Error cases: 400 bad JSON, 400 invalid args, 404 unknown route, 405 wrong method, 404 no staticDir
            assertEquals(400, post(base + "/api/search", "{bad json").statusCode());
            assertEquals(400, post(base + "/api/search", "{\"values\":[\"Roma\"],\"k\":0}").statusCode());
            assertEquals(400, post(base + "/api/search", "{\"columnId\":\"nope#0\"}").statusCode());
            assertEquals(404, get(base + "/api/unknown").statusCode());
            assertEquals(404, get(base + "/").statusCode());
            assertEquals(405, post(base + "/api/info", "{}").statusCode());
            assertEquals(405, get(base + "/api/search").statusCode());
            assertEquals(405, get(base + "/api/compare").statusCode());
            assertEquals(405, post(base + "/api/sample", "{}").statusCode());
            assertEquals(405, post(base + "/api/columns", "{}").statusCode());
            assertEquals(405, post(base + "/api/column?id=weather%230", "{}").statusCode());
            assertEquals(405, post(base + "/index.html", "{}").statusCode());
        }
    }

    @Test
    void servesStaticFilesSpaFallbackAndBlocksTraversal() throws Exception {
        Path webDir = Files.createDirectories(tmp.resolve("web"));
        Files.writeString(webDir.resolve("index.html"), "<html>ok</html>");
        Files.writeString(webDir.resolve("app.js"), "console.log(1);");
        Files.writeString(webDir.resolve("style.css"), "body{}");
        Files.writeString(webDir.resolve("logo.svg"), "<svg/>");

        try (JoinableTableSearch jts = JoinableTableSearch.open(buildToyIndex(true), Normalizers.standard());
             JtsHttpServer server = new JtsHttpServer(
                     new SearchApiService(jts, "toy", "standard"), "127.0.0.1", 0, webDir)) {
            server.start();
            String base = server.baseUrl();

            HttpResponse<String> root = get(base + "/");
            assertEquals(200, root.statusCode());
            assertEquals("<html>ok</html>", root.body());
            assertTrue(root.headers().firstValue("Content-Type").orElse("").contains("text/html"));

            HttpResponse<String> js = get(base + "/app.js");
            assertEquals(200, js.statusCode());
            assertTrue(js.headers().firstValue("Content-Type").orElse("").contains("javascript"));

            // SPA fallback for unknown route -> index.html
            HttpResponse<String> spa = get(base + "/some/route");
            assertEquals(200, spa.statusCode());
            assertEquals("<html>ok</html>", spa.body());

            // Traversal blocked with 403
            HttpResponse<String> trav = get(base + "/%2e%2e/secret.txt");
            assertEquals(403, trav.statusCode());

            // Missing index.html -> 404
            Files.delete(webDir.resolve("index.html"));
            assertEquals(404, get(base + "/").statusCode());
        }
    }

    @Test
    void serviceEdgeCasesEmptyNoTokensDeletionsAndLimits() throws Exception {
        // 1. Empty index
        try (Directory emptyDir = new ByteBuffersDirectory()) {
            try (ColumnIndexWriter w = new ColumnIndexWriter(emptyDir, Normalizers.standard())) {
                w.commit();
            }
            try (JoinableTableSearch jts = JoinableTableSearch.open(emptyDir, Normalizers.standard())) {
                SearchApiService svc = new SearchApiService(jts, "empty", "standard");
                assertEquals(false, svc.info().get("hasStoredTokens"));
                assertTrue(svc.browseColumns("", 10).isEmpty());
            }
        }

        // 2. Index without stored tokens
        try (JoinableTableSearch jts = JoinableTableSearch.open(buildToyIndex(false), Normalizers.standard())) {
            SearchApiService svc = new SearchApiService(jts, "notok", "standard");
            assertEquals(false, svc.info().get("hasStoredTokens"));
            assertThrows(IllegalArgumentException.class, () -> svc.search(
                    new SearchRequest(null, "weather#0", null, 5, null, null, null, null)));
            Map<String, Object> searchRes = svc.search(
                    new SearchRequest(List.of("Roma", "Milano"), null, null, 3, "mergelist", "docid", false, null));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> hits = (List<Map<String, Object>>) searchRes.get("hits");
            assertFalse(hits.isEmpty());
            assertEquals(List.of(), hits.getFirst().get("matchedTokens"));

            Optional<Map<String, Object>> col = svc.inspectColumn("weather#0");
            assertTrue(col.isPresent());
            assertEquals(false, col.get().get("hasStoredTokens"));
        }

        // 3. Synthetic index with deleted docs, empty headers, >200 query tokens, >80 matched, >16 extra, scan limit
        try (Directory dir = new ByteBuffersDirectory()) {
            List<String> bigCol = new ArrayList<>();
            for (int i = 0; i < 210; i++) {
                bigCol.add("tok_" + i);
            }
            List<String> queryVals = new ArrayList<>();
            for (int i = 0; i < 210; i++) {
                queryVals.add(i < 90 ? "tok_" + i : "qonly_" + i);
            }
            Table tDeleted = new Table("del", "del.csv", 1, List.of(new Column("del", 0, "h", List.of("x"))));
            Table tBig = new Table("big", "big.csv", bigCol.size(), List.of(
                    new Column("big", 0, "main", bigCol),
                    new Column("big", 1, "", List.of("a", "b"))));
            Table tExtra = new Table("extra", "extra.csv", 2, List.of(
                    new Column("extra", 0, "other", List.of("z1", "z2"))));
            List<Table> synTables = new ArrayList<>();
            synTables.add(tDeleted);
            synTables.add(tBig);
            synTables.add(tExtra);
            for (int i = 0; i < 8; i++) {
                synTables.add(new Table("f" + i, "f" + i + ".csv", 1,
                        List.of(new Column("f" + i, 0, "fh", List.of("fv" + i)))));
            }
            try (ColumnIndexWriter w = new ColumnIndexWriter(dir, Normalizers.standard())) {
                w.addAll(TableSource.of(synTables), 0, n -> { });
                w.deleteTable("del");
            }
            try (JoinableTableSearch jts = JoinableTableSearch.open(dir, Normalizers.standard())) {
                assertTrue(jts.reader().hasDeletions());
                SearchApiService svc = new SearchApiService(jts, "syn", "standard", 1);
                assertEquals(true, svc.info().get("hasStoredTokens"));
                // browse hits deleted doc (doc 0) + live doc + scan limit = 1
                assertEquals(1, svc.browseColumns("", 10).size());
                // browse hits out.size() < clamped == false (limit = 1 with higher scan limit)
                SearchApiService svcFull = new SearchApiService(jts, "syn", "standard");
                assertEquals(1, svcFull.browseColumns("", 1).size());
                // null values request
                Map<String, Object> emptyQuery = svc.search(
                        new SearchRequest(null, null, "  ", null, null, null, null, null));
                assertEquals(0, ((Map<?, ?>) emptyQuery.get("stats")).get("querySize"));
                // >200 query tokens, >80 matched tokens, >16 extra tokens, empty sibling header ("col#1")
                Map<String, Object> bigRes = svc.search(
                        new SearchRequest(queryVals, null, null, 5, "mergeopt", "docid", false, "standard"));
                @SuppressWarnings("unchecked")
                Map<String, Object> qPayload = (Map<String, Object>) bigRes.get("query");
                assertEquals(200, ((List<?>) qPayload.get("tokenStats")).size());
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> hits = (List<Map<String, Object>>) bigRes.get("hits");
                assertEquals(80, ((List<?>) hits.getFirst().get("matchedTokens")).size());
                assertEquals(16, ((List<?>) hits.getFirst().get("extraTokens")).size());
                assertEquals(List.of("col#1"), hits.getFirst().get("siblingHeaders"));
            }
        }
    }

    @Test
    void awaitShutdownHandlesStopAndInterruptAndHelpersWork() throws Exception {
        try (JoinableTableSearch jts = JoinableTableSearch.open(buildToyIndex(true), Normalizers.standard());
             JtsHttpServer server1 = new JtsHttpServer(
                     new SearchApiService(jts, "toy", "standard"), "127.0.0.1", 0, null)) {
            server1.start();
            CountDownLatch started = new CountDownLatch(1);
            Thread waiter = new Thread(() -> {
                started.countDown();
                server1.awaitShutdown();
            });
            waiter.start();
            assertTrue(started.await(2, TimeUnit.SECONDS));
            server1.stop();
            waiter.join(2_000);
            assertFalse(waiter.isAlive());
        }

        try (JoinableTableSearch jts = JoinableTableSearch.open(buildToyIndex(true), Normalizers.standard());
             JtsHttpServer server2 = new JtsHttpServer(
                     new SearchApiService(jts, "toy", "standard"), "127.0.0.1", 0, null)) {
            server2.start();
            AtomicBoolean interrupted = new AtomicBoolean();
            CountDownLatch started = new CountDownLatch(1);
            Thread waiter = new Thread(() -> {
                started.countDown();
                server2.awaitShutdown();
                interrupted.set(Thread.currentThread().isInterrupted());
            });
            waiter.start();
            assertTrue(started.await(2, TimeUnit.SECONDS));
            Thread.sleep(30);
            waiter.interrupt();
            waiter.join(2_000);
            assertTrue(interrupted.get());
        }

        // Helper branches: parseQuery, contentType, displayId, hasText
        assertEquals(Map.of(), JtsHttpServer.parseQuery(null));
        assertEquals(Map.of(), JtsHttpServer.parseQuery("  "));
        assertEquals(Map.of("a", "1", "flag", ""), JtsHttpServer.parseQuery("a=1&flag"));
        assertEquals("text/html; charset=UTF-8", JtsHttpServer.contentType("index.html"));
        assertEquals("application/javascript; charset=UTF-8", JtsHttpServer.contentType("a.mjs"));
        assertEquals("text/css; charset=UTF-8", JtsHttpServer.contentType("a.css"));
        assertEquals("application/json; charset=UTF-8", JtsHttpServer.contentType("a.json"));
        assertEquals("image/svg+xml", JtsHttpServer.contentType("a.svg"));
        assertEquals("image/png", JtsHttpServer.contentType("a.png"));
        assertEquals("image/x-icon", JtsHttpServer.contentType("a.ico"));
        assertEquals("application/octet-stream", JtsHttpServer.contentType("README"));
        assertEquals("application/octet-stream", JtsHttpServer.contentType("a.bin"));
        assertEquals("plain#0", SearchApiService.displayId("plain#0"));
        assertEquals("Page ref=1_2#0",
                SearchApiService.displayId("http://dbpedia.org/resource/Page?dbpv=2016&ref=1_2#0"));
        assertEquals("Page#3", SearchApiService.displayId("https://example.org/x/Page#3"));
        assertNull(SearchApiService.textOrDefault(" ", null));
    }
}
