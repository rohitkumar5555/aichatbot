package backend;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatServer {

    private static final String DEFAULT_DB_URL = "jdbc:mysql://localhost:3306/chatbot";
    private static final String DEFAULT_DB_USER = "root";
    private static final String DEFAULT_DB_PASSWORD = "@MsrR8986";
    private static final String DEFAULT_HF_TOKEN = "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";
    private static final String DEFAULT_HF_MODEL = "meta-llama/Llama-3.1-8B-Instruct";
    private static final int PORT = 9090;
    private static final Pattern JSON_FIELD_PATTERN_TEMPLATE =
            Pattern.compile("\"%s\"\\s*:\\s*\"(.*?)\"", Pattern.DOTALL);

    private static Connection connection;
    private static final HttpClient httpClient = HttpClient.newHttpClient();

    public static void main(String[] args) {
        try {
            connectDatabase();
            initializeDatabase();

            HttpServer server = HttpServer.create(new InetSocketAddress(PORT), 0);
            server.createContext("/", new StaticFileHandler("frontend/index.html", "text/html; charset=UTF-8"));
            server.createContext("/style.css", new StaticFileHandler("frontend/style.css", "text/css; charset=UTF-8"));
            server.createContext("/script.js", new StaticFileHandler("frontend/script.js", "application/javascript; charset=UTF-8"));
            server.createContext("/login", new LoginHandler());
            server.createContext("/register", new RegisterHandler());
            server.createContext("/chat", new ChatHandler());
            server.createContext("/history", new HistoryHandler());
            server.createContext("/health", exchange ->
                    sendJson(exchange, 200, "{\"status\":\"ok\"}")
            );

            server.setExecutor(Executors.newFixedThreadPool(10));
            server.start();

            System.out.println("Server running at http://localhost:" + PORT);
            System.out.println("Open in browser: http://localhost:" + PORT);
        } catch (Exception e) {
            e.printStackTrace();
            System.err.println("Server start failed: " + e.getMessage());
        }
    }

    private static void connectDatabase() throws Exception {
        String dbUrl = getEnvOrDefault("DB_URL", DEFAULT_DB_URL);
        String dbUser = getEnvOrDefault("DB_USER", DEFAULT_DB_USER);
        String dbPassword = getEnvOrDefault("DB_PASSWORD", DEFAULT_DB_PASSWORD);
        connection = DriverManager.getConnection(dbUrl, dbUser, dbPassword);
    }

    private static void initializeDatabase() throws Exception {
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS users (
                        id INT PRIMARY KEY AUTO_INCREMENT,
                        name VARCHAR(100) NOT NULL,
                        email VARCHAR(190) NOT NULL UNIQUE,
                        password_hash VARCHAR(64) NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                    )
                    """);

            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS chat_messages (
                        id INT PRIMARY KEY AUTO_INCREMENT,
                        user_email VARCHAR(190) NOT NULL,
                        message TEXT NOT NULL,
                        reply TEXT NOT NULL,
                        mode VARCHAR(30) NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
        }

        if (!userExists("demo@chat.com")) {
            createUser("Demo User", "demo@chat.com", "123456");
            System.out.println("Demo login created: demo@chat.com / 123456");
        }
    }

    private static boolean userExists(String email) throws Exception {
        String sql = "SELECT 1 FROM users WHERE email = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static void createUser(String name, String email, String password) throws Exception {
        String sql = "INSERT INTO users(name, email, password_hash) VALUES (?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, email);
            ps.setString(3, sha256(password));
            ps.executeUpdate();
        }
    }

    private static boolean validateUser(String email, String password) throws Exception {
        String sql = "SELECT password_hash FROM users WHERE email = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, email);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return false;
                }
                return rs.getString("password_hash").equals(sha256(password));
            }
        }
    }

    private static void saveChat(String email, String message, String reply, String mode) {
        String sql = "INSERT INTO chat_messages(user_email, message, reply, mode) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, email);
            ps.setString(2, message);
            ps.setString(3, reply);
            ps.setString(4, mode);
            ps.executeUpdate();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static class RegisterHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (handleCors(exchange)) return;

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"success\":false,\"message\":\"Method not allowed\"}");
                return;
            }

            try {
                Map<String, String> body = parseJson(readBody(exchange));
                String name = safeTrim(body.get("name"));
                String email = safeTrim(body.get("email")).toLowerCase();
                String password = safeTrim(body.get("password"));

                if (name.isEmpty() || email.isEmpty() || password.isEmpty()) {
                    sendJson(exchange, 400, jsonMessage(false, "Please fill all fields."));
                    return;
                }

                if (userExists(email)) {
                    sendJson(exchange, 409, jsonMessage(false, "Email already registered."));
                    return;
                }

                createUser(name, email, password);
                sendJson(exchange, 200, "{\"success\":true,\"message\":\"Registration successful.\"}");
            } catch (Exception e) {
                e.printStackTrace();
                sendJson(exchange, 500, jsonMessage(false, "Registration failed."));
            }
        }
    }

    private static class LoginHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (handleCors(exchange)) return;

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"success\":false,\"message\":\"Method not allowed\"}");
                return;
            }

            try {
                String bodyText = readBody(exchange).trim();
                Map<String, String> body = bodyText.startsWith("{") ? parseJson(bodyText) : parseFormBody(bodyText);

                String email = safeTrim(body.get("email")).toLowerCase();
                String password = safeTrim(body.get("password"));

                if (validateUser(email, password)) {
                    String response = "{\"success\":true,\"message\":\"Login successful.\",\"name\":\""
                            + escapeJson(email.split("@")[0]) + "\",\"email\":\"" + escapeJson(email) + "\"}";
                    sendJson(exchange, 200, response);
                } else {
                    sendJson(exchange, 401, jsonMessage(false, "Invalid email or password."));
                }
            } catch (Exception e) {
                e.printStackTrace();
                sendJson(exchange, 500, jsonMessage(false, "Login failed."));
            }
        }
    }

    private static class ChatHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (handleCors(exchange)) return;

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"success\":false,\"message\":\"Method not allowed\"}");
                return;
            }

            try {
                Map<String, String> body = parseJson(readBody(exchange));
                String message = safeTrim(body.get("message"));
                String email = safeTrim(body.get("email")).toLowerCase();
                String mode = safeTrim(body.get("mode")).toLowerCase();

                if (message.isEmpty()) {
                    sendJson(exchange, 400, jsonMessage(false, "Message cannot be empty."));
                    return;
                }

                String reply = "ai".equals(mode) ? getAiReply(message) : getPredefinedReply(message);
                saveChat(email.isEmpty() ? "guest" : email, message, reply, mode.isEmpty() ? "predefined" : mode);

                String response = "{\"success\":true,\"reply\":\"" + escapeJson(reply) + "\",\"time\":\""
                        + escapeJson(currentTime()) + "\"}";
                sendJson(exchange, 200, response);
            } catch (Exception e) {
                e.printStackTrace();
                sendJson(exchange, 500, jsonMessage(false, "Chat request failed."));
            }
        }
    }

    private static class HistoryHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (handleCors(exchange)) return;

            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"success\":false,\"message\":\"Method not allowed\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            String email = "";

            if (query != null && query.startsWith("email=")) {
                email = URLDecoder.decode(query.substring(6), StandardCharsets.UTF_8);
            }

            if (email.isBlank()) {
                sendJson(exchange, 400, "{\"success\":false,\"message\":\"Email required\"}");
                return;
            }

            StringBuilder json = new StringBuilder();
            json.append("{\"success\":true,\"items\":[");

            String sql = "SELECT message, reply, mode, created_at FROM chat_messages WHERE user_email=? ORDER BY id DESC LIMIT 20";
            try (PreparedStatement ps = connection.prepareStatement(sql)) {
                ps.setString(1, email);
                try (ResultSet rs = ps.executeQuery()) {
                    boolean first = true;
                    while (rs.next()) {
                        if (!first) {
                            json.append(",");
                        }
                        first = false;

                        json.append("{")
                                .append("\"message\":\"").append(escapeJson(rs.getString("message"))).append("\",")
                                .append("\"reply\":\"").append(escapeJson(rs.getString("reply"))).append("\",")
                                .append("\"mode\":\"").append(escapeJson(rs.getString("mode"))).append("\",")
                                .append("\"time\":\"").append(escapeJson(String.valueOf(rs.getTimestamp("created_at")))).append("\"")
                                .append("}");
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
                sendJson(exchange, 500, "{\"success\":false,\"message\":\"History load failed\"}");
                return;
            }

            json.append("]}");
            sendJson(exchange, 200, json.toString());
        }
    }

    private static class StaticFileHandler implements HttpHandler {
        private final String filePath;
        private final String contentType;

        private StaticFileHandler(String filePath, String contentType) {
            this.filePath = filePath;
            this.contentType = contentType;
        }

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                exchange.close();
                return;
            }

            Path path = Path.of(filePath);
            if (!Files.exists(path)) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }

            byte[] content = Files.readAllBytes(path);
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(200, content.length);
            try (OutputStream outputStream = exchange.getResponseBody()) {
                outputStream.write(content);
            }
        }
    }

    private static boolean handleCors(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().add("Access-Control-Allow-Origin", "*");
        exchange.getResponseHeaders().add("Access-Control-Allow-Headers", "Content-Type");
        exchange.getResponseHeaders().add("Access-Control-Allow-Methods", "GET, POST, OPTIONS");

        if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return true;
        }
        return false;
    }

    private static String getPredefinedReply(String message) {
        String msg = message.toLowerCase();

        if (msg.contains("hello") || msg.contains("hi") || msg.contains("namaste")) {
            return "Hello! Main aapka chatbot hoon. Aap project, backend, database, cloud, ya AI ke baare me pooch sakte hain.";
        }
        if (msg.contains("java")) return "Java backend login, APIs, database connection aur chat processing handle karta hai.";
        if (msg.contains("mysql") || msg.contains("database")) return "MySQL users aur chat history ko store karta hai.";
        if (msg.contains("aws")) return "AWS ko deployment, cloud hosting, storage, ya scalable backend architecture ke liye explain kiya ja sakta hai.";
        if (msg.contains("project")) return "Ye authenticated full stack chatbot project hai jisme UI, backend, database aur AI integration included hai.";
        if (msg.contains("bye")) return "Bye! Aap dubara kabhi bhi chat continue kar sakte hain.";

        return "Rules mode me is question ka fixed answer available nahi hai. AI mode on karke smart response le sakte hain.";
    }

    private static String getAiReply(String message) {
        String apiKey = getEnvOrDefault("HF_TOKEN", DEFAULT_HF_TOKEN);
        String model = getEnvOrDefault("HF_MODEL", DEFAULT_HF_MODEL);

        if (apiKey == null || apiKey.isBlank()) {
            return "AI token configured nahi hai.";
        }

        try {
            String payload = """
                    {
                      "model": "%s",
                      "messages": [
                        {
                          "role": "system",
                          "content": "You are a helpful assistant for a full stack chatbot project built with Java, MySQL, AWS concepts, and a web UI. Keep answers short, clear, and student-friendly."
                        },
                        {
                          "role": "user",
                          "content": "%s"
                        }
                      ],
                      "max_tokens": 300
                    }
                    """.formatted(escapeJson(model), escapeJson(message));

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://router.huggingface.co/v1/chat/completions"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                String outputText = extractHuggingFaceReply(response.body());
                if (!outputText.isBlank()) {
                    return outputText;
                }
                return "AI response mila, lekin readable text extract nahi ho paya.";
            }

            return "Hugging Face AI API error: HTTP " + response.statusCode() + ". Details: " + response.body();
        } catch (Exception e) {
            e.printStackTrace();
            return "Hugging Face AI API call fail ho gayi: " + e.getMessage();
        }
    }

    private static String extractHuggingFaceReply(String json) {
        Matcher matcher = Pattern.compile(
                "\"choices\"\\s*:\\s*\\[.*?\"message\"\\s*:\\s*\\{.*?\"content\"\\s*:\\s*\"(.*?)\"",
                Pattern.DOTALL
        ).matcher(json);
        if (matcher.find()) {
            return unescapeJson(matcher.group(1));
        }
        return "";
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        try (InputStream inputStream = exchange.getRequestBody()) {
            return new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void sendJson(HttpExchange exchange, int statusCode, String responseBody) throws IOException {
        byte[] response = responseBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(statusCode, response.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(response);
        }
    }

    private static Map<String, String> parseJson(String json) {
        Map<String, String> values = new HashMap<>();
        values.put("name", matchJsonField(json, "name"));
        values.put("email", matchJsonField(json, "email"));
        values.put("password", matchJsonField(json, "password"));
        values.put("message", matchJsonField(json, "message"));
        values.put("mode", matchJsonField(json, "mode"));
        return values;
    }

    private static String matchJsonField(String json, String field) {
        Pattern pattern = Pattern.compile(
                JSON_FIELD_PATTERN_TEMPLATE.pattern().formatted(Pattern.quote(field)),
                Pattern.DOTALL
        );
        Matcher matcher = pattern.matcher(json);
        if (matcher.find()) {
            return unescapeJson(matcher.group(1));
        }
        return "";
    }

    private static Map<String, String> parseFormBody(String body) {
        Map<String, String> values = new HashMap<>();
        for (String pair : body.split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2) {
                values.put(
                        URLDecoder.decode(parts[0], StandardCharsets.UTF_8),
                        URLDecoder.decode(parts[1], StandardCharsets.UTF_8)
                );
            }
        }
        return values;
    }

    private static String jsonMessage(boolean success, String message) {
        return "{\"success\":" + success + ",\"message\":\"" + escapeJson(message) + "\"}";
    }

    private static String safeTrim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String currentTime() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
    }

    private static String escapeJson(String input) {
        return input
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }

    private static String unescapeJson(String input) {
        return input
                .replace("\\n", "\n")
                .replace("\\r", "\r")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }

    private static String sha256(String input) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder();
        for (byte b : hash) {
            builder.append(String.format("%02x", b));
        }
        return builder.toString();
    }

    private static String getEnvOrDefault(String key, String defaultValue) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? defaultValue : value;
    }
}
