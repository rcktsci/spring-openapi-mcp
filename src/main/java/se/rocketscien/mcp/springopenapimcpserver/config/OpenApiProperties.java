package se.rocketscien.mcp.springopenapimcpserver.config;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "openapi")
public record OpenApiProperties(
        List<ServerConfig> servers,
        Map<String, List<String>> authTokens,
        @DefaultValue("30s") Duration requestTimeout,
        @DefaultValue("100000") int maxResponseChars
) {

    public OpenApiProperties {
        servers = servers == null ? List.of() : List.copyOf(servers);
        authTokens = authTokens == null ? Map.of() : Map.copyOf(authTokens);
    }

    public record ServerConfig(
            String name,
            String spec,
            String baseUrl,
            List<String> includeTags,
            List<String> includePaths,
            Map<String, String> staticHeaders
    ) {

        public ServerConfig {
            includeTags = includeTags == null ? List.of() : List.copyOf(includeTags);
            includePaths = includePaths == null ? List.of() : List.copyOf(includePaths);
            staticHeaders = staticHeaders == null ? Map.of() : Map.copyOf(staticHeaders);
        }
    }
}
