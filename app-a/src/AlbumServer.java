import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Application A: a local, in-memory album service with live change events. */
public final class AlbumServer {
    record Album(String id, String title, String artist) {
        String json() {
            return "{\"id\":" + quote(id) + ",\"title\":" + quote(title)
                + ",\"artist\":" + quote(artist) + "}";
        }
    }

    private final Map<String, Album> albums = new LinkedHashMap<>();
    private final Set<BlockingQueue<String>> listeners = ConcurrentHashMap.newKeySet();

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        var app = new AlbumServer();
        app.seed("Kind of Blue", "Miles Davis");
        app.seed("Blue", "Joni Mitchell");
        app.seed("Discovery", "Daft Punk");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext("/", app::handle);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop(0);
            executor.shutdownNow();
        }));
        server.start();
        System.out.println("Application A listening at http://127.0.0.1:" + port);
    }

    private void seed(String title, String artist) {
        String id = UUID.randomUUID().toString();
        albums.put(id, new Album(id, title, artist));
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            String origin = exchange.getRequestHeaders().getFirst("Origin");
            if (origin != null) {
                if (!Set.of("http://127.0.0.1:8081", "http://localhost:8081").contains(origin)) {
                    json(exchange, 403, "{\"error\":\"Origin is not allowed.\"}");
                    return;
                }
                exchange.getResponseHeaders().set("Access-Control-Allow-Origin", origin);
                exchange.getResponseHeaders().set("Vary", "Origin");
            }
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            if (method.equals("OPTIONS")) {
                exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
                exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
                exchange.sendResponseHeaders(204, -1);
            } else if (path.equals("/health") && method.equals("GET")) {
                json(exchange, 200, "{\"status\":\"ok\"}");
            } else if (path.equals("/events") && method.equals("GET")) {
                events(exchange);
            } else if (path.equals("/albums") || path.matches("/albums/[^/]+")) {
                albumRequest(exchange, method, path);
            } else {
                json(exchange, 404, "{\"error\":\"Route not found.\"}");
            }
        } catch (IllegalArgumentException exception) {
            json(exchange, 400, "{\"error\":" + quote(exception.getMessage()) + "}");
        } catch (IOException exception) {
            // A disconnected HTTP or SSE client does not affect the other clients.
        } finally {
            exchange.close();
        }
    }

    private synchronized void albumRequest(HttpExchange exchange, String method, String path) throws IOException {
        boolean collection = path.equals("/albums");
        String id = collection ? null : path.substring("/albums/".length());
        if (collection && method.equals("GET")) {
            json(exchange, 200, "[" + String.join(",", albums.values().stream().map(Album::json).toList()) + "]");
            return;
        }
        if ((!collection && !Set.of("PUT", "DELETE").contains(method))
            || (collection && !method.equals("POST"))) {
            exchange.getResponseHeaders().set("Allow", collection ? "GET, POST, OPTIONS" : "PUT, DELETE, OPTIONS");
            json(exchange, 405, "{\"error\":\"Method not allowed.\"}");
            return;
        }
        if (!collection && !albums.containsKey(id)) {
            json(exchange, 404, "{\"error\":\"This album no longer exists. Refresh the list.\"}");
            return;
        }
        if (method.equals("DELETE")) {
            albums.remove(id);
            broadcast("deleted", id);
            exchange.sendResponseHeaders(204, -1);
            return;
        }
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType == null || !contentType.split(";", 2)[0].trim().equalsIgnoreCase("application/x-www-form-urlencoded")) {
            json(exchange, 415, "{\"error\":\"Send application/x-www-form-urlencoded data.\"}");
            return;
        }
        Map<String, String> fields = form(exchange);
        String title = validated(fields.get("title"), "Title");
        String artist = validated(fields.get("artist"), "Artist");
        if (collection) id = UUID.randomUUID().toString();
        var album = new Album(id, title, artist);
        albums.put(id, album);
        broadcast(collection ? "created" : "updated", id);
        if (collection) exchange.getResponseHeaders().set("Location", "/albums/" + id);
        json(exchange, collection ? 201 : 200, album.json());
    }

    private static Map<String, String> form(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readNBytes(16_385);
        if (bytes.length > 16_384) throw new IllegalArgumentException("Request body is too large.");
        Map<String, String> fields = new HashMap<>();
        for (String pair : new String(bytes, StandardCharsets.UTF_8).split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length != 2) throw new IllegalArgumentException("Invalid form data.");
            String key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            String value = URLDecoder.decode(parts[1], StandardCharsets.UTF_8);
            if (fields.putIfAbsent(key, value) != null) throw new IllegalArgumentException("Duplicate form field.");
        }
        return fields;
    }

    private static String validated(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " is required.");
        value = value.strip();
        if (value.length() > 200) throw new IllegalArgumentException(field + " must be 200 characters or fewer.");
        return value;
    }

    private void broadcast(String action, String id) {
        String event = "event: albums-changed\ndata: {\"action\":" + quote(action) + ",\"id\":" + quote(id) + "}\n\n";
        for (var queue : listeners) {
            // Events invalidate the whole list, so a slow subscriber only needs the newest event.
            if (!queue.offer(event)) { queue.poll(); queue.offer(event); }
        }
    }

    private void events(HttpExchange exchange) throws IOException {
        var queue = new ArrayBlockingQueue<String>(1);
        listeners.add(queue);
        try {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
            exchange.sendResponseHeaders(200, 0);
            var output = exchange.getResponseBody();
            output.write("retry: 2000\nevent: connected\ndata: {}\n\n".getBytes(StandardCharsets.UTF_8));
            output.flush();
            while (!Thread.currentThread().isInterrupted()) {
                String event = queue.poll(15, TimeUnit.SECONDS);
                output.write((event == null ? ": heartbeat\n\n" : event).getBytes(StandardCharsets.UTF_8));
                output.flush();
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } finally {
            listeners.remove(queue);
        }
    }

    private static void json(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static String quote(String value) {
        var result = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> result.append("\\\"");
                case '\\' -> result.append("\\\\");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> {
                    if (c < 32) result.append(String.format("\\u%04x", (int) c));
                    else result.append(c);
                }
            }
        }
        return result.append('"').toString();
    }
}
