# spring-openapi-mcp

MCP server that turns Swagger/OpenAPI specifications into MCP tools on the fly. Instead of writing
a dedicated MCP server for every internal microservice, point this server at the service's
`openapi.json`: every operation becomes a tool, and the caller's `Authorization` header is passed
through to the downstream service untouched.

## How it works

- Every configured OpenAPI document is parsed at startup: `paths` -> operations -> tools.
- Tool name: `<server name>_<operationId>` (sanitized, at most 64 chars, deduplicated).
- Tool input schema: JSON Schema built from path/query/header parameters and the
  `application/json` request body, with local `$ref`s inlined (recursive schemas are cut).
- The tool list is **per caller**: the bearer token from `openapi.auth-tokens` selects which
  servers - and therefore which tools - the caller can see and call. A hidden tool answers as if
  it did not exist (`Unknown tool`), not with a permission error.
- A tool call builds the URL strictly from the configured `base-url` plus the spec's path
  template, then forwards path/query/header parameters and the JSON body. Nothing the caller
  sends can redirect the request to another host.

## Protocol

MCP revision `2026-07-28` ("modern" server): stateless, POST only, no initialize handshake.
The endpoint is `/mcp`. The transport requires the `Mcp-Method`, `Mcp-Name` (for `tools/call`)
and `MCP-Protocol-Version` HTTP headers - MCP client SDKs set them automatically, so the client
must speak this revision (or a compatible transport).

## Configuration

`config.yml` next to the jar (imported via `spring.config.import`):

```yaml
openapi:
  request-timeout: 30s        # optional
  max-response-chars: 100000  # optional, longer downstream bodies are truncated
  servers:
    - name: orders-service
      spec: https://orders.example.com/v3/api-docs   # classpath:, file:, http(s):
      base-url: https://orders.example.com
      include-tags: []        # optional: only operations with one of these tags
      include-paths: []       # optional: only paths starting with one of these prefixes
      static-headers:         # optional: sent with every call to this server
        X-Request-Source: mcp
  auth-tokens:
    "<token-1>":              # bearer token the MCP client presents
      - orders-service
    "<token-2>":
      - orders-service
```

`auth-tokens` maps a bearer token to the servers it may use. Without a token, or with an unknown
one, `/mcp` answers `401`.

The `Authorization` header of the MCP request is forwarded to the downstream service as is, so
the same user token authenticates both hops (SSO). Static secrets for a service belong in
`static-headers` (or environment variables), never in the repository.

## Build and run

```bash
./mvnw clean package
java -jar target/spring-openapi-mcp-0.1.0.jar
```

Or with Docker:

```bash
docker run -d \
  -v ./config.yml:/application/config.yml:ro \
  -p 8080:8080 \
  ghcr.io/rcktsci/spring-openapi-mcp:latest
```

## Tests

End-to-end (black box): the application starts on a random port, a local HTTP stub plays the
downstream service, and the tests speak raw JSON-RPC over the MCP endpoint.

```bash
./mvnw test
```

Covered: per-token tool visibility, hidden tools answering `Unknown tool`, path/query/body
forwarding, `Authorization` and static header pass-through, downstream errors as tool errors,
`$ref` resolution with recursive schemas, and `401` for missing/unknown tokens.
