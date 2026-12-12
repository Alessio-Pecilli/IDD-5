package it.uniroma3.idd.jts.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import it.uniroma3.idd.jts.web.SearchApiService.SearchRequest;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Server HTTP leggero (basato su {@link HttpServer} del JDK) che espone le API REST di
 * {@link SearchApiService} e, opzionalmente, serve il bundle statico del frontend React.
 */
public final class JtsHttpServer implements AutoCloseable {

    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final SearchApiService service;
    private final String host;
    private final Path staticDir;
    private final HttpServer server;
    private final ExecutorService executor;
    private final CountDownLatch stopped = new CountDownLatch(1);

    public JtsHttpServer(SearchApiService service, String host, int port, Path staticDir) throws IOException {
        this.service = Objects.requireNonNull(service);
        this.host = Objects.requireNonNull(host);
        this.staticDir = staticDir == null ? null : staticDir.toAbsolutePath().normalize();
        this.executor = Executors.newVirtualThreadPerTaskExecutor();
        this.server = HttpServer.create(new InetSocketAddress(host, port), 0);
        this.server.setExecutor(executor);
        this.server.createContext("/", this::handle);
    }

    /** Avvia il server in ascolto. */
    public void start() {
        server.start();
    }

    /** @return porta effettiva su cui il server è in ascolto */
    public int port() {
        return server.getAddress().getPort();
    }

    /** @return URL base del server */
    public String baseUrl() {
        return "http://" + host + ":" + port();
    }

    /** Blocca il thread chiamante fino a quando non viene invocato {@link #stop()} (o Ctrl+C). */
    public void awaitShutdown() {
        Thread hook = new Thread(this::stop, "jts-http-shutdown");
        Runtime.getRuntime().addShutdownHook(hook);
        try {
            stopped.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            Runtime.getRuntime().removeShutdownHook(hook);
        }
    }

    /** Arresta il server e rilascia gli eventuali thread in attesa su {@link #awaitShutdown()}. */
    public void stop() {
        server.stop(0);
        executor.shutdown();
        stopped.countDown();
    }

    @Override
    public void close() {
        stop();
    }

    private void handle(HttpExchange exchange) throws IOException {
        addCorsHeaders(exchange.getResponseHeaders());
        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
        if ("OPTIONS".equals(method)) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }
        String path = exchange.getRequestURI().getPath();
        try {
            if (path.startsWith("/api/")) {
                handleApi(exchange, method, path);
            } else {
                handleStatic(exchange, method, path);
            }
        } catch (IllegalArgumentException | JsonProcessingException e) {
            sendJson(exchange, 400, Map.of("error", e.getMessage()));
        }
    }

    private void handleApi(HttpExchange exchange, String method, String path) throws IOException {
        switch (path) {
            case "/api/info" -> {
                if (requireMethod(exchange, method, "GET")) {
                    sendJson(exchange, 200, service.info());
                }
            }
            case "/api/search" -> {
                if (requireMethod(exchange, method, "POST")) {
                    SearchRequest req = JSON.readValue(exchange.getRequestBody(), SearchRequest.class);
                    sendJson(exchange, 200, service.search(req));
                }
            }
            case "/api/compare" -> {
                if (requireMethod(exchange, method, "POST")) {
                    SearchRequest req = JSON.readValue(exchange.getRequestBody(), SearchRequest.class);
                    sendJson(exchange, 200, service.compare(req));
                }
            }
            case "/api/sample" -> {
                if (requireMethod(exchange, method, "GET")) {
                    Map<String, String> q = parseQuery(exchange.getRequestURI().getRawQuery());
                    int minSize = intParam(q, "minSize", 3);
                    int maxSize = intParam(q, "maxSize", 50);
                    long seed = longParam(q, "seed", 1L);
                    int count = intParam(q, "count", 1);
                    sendJson(exchange, 200, Map.of("samples", service.sample(minSize, maxSize, seed, count)));
                }
            }
            case "/api/columns" -> {
                if (requireMethod(exchange, method, "GET")) {
                    Map<String, String> q = parseQuery(exchange.getRequestURI().getRawQuery());
                    String filter = q.getOrDefault("q", "");
                    int limit = intParam(q, "limit", 20);
                    sendJson(exchange, 200, Map.of("columns", service.browseColumns(filter, limit)));
                }
            }
            case "/api/column" -> {
                if (requireMethod(exchange, method, "GET")) {
                    Map<String, String> q = parseQuery(exchange.getRequestURI().getRawQuery());
                    String id = q.get("id");
                    if (!SearchApiService.hasText(id)) {
                        throw new IllegalArgumentException("Parametro obbligatorio mancante: id");
                    }
                    Optional<Map<String, Object>> col = service.inspectColumn(id);
                    if (col.isPresent()) {
                        sendJson(exchange, 200, col.get());
                    } else {
                        sendJson(exchange, 404, Map.of("error", "Colonna non trovata: " + id));
                    }
                }
            }
            default -> sendJson(exchange, 404, Map.of("error", "Endpoint non trovato: " + path));
        }
    }

    private void handleStatic(HttpExchange exchange, String method, String path) throws IOException {
        if (!requireMethod(exchange, method, "GET")) {
            return;
        }
        if (staticDir == null) {
            sendJson(exchange, 404, Map.of("error", "Frontend statico non configurato (usa --static <dir>)"));
            return;
        }
        String rel = "/".equals(path) ? "index.html" : path.substring(1);
        Path target = staticDir.resolve(rel).normalize();
        if (!target.startsWith(staticDir)) {
            sendJson(exchange, 403, Map.of("error", "Accesso negato"));
            return;
        }
        if (!Files.isRegularFile(target)) {
            target = staticDir.resolve("index.html");
        }
        if (!Files.isRegularFile(target)) {
            sendJson(exchange, 404, Map.of("error", "File non trovato: " + path));
            return;
        }
        byte[] bytes = Files.readAllBytes(target);
        exchange.getResponseHeaders().set("Content-Type", contentType(target.getFileName().toString()));
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static boolean requireMethod(HttpExchange exchange, String actual, String expected) throws IOException {
        if (expected.equals(actual)) {
            return true;
        }
        sendJson(exchange, 405, Map.of("error", "Metodo non consentito: " + actual + " (atteso " + expected + ")"));
        return false;
    }

    private static void addCorsHeaders(Headers headers) {
        headers.set("Access-Control-Allow-Origin", "*");
        headers.set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
        headers.set("Access-Control-Allow-Headers", "Content-Type");
    }

    private static void sendJson(HttpExchange exchange, int status, Object payload) throws IOException {
        byte[] bytes = JSON.writeValueAsBytes(payload);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> params = new LinkedHashMap<>();
        if (!SearchApiService.hasText(rawQuery)) {
            return params;
        }
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            if (eq >= 0) {
                params.put(decode(pair.substring(0, eq)), decode(pair.substring(eq + 1)));
            } else {
                params.put(decode(pair), "");
            }
        }
        return params;
    }

    private static String decode(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }

    private static int intParam(Map<String, String> params, String key, int def) {
        String raw = params.get(key);
        return SearchApiService.hasText(raw) ? Integer.parseInt(raw) : def;
    }

    private static long longParam(Map<String, String> params, String key, long def) {
        String raw = params.get(key);
        return SearchApiService.hasText(raw) ? Long.parseLong(raw) : def;
    }

    static String contentType(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        String ext = dot < 0 ? "" : lower.substring(dot + 1);
        return switch (ext) {
            case "html" -> "text/html; charset=UTF-8";
            case "js", "mjs" -> "application/javascript; charset=UTF-8";
            case "css" -> "text/css; charset=UTF-8";
            case "json" -> "application/json; charset=UTF-8";
            case "svg" -> "image/svg+xml";
            case "png" -> "image/png";
            case "ico" -> "image/x-icon";
            default -> "application/octet-stream";
        };
    }
}
