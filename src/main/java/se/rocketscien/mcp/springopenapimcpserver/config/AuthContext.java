package se.rocketscien.mcp.springopenapimcpserver.config;

import java.util.Set;

/**
 * The caller resolved from the bearer token: the raw token and the servers it may use.
 */
public record AuthContext(String token, Set<String> servers) {

    public static final ScopedValue<AuthContext> CURRENT = ScopedValue.newInstance();
}
