package se.rocketscien.mcp.springopenapimcpserver.spec;

import java.util.Map;
import java.util.Set;

/**
 * One OpenAPI operation exposed as an MCP tool.
 */
public record OperationDefinition(
        String serverName,
        String toolName,
        String method,
        String path,
        String summary,
        String description,
        Map<String, Object> inputSchema,
        Set<String> pathParams,
        Set<String> queryParams,
        Set<String> headerParams,
        Set<String> bodyProperties,
        boolean hasRequestBody
) {
}
