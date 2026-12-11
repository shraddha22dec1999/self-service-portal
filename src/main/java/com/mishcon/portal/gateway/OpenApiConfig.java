package com.mishcon.portal.gateway;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI description of the BFF's own endpoints (the screen-shaped aggregates and /me). The
 * services' documents are served next to it under /docs/{service}; see springdoc.swagger-ui.urls.
 */
@Configuration
class OpenApiConfig {

    @Bean
    OpenAPI bffOpenApi() {
        return new OpenAPI()
                .info(new Info().title("self-service-portal BFF").version("v1")
                        .description("The only entry point of the portal. Screen-shaped aggregates for the UI; "
                                + "pick a service in the list above for its own endpoints, which are proxied "
                                + "unchanged. Local mode has no SSO: send X-User to say who you are."))
                .addServersItem(new Server().url("/").description("BFF"));
    }

    /**
     * The BFF reads the caller from X-User (local mode) or the SSO token, not from a declared
     * parameter, so springdoc cannot see it. Add it to every operation so "Try it out" works.
     */
    @Bean
    OpenApiCustomizer xUserHeader() {
        return api -> api.getPaths().values().forEach(path -> path.readOperations().forEach(op ->
                op.addParametersItem(new HeaderParameter().name("X-User").required(false)
                        .description("Who you are (local mode only, for example shraddha or super_admin_1)")
                        .schema(new StringSchema()))));
    }
}
