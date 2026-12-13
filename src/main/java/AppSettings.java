
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.Properties;

final class AppSettings {

    static final String DEFAULT_GROQ_BASE_URL = "https://api.groq.com/openai/v1";
    static final String DEFAULT_GROQ_MODEL = "openai/gpt-oss-120b";

    static final String DEFAULT_EXTENSION_ID = "nfggnflooijimfheglpaenpchklgkcpe";

    private AppSettings() {
    }

    static Path configFile() {
        String override = System.getProperty("urlsense.home");
        Path dir = override != null
                ? Paths.get(override)
                : Paths.get(System.getProperty("user.home"), ".urlsense");
        return dir.resolve("config.properties");
    }

    static Properties load() {
        Properties defaults = new Properties();
        defaults.setProperty("GROQ_BASE_URL", DEFAULT_GROQ_BASE_URL);
        defaults.setProperty("GROQ_MODEL", DEFAULT_GROQ_MODEL);
        defaults.setProperty("EXTENSION_ID", DEFAULT_EXTENSION_ID);

        Properties p = new Properties(defaults);
        Path file = configFile();
        if (Files.isRegularFile(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                p.load(r);
            } catch (IOException ignored) {
            }
        }
        for (Object key : new ArrayList<>(p.keySet())) {
            String value = p.getProperty((String) key);
            if (value == null || value.isBlank() || value.startsWith("your-")) {
                p.remove(key);
            }
        }
        return p;
    }

    static String get(String name) {
        String value = load().getProperty(name);
        return value == null || value.isBlank() ? null : value.trim();
    }

    static synchronized void save(Map<String, String> updates) throws IOException {
        Path file = configFile();
        Path dir = file.getParent();
        boolean posix = dir.getFileSystem().supportedFileAttributeViews().contains("posix");

        if (!Files.isDirectory(dir)) {
            if (posix) {
                Files.createDirectories(dir,
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            } else {
                Files.createDirectories(dir);
            }
        }

        Properties p = new Properties();
        if (Files.isRegularFile(file)) {
            try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                p.load(r);
            }
        }
        for (Map.Entry<String, String> e : updates.entrySet()) {
            if (e.getValue() != null && !e.getValue().isBlank()) {
                p.setProperty(e.getKey(), e.getValue().trim());
            }
        }

        Path tmp = posix
                ? Files.createTempFile(dir, "config", ".tmp",
                        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
                : Files.createTempFile(dir, "config", ".tmp");
        try {
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                p.store(w, "URLSense settings. This file contains API keys: don't share it.");
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    static String keyFormatProblem(String key) {
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c <= ' ' || c > '~') {
                return "A key has no spaces, line breaks or special characters. Copy it again and paste only the key.";
            }
        }
        return key.length() < 8 ? "That is too short to be an API key." : null;
    }

    enum Status {
        OK, REJECTED, UNREACHABLE
    }

    record KeyCheck(Status status, String message) {

    }

    static KeyCheck testGroqKey(String apiKey) {
        return testGroqKey(apiKey, load().getProperty("GROQ_BASE_URL"));
    }

    static KeyCheck testGroqKey(String apiKey, String baseUrl) {
        String base = baseUrl.replaceAll("/+$", "").replaceAll("/chat/completions$", "");
        HttpRequest req;
        try {
            req = HttpRequest.newBuilder(URI.create(base + "/models"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
        } catch (IllegalArgumentException e) {
            return new KeyCheck(Status.UNREACHABLE, "The key or the Groq address in the settings file isn't usable.");
        }

        try {
            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();
            int code = client.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (code == 200 || code == 429) {
                return new KeyCheck(Status.OK, "");
            }
            if (code == 401 || code == 403) {
                return new KeyCheck(Status.REJECTED, "Groq didn't accept that key. Check that you copied all of it.");
            }
            return new KeyCheck(Status.UNREACHABLE, "Groq answered with HTTP " + code + ".");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new KeyCheck(Status.UNREACHABLE, "The test was interrupted.");
        } catch (IOException e) {
            return new KeyCheck(Status.UNREACHABLE,
                    "Couldn't reach Groq (" + e.getClass().getSimpleName() + "). Check your internet connection.");
        }
    }
}
