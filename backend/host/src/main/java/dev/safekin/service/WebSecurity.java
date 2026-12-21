package dev.safekin.service;

import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.header.HeaderWriterFilter;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

@Configuration(proxyBeanMethods = false)
class WebSecurity {
    private final Deployment deployment;
    private final String issuer;
    private final String web;
    private final Clock clock;
    private static final AuthenticationEntryPoint SIGN_IN = (r, s, ex) -> Failure.unauthorized().write(r, s);
    private static final AccessDeniedHandler DENIED = (r, s, ex) -> Failure.denied().write(r, s);

    // The binder applies the same relaxed names as the server itself, so a weakened setting cannot hide
    // behind an alternative spelling.
    WebSecurity(Environment settings, Clock clock) {
        var binder = Binder.get(settings);
        this.deployment = Deployment.of(name -> binder.bind(name, String.class).orElse(null));
        this.issuer = deployment.issuer();
        this.web = deployment.web();
        this.clock = clock;
    }

    @Bean
    WebSecurityCustomizer rejected() {
        // Without the gateway secret a rejected URL looks like any other unknown path.
        return w ->
                w.requestRejectedHandler((q, s, e) ->
                        (deployment.admits(q) ? Failure.malformed() : Failure.concealed()).write(q, s));
    }

    @Bean
    ClientRegistrationRepository clients(@Value("${safekin.web-secret}") String secret) {
        if (secret.length() < 32) throw new IllegalStateException("No trial client configured");
        String endpoints = issuer + "/protocol/openid-connect";
        ClientRegistration registration =
                ClientRegistration.withRegistrationId("keycloak")
                        .clientId("safekin-web")
                        .clientSecret(secret)
                        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .clientSettings(
                                ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
                        .scope("openid")
                        .redirectUri(web + "/dashboard/oidc/callback")
                        .issuerUri(issuer)
                        .authorizationUri(endpoints + "/auth")
                        .tokenUri(endpoints + "/token")
                        .jwkSetUri(endpoints + "/certs")
                        .userNameAttributeName("sub")
                        .clientName("SafeKin family trial")
                        .build();
        return new InMemoryClientRegistrationRepository(registration);
    }

    @Bean
    JwtDecoder mobileDecoder() {
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withJwkSetUri(issuer + "/protocol/openid-connect/certs")
                        .jwsAlgorithm(SignatureAlgorithm.RS256)
                        .build();
        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(
                        JwtValidators.createDefaultWithIssuer(issuer),
                        jwt ->
                                Assurance.validPublisher(jwt, clock.instant())
                                        ? OAuth2TokenValidatorResult.success()
                                        : OAuth2TokenValidatorResult.failure(
                                                new OAuth2Error("invalid_token"))));
        return decoder;
    }

    // In staging a request without the gateway secret matches neither protected chain. It falls through
    // to the chain for unknown paths before any other check, so the two answers cannot differ.
    private RequestMatcher behindGateway(String pattern) {
        var path = PathPatternRequestMatcher.withDefaults().matcher(pattern);
        return request -> deployment.admits(request) && path.matches(request);
    }

    private HttpSecurity base(HttpSecurity http, RequestSignals signals) {
        return http.requestCache(c -> c.requestCache(new NullRequestCache()))
                .cors(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .exceptionHandling(e -> e.authenticationEntryPoint(SIGN_IN).accessDeniedHandler(DENIED))
                .addFilterBefore(new OriginGuard(deployment, clock), HeaderWriterFilter.class)
                .addFilterBefore(signals.filter(), OriginGuard.class);
    }

    @Bean
    @Order(1)
    SecurityFilterChain publisherFilterChain(HttpSecurity http, RequestSignals signals) throws Exception {
        return base(http, signals)
                .securityMatcher(behindGateway("/api/v1/**"))
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().hasAuthority("SCOPE_safekin.publish"))
                .oauth2ResourceServer(o ->
                        o.jwt(Customizer.withDefaults())
                                .authenticationEntryPoint(SIGN_IN)
                                .accessDeniedHandler(DENIED))
                .build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain dashboardFilterChain(
            HttpSecurity http, RequestSignals signals, ClientRegistrationRepository clients)
            throws Exception {
        var csrf = new HttpSessionCsrfTokenRepository();
        // A shared computer must not reuse the provider session of someone who signed out, so every
        // dashboard sign-in asks for the password and code again. PKCE and the nonce are still added.
        var authorization =
                new DefaultOAuth2AuthorizationRequestResolver(clients, "/dashboard/oidc/authorization");
        authorization.setAuthorizationRequestCustomizer(
                r -> r.additionalParameters(p -> p.put("prompt", "login")));
        return base(http, signals)
                .securityMatcher(behindGateway("/dashboard/**"))
                .csrf(c -> c.csrfTokenRepository(csrf))
                .sessionManagement(s -> s.sessionFixation(f -> f.changeSessionId()))
                .authorizeHttpRequests(a ->
                        a.requestMatchers(
                                        "/dashboard/oidc/authorization/keycloak", "/dashboard/oidc/callback")
                                .permitAll()
                                .requestMatchers("/dashboard/api/v1/**")
                                .authenticated()
                                .anyRequest()
                                .denyAll())
                .oauth2Login(o ->
                        o.loginPage("/dashboard/oidc/authorization/keycloak")
                                .authorizationEndpoint(a ->
                                        a.baseUri("/dashboard/oidc/authorization")
                                                .authorizationRequestResolver(authorization))
                                .redirectionEndpoint(r -> r.baseUri("/dashboard/oidc/callback"))
                                .authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
                                .failureHandler((q, s, e) -> {
                                    if (q.getSession(false) != null) q.getSession(false).invalidate();
                                    s.sendRedirect(web + "/family?signin=failed");
                                })
                                .successHandler((q, s, a) -> {
                                    try {
                                        var user = (OidcUser) a.getPrincipal();
                                        Assurance.freshSignIn(user.getIdToken(), clock.instant());
                                        SessionLimits.login(q.getSession(), clock.instant());
                                        // Create one post-login token before concurrent tabs can request
                                        // their first profile.
                                        // Spring still applies its own per-response masking and checks every
                                        // mutation.
                                        csrf.saveToken(csrf.generateToken(q), q, s);
                                        s.sendRedirect(web + "/family");
                                    } catch (RuntimeException denied) {
                                        q.getSession().invalidate();
                                        s.sendRedirect(web + "/family?signin=failed");
                                    }
                                }))
                .build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain denyUnknown(HttpSecurity http, @Value("${management.server.port}") int port)
            throws Exception {
        return http.requestCache(AbstractHttpConfigurer::disable)
                .exceptionHandling(e ->
                        e.authenticationEntryPoint((r, s, x) -> Failure.concealed().write(r, s))
                                .accessDeniedHandler((r, s, x) -> Failure.concealed().write(r, s)))
                .authorizeHttpRequests(a ->
                        a.requestMatchers(r ->
                                        r.getLocalPort() == port
                                                && "127.0.0.1".equals(r.getRemoteAddr())
                                                && "GET".equals(r.getMethod())
                                                && (r.getRequestURI()
                                                                .matches(
                                                                        "/actuator/health/(liveness|readiness)")
                                                        || r.getRequestURI().equals("/actuator/prometheus")))
                                .permitAll()
                                // A container platform probes the service port without the gateway
                                // header. The answer is a bare status. Metrics stay on the loopback
                                // management port.
                                .requestMatchers(r ->
                                        deployment.staging()
                                                && "GET".equals(r.getMethod())
                                                && r.getQueryString() == null
                                                && Deployment.PROBES.contains(r.getRequestURI()))
                                .permitAll()
                                .anyRequest()
                                .denyAll())
                .build();
    }
}
