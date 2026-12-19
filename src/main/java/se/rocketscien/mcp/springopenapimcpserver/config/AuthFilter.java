package se.rocketscien.mcp.springopenapimcpserver.config;

import java.io.IOException;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ServletRequestPathUtils;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Guards the MCP endpoint: only a bearer token from {@code openapi.auth-tokens} gets through.
 */
@Component
@RequiredArgsConstructor
public class AuthFilter extends OncePerRequestFilter {

    private static final String MCP_PATH = "/mcp";

    private final OpenApiProperties properties;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        var context = authenticate(request);

        if (context == null) {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"error\":\"unauthorized\"}");
            return;
        }

        try {
            ScopedValue.where(AuthContext.CURRENT, context)
                    .call(() -> {
                        filterChain.doFilter(request, response);
                        return null;
                    });
        } catch (ServletException | IOException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    private AuthContext authenticate(HttpServletRequest request) {
        var header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || header.isBlank()) {
            return null;
        }

        var token = header.startsWith("Bearer ") ? header.substring(7).trim() : header.trim();
        if (token.isEmpty()) {
            return null;
        }

        var servers = properties.authTokens().get(token);
        if (servers == null) {
            return null;
        }

        return new AuthContext(token, Set.copyOf(servers));
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = routedPath(request);
        return !path.equals(MCP_PATH) && !path.startsWith(MCP_PATH + "/");
    }

    /**
     * The path as the {@code DispatcherServlet} routes it: percent-decoded, matrix parameters stripped and
     * without the context path. {@code getRequestURI()} must not be used here, it is the raw undecoded request
     * target, so {@code /m%63p/message} and {@code /mcp;x=1/message} would skip the filter while still reaching
     * the MCP endpoint.
     */
    private static String routedPath(HttpServletRequest request) {
        var path = ServletRequestPathUtils.parse(request).pathWithinApplication();

        var routed = new StringBuilder();
        for (PathContainer.Element element : path.elements()) {
            if (element instanceof PathContainer.PathSegment segment) {
                routed.append('/').append(segment.valueToMatch());
            }
        }
        return routed.isEmpty() ? "/" : routed.toString();
    }
}
