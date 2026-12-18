package com.mishcon.portal.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.userdetails.MapReactiveUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.server.SecurityWebFilterChain;

@Configuration
@EnableWebFluxSecurity
class SecurityConfig {

    /** Production: a valid SSO (OpenID Connect) token is required on every UI call. */
    @Bean
    @ConditionalOnProperty(name = "portal.auth.enabled", havingValue = "true")
    SecurityWebFilterChain secured(ServerHttpSecurity http) {
        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(a -> a
                        .pathMatchers("/actuator/health/**").permitAll()
                        // Service-to-service calls carry no user token. AccessFilter checks the
                        // shared internal token on these paths instead.
                        .pathMatchers("/internal/**", "/api/v1/catalogues/internal/**").permitAll()
                        .anyExchange().authenticated())
                .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()))
                .build();
    }

    @Bean
    @ConditionalOnProperty(name = "portal.access.basic.enabled", havingValue = "true")
    MapReactiveUserDetailsService demoUsers(
            @Value("${PORTAL_ACCESS_USERNAME:}") String username,
            @Value("${PORTAL_ACCESS_PASSWORD:}") String password) {
        if (username.isBlank() || password.isBlank()) {
            throw new IllegalStateException("PORTAL_ACCESS_USERNAME and PORTAL_ACCESS_PASSWORD must be set");
        }
        UserDetails demoUser = User.withUsername(username).password("{noop}" + password).roles("DEMO").build();
        return new MapReactiveUserDetailsService(demoUser);
    }

    @Bean
    @ConditionalOnProperty(name = "portal.access.basic.enabled", havingValue = "true")
    SecurityWebFilterChain demoProtected(ServerHttpSecurity http) {
        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(a -> a
                        .pathMatchers("/actuator/health/**").permitAll()
                        // Internal service calls are authenticated by AccessFilter's shared token.
                        .pathMatchers("/internal/**", "/api/v1/catalogues/internal/**").permitAll()
                        .anyExchange().authenticated())
                .httpBasic(Customizer.withDefaults())
                .build();
    }

    /** Local development only: no token check. */
    @Bean
    @ConditionalOnProperty(name = {"portal.auth.enabled", "portal.access.basic.enabled"},
            havingValue = "false", matchIfMissing = true)
    SecurityWebFilterChain open(ServerHttpSecurity http) {
        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
                .authorizeExchange(a -> a.anyExchange().permitAll())
                .build();
    }
}
