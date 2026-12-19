package se.rocketscien.mcp.springopenapimcpserver.spec;

import static se.rocketscien.mcp.springopenapimcpserver.spec.SchemaResolver.asList;
import static se.rocketscien.mcp.springopenapimcpserver.spec.SchemaResolver.asMap;
import static se.rocketscien.mcp.springopenapimcpserver.spec.SchemaResolver.asStringList;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import se.rocketscien.mcp.springopenapimcpserver.config.OpenApiProperties;
import se.rocketscien.mcp.springopenapimcpserver.config.OpenApiProperties.ServerConfig;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads every configured OpenAPI document and turns its operations into tool definitions.
 * A broken document fails the startup: a server with half its tools silently missing is worse.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OpenApiSpecLoader {

    private static final Set<String> METHODS = Set.of("get", "post", "put", "patch", "delete", "head", "options");
    private static final int MAX_TOOL_NAME = 64;

    private final OpenApiProperties properties;
    private final ResourceLoader resourceLoader;
    private final ObjectMapper objectMapper;
    private final SchemaResolver schemaResolver;

    private volatile List<OperationDefinition> cache;

    public List<OperationDefinition> operations() {
        var local = cache;
        if (local == null) {
            synchronized (this) {
                if (cache == null) {
                    cache = load();
                }
                local = cache;
            }
        }
        return local;
    }

    private List<OperationDefinition> load() {
        List<OperationDefinition> all = new ArrayList<>();
        for (ServerConfig server : properties.servers()) {
            all.addAll(loadServer(server));
        }
        log.info("Loaded {} MCP operations from {} OpenAPI servers", all.size(), properties.servers().size());
        return List.copyOf(all);
    }

    private List<OperationDefinition> loadServer(ServerConfig server) {
        Map<String, Object> root = read(server.spec());
        Map<String, Object> paths = asMap(root.get("paths"));

        List<OperationDefinition> operations = new ArrayList<>();
        Set<String> toolNames = new HashSet<>();

        for (var pathEntry : paths.entrySet()) {
            String path = pathEntry.getKey();
            Map<String, Object> pathItem = asMap(schemaResolver.resolve(pathEntry.getValue(), root));
            List<Object> pathParameters = asList(pathItem.get("parameters"));

            for (var operationEntry : pathItem.entrySet()) {
                String method = operationEntry.getKey().toLowerCase();
                if (!METHODS.contains(method)) {
                    continue;
                }

                Map<String, Object> operation = asMap(operationEntry.getValue());
                if (!included(server, path, operation)) {
                    continue;
                }

                var definition = toDefinition(server, path, method, operation, pathParameters, root, toolNames);
                operations.add(definition);
            }
        }
        return operations;
    }

    @SneakyThrows
    private Map<String, Object> read(String location) {
        try (InputStream in = resourceLoader.getResource(location).getInputStream()) {
            return objectMapper.readValue(in, new TypeReference<Map<String, Object>>() {});
        }
    }

    private boolean included(ServerConfig server, String path, Map<String, Object> operation) {
        if (!server.includePaths().isEmpty()
                && server.includePaths().stream().noneMatch(path::startsWith)) {
            return false;
        }
        if (!server.includeTags().isEmpty()) {
            List<String> tags = asStringList(operation.get("tags"));
            return tags.stream().anyMatch(server.includeTags()::contains);
        }
        return true;
    }

    private OperationDefinition toDefinition(
            ServerConfig server,
            String path,
            String method,
            Map<String, Object> operation,
            List<Object> pathParameters,
            Map<String, Object> root,
            Set<String> usedToolNames) {

        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> required = new ArrayList<>();
        Set<String> pathParams = new LinkedHashSet<>();
        Set<String> queryParams = new LinkedHashSet<>();
        Set<String> headerParams = new LinkedHashSet<>();

        List<Object> parameters = new ArrayList<>(pathParameters);
        parameters.addAll(asList(operation.get("parameters")));

        for (Object parameterRaw : parameters) {
            Map<String, Object> parameter = schemaResolver.flatten(asMap(schemaResolver.resolve(parameterRaw, root)));
            String name = (String) parameter.get("name");
            String in = (String) parameter.get("in");
            if (name == null || in == null || in.equals("cookie")) {
                continue;
            }

            Map<String, Object> schema = schemaResolver.flatten(asMap(parameter.get("schema")));
            properties.put(name, schema.isEmpty() ? Map.of("type", "string") : schema);

            if (Boolean.TRUE.equals(parameter.get("required")) || in.equals("path")) {
                required.add(name);
            }

            switch (in) {
                case "path" -> pathParams.add(name);
                case "query" -> queryParams.add(name);
                case "header" -> headerParams.add(name);
                default -> log.debug("Ignoring parameter '{}' in unsupported location '{}'", name, in);
            }
        }

        Set<String> bodyProperties = new LinkedHashSet<>();
        boolean hasRequestBody = false;

        Map<String, Object> requestBody = asMap(schemaResolver.resolve(operation.get("requestBody"), root));
        Map<String, Object> jsonContent = asMap(asMap(requestBody.get("content")).get("application/json"));
        if (jsonContent.get("schema") != null) {
            hasRequestBody = true;
            Map<String, Object> bodySchema = schemaResolver.flatten(asMap(jsonContent.get("schema")));
            Map<String, Object> bodyProps = asMap(bodySchema.get("properties"));

            properties.putAll(bodyProps);
            bodyProperties.addAll(bodyProps.keySet());
            required.addAll(asStringList(bodySchema.get("required")));
        }

        Map<String, Object> inputSchema = new LinkedHashMap<>();
        inputSchema.put("type", "object");
        inputSchema.put("properties", properties);
        if (!required.isEmpty()) {
            inputSchema.put("required", required.stream().distinct().toList());
        }

        String operationId = (String) operation.get("operationId");
        String toolName = uniqueToolName(server.name(), operationId != null ? operationId : method + "_" + path, usedToolNames);

        return new OperationDefinition(
                server.name(),
                toolName,
                method,
                path,
                (String) operation.get("summary"),
                (String) operation.get("description"),
                inputSchema,
                Set.copyOf(pathParams),
                Set.copyOf(queryParams),
                Set.copyOf(headerParams),
                Set.copyOf(bodyProperties),
                hasRequestBody);
    }

    private static String uniqueToolName(String serverName, String raw, Set<String> used) {
        String base = (serverName + "_" + raw).replaceAll("[^A-Za-z0-9_-]+", "_");
        if (base.length() > MAX_TOOL_NAME) {
            base = base.substring(0, MAX_TOOL_NAME);
        }
        String name = base;
        int suffix = 2;
        while (!used.add(name)) {
            String suffixText = "_" + suffix++;
            name = base.substring(0, Math.min(base.length(), MAX_TOOL_NAME - suffixText.length())) + suffixText;
        }
        return name;
    }
}
