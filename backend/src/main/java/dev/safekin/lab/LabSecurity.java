package dev.safekin.lab;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class LabSecurity {
    @Bean
    SecurityFilterChain labChain(HttpSecurity http) {
        var localSession =
                (org.springframework.security.authorization.AuthorizationManager<
                                org.springframework.security.web.access.intercept
                                        .RequestAuthorizationContext>)
                        (auth, context) -> {
                            var session = context.getRequest().getSession(false);
                            return new org.springframework.security.authorization.AuthorizationDecision(
                                    session != null && session.getAttribute("sandbox") instanceof UUID);
                        };
        return http.addFilterBefore(
                        new LoopbackFilter(), org.springframework.security.web.csrf.CsrfFilter.class)
                .authorizeHttpRequests(rules ->
                        rules.requestMatchers(HttpMethod.GET, "/lab/v1/session")
                                .permitAll()
                                .requestMatchers(HttpMethod.POST, "/lab/v1/grants")
                                .access(localSession)
                                .requestMatchers(HttpMethod.GET, "/lab/v1/grants/*")
                                .access(localSession)
                                .requestMatchers(HttpMethod.DELETE, "/lab/v1/grants/*")
                                .access(localSession)
                                .anyRequest()
                                .denyAll())
                .exceptionHandling(errors ->
                        errors.accessDeniedHandler((req, res, ex) -> denied(res))
                                .authenticationEntryPoint((req, res, ex) -> denied(res)))
                .requestCache(cache -> cache.disable())
                .logout(logout -> logout.disable())
                .build();
    }

    private static void denied(HttpServletResponse res) throws IOException {
        res.setStatus(403);
        res.setContentType("application/problem+json");
        res.getWriter()
                .print(
                        "{\"type\":\"about:blank\",\"title\":\"Forbidden\",\"status\":403,"
                                + "\"code\":\"DENIED\",\"requestId\":\""
                                + UUID.randomUUID()
                                + "\"}");
    }
}
