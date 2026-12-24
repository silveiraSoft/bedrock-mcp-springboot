package io.github.adalberto.bedrockmcp.config;

import io.github.adalberto.bedrockmcp.security.ProtectedResourceMetadata;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.util.StringUtils;

/**
 * Defence in depth:
 * <ol>
 *   <li>AWS WAF + API Gateway Cognito authorizer (or AgentCore Gateway for MCP) reject anonymous/abusive traffic at
 *       the edge.</li>
 *   <li>This app validates the same JWT again ({@code app.security.enabled=true} in aws/qa/prod), because the ALB is
 *       reachable from inside the VPC and the MCP endpoint must never be anonymous.</li>
 *   <li>Optionally {@code /mcp} requires a dedicated scope ({@code app.security.mcp-required-scope}), e.g. the scope
 *       of the client-credentials token Amazon Bedrock AgentCore Gateway uses to call this MCP server.</li>
 *   <li>Optionally the app publishes RFC 9728 protected resource metadata ({@code app.security.resource-url}) so MCP
 *       clients can discover the authorization server from the 401 response.</li>
 * </ol>
 * Local development runs with security disabled for convenience.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AppProperties props) throws Exception {
        AppProperties.Security security = props.security();
        boolean enabled = security.enabled();
        String mcpScope = security.mcpRequiredScope();
        http
            .csrf(csrf -> csrf.disable()) // stateless JSON API, no cookies
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> {
                auth.requestMatchers("/actuator/health/**", "/actuator/info").permitAll();
                // API documentation (springdoc). Disabled in PROD by configuration, so these paths return 404 there.
                auth.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                // RFC 9728 metadata must be readable without a token (served only when resource-url is set).
                auth.requestMatchers(ProtectedResourceMetadata.WELL_KNOWN, ProtectedResourceMetadata.WELL_KNOWN + "/**")
                        .permitAll();
                if (enabled) {
                    if (StringUtils.hasText(mcpScope)) {
                        auth.requestMatchers("/mcp", "/mcp/**").hasAuthority("SCOPE_" + mcpScope);
                    }
                    auth.anyRequest().authenticated();
                }
                else {
                    auth.anyRequest().permitAll();
                }
            });
        if (enabled) {
            http.oauth2ResourceServer(oauth -> {
                oauth.jwt(Customizer.withDefaults());
                if (StringUtils.hasText(security.resourceUrl())) {
                    oauth.authenticationEntryPoint(resourceMetadataEntryPoint(security.resourceUrl()));
                }
            });
        }
        return http.build();
    }

    /** 401 with {@code WWW-Authenticate: Bearer resource_metadata="..."} (RFC 9728 §5.1, MCP authorization). */
    static AuthenticationEntryPoint resourceMetadataEntryPoint(String resourceUrl) {
        String header = "Bearer resource_metadata=\"" + ProtectedResourceMetadata.metadataUrl(resourceUrl) + "\"";
        return (request, response, ex) -> {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, header);
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
        };
    }
}
