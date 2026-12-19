package se.rocketscien.mcp.springopenapimcpserver.config;

import java.util.List;

import org.springframework.ai.mcp.modern.McpTransportContexts;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.function.ServerRequest;

import io.modelcontextprotocol.server.McpTransportContextExtractor;

/**
 * The McpTransportContext is empty by default: this extractor copies the Authorization
 * header of the incoming MCP request into it, so the tool repository can see it.
 */
@Configuration
public class HeaderExtractorConfig {

    @Bean
    McpTransportContextExtractor<ServerRequest> headerExtractor() {
        return request -> McpTransportContexts.fromHeaders(
                List.of(HttpHeaders.AUTHORIZATION),
                request.headers().asHttpHeaders()::get);
    }
}
