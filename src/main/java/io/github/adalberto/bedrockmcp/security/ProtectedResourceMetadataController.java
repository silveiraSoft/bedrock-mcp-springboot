package io.github.adalberto.bedrockmcp.security;

import java.util.Map;

import io.github.adalberto.bedrockmcp.config.AppProperties;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves RFC 9728 metadata at the root and at the resource-specific path (e.g.
 * {@code /.well-known/oauth-protected-resource/mcp}). Returns 404 unless {@code app.security.resource-url} is set.
 */
@RestController
public class ProtectedResourceMetadataController {

    private final AppProperties props;

    public ProtectedResourceMetadataController(AppProperties props) {
        this.props = props;
    }

    @GetMapping(path = { ProtectedResourceMetadata.WELL_KNOWN, ProtectedResourceMetadata.WELL_KNOWN + "/**" },
            produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Map<String, Object>> metadata() {
        if (!StringUtils.hasText(props.security().resourceUrl())) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(ProtectedResourceMetadata.document(props.security()));
    }
}
