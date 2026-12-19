package se.rocketscien.mcp.springopenapimcpserver.tools;

import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.mcp.modern.McpTransportContexts;
import org.springframework.stereotype.Component;

import io.modelcontextprotocol.modern.McpSchema;
import io.modelcontextprotocol.modern.McpSchema.CacheScope;
import io.modelcontextprotocol.modern.server.McpRequestContext;
import io.modelcontextprotocol.modern.server.McpSyncResponse;
import io.modelcontextprotocol.modern.server.feature.McpSyncTool;
import io.modelcontextprotocol.modern.server.feature.McpSyncToolRepository;
import io.modelcontextprotocol.modern.server.feature.ToolsPage;
import se.rocketscien.mcp.springopenapimcpserver.config.OpenApiProperties;
import se.rocketscien.mcp.springopenapimcpserver.config.OpenApiProperties.ServerConfig;
import se.rocketscien.mcp.springopenapimcpserver.downstream.DownstreamCaller;
import se.rocketscien.mcp.springopenapimcpserver.spec.OpenApiSpecLoader;
import se.rocketscien.mcp.springopenapimcpserver.spec.OperationDefinition;

/**
 * The single source of truth for the tool primitive: every MCP request asks it what exists
 * and what to run. Both answers are scoped by the caller's bearer token, so two callers of
 * the same server see different tool lists.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CatalogToolRepository implements McpSyncToolRepository {

    private static final String AUTHORIZATION = "Authorization";

    private final OpenApiSpecLoader specLoader;
    private final OpenApiProperties properties;
    private final DownstreamCaller downstreamCaller;

    @Override
    public ToolsPage list(McpRequestContext ctx, String cursor) {
        List<String> servers = allowedServers(ctx);

        List<McpSchema.Tool> tools = specLoader.operations().stream()
                .filter(operation -> servers.contains(operation.serverName()))
                .map(CatalogToolRepository::definition)
                .toList();

        return new ToolsPage(tools, null, null, CacheScope.PRIVATE);
    }

    @Override
    public McpSyncTool find(McpRequestContext ctx, String name) {
        List<String> servers = allowedServers(ctx);

        return specLoader.operations().stream()
                .filter(operation -> operation.toolName().equals(name) && servers.contains(operation.serverName()))
                .findFirst()
                .map(operation -> McpSyncTool.of(
                        definition(operation),
                        (context, request) -> handle(operation, context, request)))
                .orElse(null);
    }

    private List<String> allowedServers(McpRequestContext ctx) {
        String authorization = McpTransportContexts.header(ctx, AUTHORIZATION);
        if (authorization == null) {
            return List.of();
        }
        String token = authorization.replaceFirst("(?i)^bearer\\s+", "").trim();
        return properties.authTokens().getOrDefault(token, List.of());
    }

    private static McpSchema.Tool definition(OperationDefinition operation) {
        String description = operation.summary() != null
                ? operation.summary()
                : operation.method().toUpperCase() + " " + operation.path();

        if (operation.description() != null && !operation.description().isBlank()) {
            description = description + "\n\n" + operation.description();
        }

        return McpSchema.Tool.builder(operation.toolName(), operation.inputSchema())
                .description(description)
                .build();
    }

    private McpSyncResponse<McpSchema.CallToolOutcome> handle(
            OperationDefinition operation, McpRequestContext ctx, McpSchema.CallToolRequest request) {
        String authorization = McpTransportContexts.header(ctx, AUTHORIZATION);
        ServerConfig server = serverConfig(operation.serverName());

        try {
            var result = downstreamCaller.call(
                    operation, server.baseUrl(), server.staticHeaders(), request.arguments(), authorization);

            var content = McpSchema.TextContent.builder(String.valueOf(result.body())).build();
            var outcome = McpSchema.CallToolResult.builder()
                    .addContent(content)
                    .isError(result.status() >= 400)
                    .build();
            return McpSyncResponse.result(outcome);
        } catch (Exception e) {
            log.warn("Downstream call failed for tool {}: {}", operation.toolName(), e.toString());
            var content = McpSchema.TextContent.builder("error: " + e.getMessage()).build();
            var outcome = McpSchema.CallToolResult.builder()
                    .addContent(content)
                    .isError(true)
                    .build();
            return McpSyncResponse.result(outcome);
        }
    }

    private ServerConfig serverConfig(String name) {
        return properties.servers().stream()
                .filter(server -> server.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Unknown server: " + name));
    }
}
