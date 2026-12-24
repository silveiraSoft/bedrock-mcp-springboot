package io.github.adalberto.bedrockmcp.security;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.adalberto.bedrockmcp.config.AppProperties;

import org.springframework.util.StringUtils;

/**
 * OAuth 2.0 Protected Resource Metadata (RFC 9728) for the MCP endpoint.
 *
 * <p>MCP clients that receive a 401 read {@code WWW-Authenticate: Bearer resource_metadata="..."}, fetch this document
 * and learn which authorization server issues tokens for the MCP resource. Enabled only when
 * {@code app.security.resource-url} is set.
 */
public final class ProtectedResourceMetadata {

    public static final String WELL_KNOWN = "/.well-known/oauth-protected-resource";

    private ProtectedResourceMetadata() {
    }

    /** Metadata URL for a resource: origin + /.well-known/oauth-protected-resource + resource path (RFC 9728 §3.1). */
    public static String metadataUrl(String resourceUrl) {
        URI uri = URI.create(resourceUrl);
        String path = uri.getPath() == null || "/".equals(uri.getPath()) ? "" : uri.getPath();
        String origin = uri.getScheme() + "://" + uri.getAuthority();
        return origin + WELL_KNOWN + path;
    }

    public static Map<String, Object> document(AppProperties.Security security) {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("resource", security.resourceUrl());
        doc.put("authorization_servers", security.authorizationServers());
        doc.put("bearer_methods_supported", List.of("header"));
        if (StringUtils.hasText(security.mcpRequiredScope())) {
            doc.put("scopes_supported", List.of(security.mcpRequiredScope()));
        }
        doc.put("resource_name", "bedrock-mcp-springboot MCP server");
        return doc;
    }
}
