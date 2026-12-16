package com.careflow;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

@Configuration
class SecurityConfig {
    @Bean
    SecurityFilterChain security(HttpSecurity http, @Value("${careflow.ops.metrics-token:}") String metricsToken) throws Exception {
        byte[] expectedAuthorization = ("Bearer " + metricsToken).getBytes(StandardCharsets.UTF_8);
        return http.authorizeHttpRequests(requests -> requests
                        .requestMatchers("/api/v1/**", "/actuator/health", "/actuator/health/liveness",
                                "/actuator/health/readiness", "/actuator/health/worker", "/error").permitAll()
                        .requestMatchers("/actuator/metrics", "/actuator/metrics/**").access((auth, context) -> {
                            String header = context.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
                            return new AuthorizationDecision(metricsToken.length() >= 32 && header != null
                                    && MessageDigest.isEqual(expectedAuthorization, header.getBytes(StandardCharsets.UTF_8)));
                        })
                        .anyRequest().denyAll())
                .csrf(csrf -> csrf.csrfTokenRepository(new HttpSessionCsrfTokenRepository()))
                .exceptionHandling(errors -> errors.accessDeniedHandler((request, response, exception) -> {
                    response.setStatus(403);
                    response.setContentType("application/problem+json");
                    response.getWriter().write("{\"status\":403,\"detail\":\"Request forbidden\"}");
                }))
                .build();
    }
}
