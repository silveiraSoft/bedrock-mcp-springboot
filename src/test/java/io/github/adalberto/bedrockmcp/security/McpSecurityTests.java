package io.github.adalberto.bedrockmcp.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

/**
 * Security as configured for AWS: JWT required, /mcp needs a scope, and MCP clients can discover the authorization
 * server (RFC 9728). No identity provider is contacted: requests without a token are rejected before any decoding.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.cache.type=simple",
        "management.health.redis.enabled=false",
        "app.aws.credentials-mode=FLOCI",
        "app.guardrail.mode=LOCAL",
        "app.security.enabled=true",
        "spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost:9/jwks",
        "app.security.mcp-required-scope=bedrock-mcp/tools.read",
        "app.security.resource-url=https://mcp.example.com/mcp",
        "app.security.authorization-servers=https://auth.example.com"
})
class McpSecurityTests {

    @Value("${local.server.port}")
    int port;

    private ResponseEntity<String> call(String method, String path) {
        RestClient client = RestClient.create("http://localhost:" + port);
        RestClient.RequestHeadersSpec<?> spec = "POST".equals(method)
                ? client.post().uri(path).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"params\":{}}")
                : client.get().uri(path);
        return spec.retrieve().onStatus(HttpStatusCode::isError, (req, res) -> { }).toEntity(String.class);
    }

    @Test
    void mcpWithoutTokenIsRejectedWithDiscoveryHint() {
        ResponseEntity<String> response = call("POST", "/mcp");
        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE))
                .isEqualTo("Bearer resource_metadata=\"https://mcp.example.com/.well-known/oauth-protected-resource/mcp\"");
    }

    @Test
    void restApiWithoutTokenIsRejected() {
        assertThat(call("GET", "/api/v1/products").getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void protectedResourceMetadataIsPublic() {
        ResponseEntity<String> response = call("GET", "/.well-known/oauth-protected-resource/mcp");
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody())
                .contains("\"resource\":\"https://mcp.example.com/mcp\"")
                .contains("https://auth.example.com")
                .contains("bedrock-mcp/tools.read");
    }

    @Test
    void healthStaysPublic() {
        assertThat(call("GET", "/actuator/health").getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void metadataUrlFollowsRfc9728() {
        assertThat(ProtectedResourceMetadata.metadataUrl("https://h.example.com/mcp"))
                .isEqualTo("https://h.example.com/.well-known/oauth-protected-resource/mcp");
        assertThat(ProtectedResourceMetadata.metadataUrl("https://h.example.com"))
                .isEqualTo("https://h.example.com/.well-known/oauth-protected-resource");
    }
}
