
import java.io.IOException;
import java.io.OutputStream;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

public final class UrlSenseService {

    static final String VERSION = "1.0.0";
    static final int DEFAULT_PORT = 47615;
    static final int MAX_REQUEST_BYTES = 16 * 1024;
    static final int MAX_IN_FLIGHT = 10;
    static final int MAX_SIGNALS = 12;
    static final AtomicInteger IN_FLIGHT = new AtomicInteger();

    private UrlSenseService() {
    }

    static final class ApiError extends Exception {

        final int status;
        final String kind;

        ApiError(int status, String kind, String message) {
            super(message);
            this.status = status;
            this.kind = kind;
        }
    }

    interface Route {

        Object handle(JsonNode body) throws Exception;
    }

    public static void main(String[] args) throws Exception {
        String portText = AppSettings.get("LISTENER_PORT");
        int port = portText == null ? DEFAULT_PORT : Integer.parseInt(portText);
        String allowedOrigin = "chrome-extension://" + AppSettings.get("EXTENSION_ID");
        String expectedHost = "127.0.0.1:" + port;

        HttpServer server;
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0);
        } catch (BindException e) {
            System.out.println("URLSense: port " + port + " is already in use, so it is probably already running.");
            return;
        }

        route(server, "/status", "POST", allowedOrigin, expectedHost, body -> status());
        route(server, "/check", "POST", allowedOrigin, expectedHost, body -> check(body));
        route(server, "/classify", "POST", allowedOrigin, expectedHost, body -> classify(body));
        route(server, "/redirect", "POST", allowedOrigin, expectedHost, body -> redirect(body));
        route(server, "/scan", "POST", allowedOrigin, expectedHost, body -> scan(body));
        route(server, "/settings", "POST", allowedOrigin, expectedHost, body -> settings(body));

        ExecutorService pool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "urlsense-service");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(pool);
        server.start();
        System.out.println("URLSense service " + VERSION + " listening on " + expectedHost);
        new CountDownLatch(1).await();
    }

    private static void route(HttpServer server, String path, String method,
            String allowedOrigin, String expectedHost, Route route) {
        server.createContext(path, ex -> {
            try {
                serve(ex, method, allowedOrigin, expectedHost, route);
            } catch (Exception e) {
                try {
                    send(ex, 500, error("internal", "Internal error in the URLSense app."));
                } catch (Exception ignored) {
                }
            } finally {
                ex.close();
            }
        });
    }

    private static void serve(HttpExchange ex, String method, String allowedOrigin, String expectedHost, Route route)
            throws IOException {
        var in = ex.getRequestHeaders();
        if (!allowedOrigin.equals(in.getFirst("Origin")) || !expectedHost.equalsIgnoreCase(in.getFirst("Host"))) {
            ex.sendResponseHeaders(403, -1);
            return;
        }
        var out = ex.getResponseHeaders();
        out.set("Access-Control-Allow-Origin", allowedOrigin);
        out.set("Vary", "Origin");
        if (ex.getRequestMethod().equals("OPTIONS")) {
            out.set("Access-Control-Allow-Methods", method);
            out.set("Access-Control-Allow-Headers", "Content-Type");
            ex.sendResponseHeaders(204, -1);
            return;
        }
        if (!ex.getRequestMethod().equals(method)) {
            ex.sendResponseHeaders(405, -1);
            return;
        }

        JsonNode body = null;
        if (method.equals("POST")) {
            byte[] raw = ex.getRequestBody().readNBytes(MAX_REQUEST_BYTES + 1);
            if (raw.length > MAX_REQUEST_BYTES) {
                ex.sendResponseHeaders(413, -1);
                return;
            }
            try {
                body = UrlChecker.MAPPER.readTree(raw);
            } catch (IOException e) {
                ex.sendResponseHeaders(400, -1);
                return;
            }
            if (body == null || !body.isObject()) {
                ex.sendResponseHeaders(400, -1);
                return;
            }
        }

        if (IN_FLIGHT.incrementAndGet() > MAX_IN_FLIGHT) {
            IN_FLIGHT.decrementAndGet();
            send(ex, 429, error("busy", "URLSense is busy with other links. Try again in a moment."));
            return;
        }
        try {
            send(ex, 200, route.handle(body));
        } catch (ApiError e) {
            send(ex, e.status, error(e.kind, e.getMessage()));
        } catch (Exception e) {
            ApiError mapped = translate(e);
            send(ex, mapped.status, error(mapped.kind, mapped.getMessage()));
        } finally {
            IN_FLIGHT.decrementAndGet();
        }
    }

    private static Map<String, Object> error(String kind, String message) {
        return Map.of("error", Map.of("kind", kind, "message", message));
    }

    private static void send(HttpExchange ex, int status, Object value) throws IOException {
        byte[] bytes = UrlChecker.MAPPER.writeValueAsBytes(value);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    static ApiError translate(Exception e) {
        String msg = String.valueOf(e.getMessage());
        if (msg.startsWith("No Groq API key")) {
            return new ApiError(502, "no-key", "No Groq API key is set yet. Add one in the URLSense settings.");
        }
        if (msg.contains("accept the API key")) {
            return new ApiError(502, "bad-key", "Groq didn't accept the API key.");
        }
        if (msg.contains("usage limit")) {
            return new ApiError(502, "rate-limit", "Groq's free usage limit was reached. Try again in a few minutes.");
        }
        if (msg.contains("does not exist") || msg.startsWith("404")) {
            return new ApiError(502, "bad-model", "Groq says the chosen model isn't available. "
                    + "Pick another one under Advanced in the settings.");
        }
        if (msg.startsWith("urlscan.io isn't set up")) {
            return new ApiError(502, "no-urlscan-key",
                    "urlscan.io isn't set up. Add your urlscan.io key in the URLSense settings.");
        }
        if (msg.startsWith("urlscan.io")) {
            return new ApiError(502, "urlscan", UrlChecker.clean(msg, 300));
        }
        if (msg.startsWith("Couldn't get an answer from Groq")) {
            return new ApiError(502, "groq", UrlChecker.clean(msg, 300));
        }
        return new ApiError(500, "internal", "Something went wrong while checking this link.");
    }

    private static Object status() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("version", VERSION);
        out.put("groqKey", AppSettings.get("GROQ_API_KEY") != null);
        out.put("urlscanKey", AppSettings.get("URLSCAN_API_KEY") != null);
        out.put("model", AppSettings.get("GROQ_MODEL"));
        return out;
    }

    private static String urlFrom(JsonNode body) throws ApiError {
        String raw = body.path("url").asText("");
        try {
            return UrlChecker.normalizeUrl(raw);
        } catch (Exception e) {
            throw new ApiError(400, "bad-url", "That doesn't look like a valid http(s) link.");
        }
    }

    private static Object result(UrlChecker.Result r) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("verdict", r.verdict);
        out.put("confidence", r.confidence);
        out.put("reasoning", r.reasoning);
        out.put("redFlags", r.redFlags);
        out.put("signals", r.signals);
        return out;
    }

    private static Object check(JsonNode body) throws Exception {
        return result(UrlChecker.checkUrl(urlFrom(body)));
    }

    private static Object classify(JsonNode body) throws Exception {
        String url = urlFrom(body);
        List<String> signals = new ArrayList<>();
        for (JsonNode s : body.path("signals")) {
            if (signals.size() >= MAX_SIGNALS) {
                break;
            }
            signals.add(UrlChecker.clean(s.asText(""), 600));
        }
        return result(UrlChecker.classify(url, signals));
    }

    private static Object redirect(JsonNode body) throws Exception {
        return Map.of("chain", UrlChecker.safeHeaderCheck(urlFrom(body)));
    }

    private static Object scan(JsonNode body) throws Exception {
        return result(UrlChecker.urlscanCheck(urlFrom(body)));
    }

    private static Object settings(JsonNode body) throws Exception {
        String groq = body.path("groqKey").asText("").trim();
        String urlscan = body.path("urlscanKey").asText("").trim();
        String model = body.path("groqModel").asText("").trim();

        String problem = null;
        if (!groq.isEmpty()) {
            problem = AppSettings.keyFormatProblem(groq);
        }
        if (problem == null && !urlscan.isEmpty()) {
            problem = AppSettings.keyFormatProblem(urlscan);
        }
        if (problem == null && !model.isEmpty() && !model.matches("[A-Za-z0-9._:/\\-]{1,80}")) {
            problem = "That model name has characters a model name doesn't use.";
        }
        if (problem != null) {
            throw new ApiError(400, "bad-input", problem);
        }

        String state = "ok";
        String message = "";
        if (!groq.isEmpty()) {
            AppSettings.KeyCheck check = AppSettings.testGroqKey(groq);
            state = check.status().name().toLowerCase();
            message = check.message();
            if (check.status() == AppSettings.Status.REJECTED) {
                return Map.of("status", state, "message", message, "saved", false);
            }
        }

        Map<String, String> updates = new LinkedHashMap<>();
        if (!groq.isEmpty()) {
            updates.put("GROQ_API_KEY", groq);
        }
        if (!urlscan.isEmpty()) {
            updates.put("URLSCAN_API_KEY", urlscan);
        }
        if (!model.isEmpty()) {
            updates.put("GROQ_MODEL", model);
        }
        if (!updates.isEmpty()) {
            AppSettings.save(updates);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", state);
        out.put("message", message);
        out.put("saved", !updates.isEmpty());
        out.put("groqKey", AppSettings.get("GROQ_API_KEY") != null);
        out.put("urlscanKey", AppSettings.get("URLSCAN_API_KEY") != null);
        return out;
    }
}
