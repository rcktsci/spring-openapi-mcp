package se.rocketscien.mcp.springopenapimcpserver.downstream;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringJoiner;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import se.rocketscien.mcp.springopenapimcpserver.config.OpenApiProperties;
import se.rocketscien.mcp.springopenapimcpserver.spec.OperationDefinition;
import tools.jackson.databind.ObjectMapper;

/**
 * Performs the REST call described by an operation. The target URL is always the configured
 * base-url plus the spec's path template - nothing from the caller can redirect it.
 */
@Component
@RequiredArgsConstructor
public class DownstreamCaller {

    private static final String AUTHORIZATION = "Authorization";

    private final OpenApiProperties properties;
    private final ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public Result call(
            OperationDefinition operation,
            String baseUrl,
            Map<String, String> staticHeaders,
            Map<String, Object> arguments,
            String authorization) throws Exception {

        String path = operation.path();
        StringJoiner query = new StringJoiner("&");
        Map<String, String> headers = new LinkedHashMap<>(staticHeaders);
        Map<String, Object> body = new LinkedHashMap<>();

        if (authorization != null) {
            headers.put(AUTHORIZATION, authorization);
        }

        for (var entry : arguments.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue() == null ? null : String.valueOf(entry.getValue());
            String placeholder = "{" + name + "}";

            if (path.contains(placeholder)) {
                path = path.replace(placeholder, encode(value));
            } else if (operation.queryParams().contains(name)) {
                query.add(encode(name) + "=" + encode(value));
            } else if (operation.headerParams().contains(name)) {
                headers.put(name, value);
            } else if (operation.hasRequestBody()) {
                body.put(name, entry.getValue());
            } else {
                query.add(encode(name) + "=" + encode(value));
            }
        }

        String queryString = query.length() > 0 ? "?" + query : "";
        String normalizedBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        URI uri = URI.create(normalizedBase + path + queryString);

        String method = operation.method().toUpperCase();
        HttpRequest.BodyPublisher publisher = HttpRequest.BodyPublishers.noBody();

        if (!body.isEmpty() && !method.equals("GET") && !method.equals("HEAD")) {
            publisher = HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body));
            headers.putIfAbsent("Content-Type", "application/json");
        }

        var builder = HttpRequest.newBuilder(uri)
                .timeout(properties.requestTimeout())
                .method(method, publisher);

        headers.forEach(builder::header);

        HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        return new Result(response.statusCode(), truncate(response.body()));
    }

    private String truncate(String body) {
        int max = properties.maxResponseChars();
        if (body == null || body.length() <= max) {
            return body;
        }
        return body.substring(0, max) + "\n... [truncated " + (body.length() - max) + " chars]";
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    public record Result(int status, String body) {
    }
}
