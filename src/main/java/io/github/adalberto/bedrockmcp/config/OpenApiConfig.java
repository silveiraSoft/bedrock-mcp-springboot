package io.github.adalberto.bedrockmcp.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.ExternalDocumentation;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3 description served by springdoc at {@code /v3/api-docs} and rendered by Swagger UI at
 * {@code /swagger-ui.html}. The static contract in {@code docs/api/openapi.yaml} documents the same API plus the MCP
 * endpoint (which is JSON-RPC, not a REST controller, so it is not generated here).
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

    static final String BEARER = "bearer-jwt";

    @Bean
    OpenAPI bedrockMcpOpenApi(@Value("${spring.application.name}") String name,
            @Value("${spring.ai.mcp.server.version:0.1.0}") String version,
            AppProperties props) {
        OpenAPI api = new OpenAPI()
                .info(new Info()
                        .title(name)
                        .version(version)
                        .description("Natural-language gateway and MCP server over a Spring Boot REST API, powered by "
                                + "Amazon Bedrock and protected by Amazon Bedrock Guardrails. The MCP endpoint (POST /mcp) "
                                + "is documented in docs/api/openapi.yaml.")
                        .license(new License().name("Apache-2.0").url("https://www.apache.org/licenses/LICENSE-2.0")))
                .externalDocs(new ExternalDocumentation()
                        .description("README")
                        .url("https://github.com/silveiraSoft/bedrock-mcp-springboot#readme"))
                .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                        .description("Cognito access token. Not required with the local profiles.")));
        if (props.security().enabled()) {
            api.addSecurityItem(new SecurityRequirement().addList(BEARER));
        }
        return api;
    }
}
