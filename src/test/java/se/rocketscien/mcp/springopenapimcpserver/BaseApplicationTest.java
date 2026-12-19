package se.rocketscien.mcp.springopenapimcpserver;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import lombok.SneakyThrows;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class BaseApplicationTest {

    protected static final String TOKEN_A = "token-a";
    protected static final String TOKEN_B = "token-b";

    /** Downstream path -> "method | authorization | x-client | query | body" of the last request. */
    protected static final Map<String, String> DOWNSTREAM_CALLS = new ConcurrentHashMap<>();

    private static final HttpServer STUB = startStub();

    static {
        if (Files.exists(Path.of("config.yml"))) {
            throw new IllegalStateException(
                    "config.yml exists in the test working directory; tests use src/test/resources/application.yml and refuse to run against a local config.yml");
        }
    }

    @DynamicPropertySource
    static void stubPort(DynamicPropertyRegistry registry) {
        registry.add("stub.port", () -> STUB.getAddress().getPort());
    }

    private static HttpServer startStub() {
        try {
            var server = HttpServer.create(new InetSocketAddress(0), 0);
            server.createContext("/", BaseApplicationTest::handle);
            server.start();
            return server;
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        var uri = exchange.getRequestURI();
        var path = uri.getPath();
        var method = exchange.getRequestMethod();
        var headers = exchange.getRequestHeaders();
        var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);

        DOWNSTREAM_CALLS.put(path, "%s | %s | %s | %s | %s".formatted(
                method,
                headers.getFirst("Authorization"),
                headers.getFirst("X-Client"),
                uri.getQuery(),
                body));

        String responseBody;
        int status;

        if (path.equals("/pet/findByStatus")) {
            status = 200;
            responseBody = "[{\"id\":1,\"name\":\"rex\"}]";
        } else if (path.equals("/pet/999")) {
            status = 404;
            responseBody = "{\"error\":\"pet not found\"}";
        } else if (path.startsWith("/pet/")) {
            status = 200;
            responseBody = "{\"id\":42,\"name\":\"tom\"}";
        } else if (path.equals("/pet") && method.equals("POST")) {
            status = 201;
            responseBody = "{\"id\":43,\"name\":\"created\"}";
        } else {
            status = 404;
            responseBody = "{\"error\":\"not found\"}";
        }

        var bytes = responseBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @LocalServerPort
    protected int localServerPort;

    protected final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    protected String mcpUrl() {
        return "http://localhost:" + localServerPort + "/mcp";
    }

    @SneakyThrows
    protected HttpResponse<String> post(String token, String body) {
        var builder = HttpRequest.newBuilder()
                .uri(URI.create(mcpUrl()))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body));

        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }

        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    protected String rpc(String token, String method, String paramsJson) {
        return rpc(token, method, paramsJson, Map.of());
    }

    protected String rpc(String token, String method, String paramsJson, Map<String, String> extraHeaders) {
        var meta = """
                "_meta": {
                  "io.modelcontextprotocol/protocolVersion": "2026-07-28",
                  "io.modelcontextprotocol/clientCapabilities": {},
                  "io.modelcontextprotocol/clientInfo": {"name": "e2e-test", "version": "0.0.1"}
                }
                """;

        String params;
        if (paramsJson == null || paramsJson.isBlank() || paramsJson.equals("{}")) {
            params = "{" + meta + "}";
        } else {
            params = paramsJson.substring(0, paramsJson.lastIndexOf('}')) + ", " + meta + "}";
        }

        var body = """
                {"jsonrpc": "2.0", "id": 1, "method": "%s", "params": %s}
                """.formatted(method, params);

        var headers = new HashMap<>(extraHeaders);
        headers.put("Mcp-Method", method);
        headers.put("MCP-Protocol-Version", "2026-07-28");

        var request = HttpRequest.newBuilder()
                .uri(URI.create(mcpUrl()))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body));

        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        headers.forEach(request::header);

        try {
            return extractDataPayload(httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString()).body());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    protected String listTools(String token) {
        return rpc(token, "tools/list", "{}");
    }

    protected String callTool(String token, String name, String argumentsJson) {
        return rpc(token, "tools/call", """
                {"name": "%s", "arguments": %s}
                """.formatted(name, argumentsJson), Map.of("Mcp-Name", name));
    }

    protected String extractDataPayload(String body) {
        return body.lines()
                .filter(line -> line.startsWith("data:"))
                .findFirst()
                .map(line -> line.substring(5).trim())
                .orElse(body);
    }
}
