package com.swordforge.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

@Configuration
public class SecurityConfig {

    private final boolean securityEnabled;
    private final com.swordforge.application.auth.TokenService tokenService;
    private final boolean rateLimitEnabled;
    private final double rateLimitPerSecond;
    private final double rateLimitBurst;

    public SecurityConfig(@Value("${app.security.enabled:true}") boolean securityEnabled,
                          com.swordforge.application.auth.TokenService tokenService,
                          @Value("${app.rate-limit.enabled:true}") boolean rateLimitEnabled,
                          @Value("${app.rate-limit.requests-per-second:10}") double rateLimitPerSecond,
                          @Value("${app.rate-limit.burst:40}") double rateLimitBurst) {
        this.securityEnabled = securityEnabled;
        this.tokenService = tokenService;
        this.rateLimitEnabled = rateLimitEnabled;
        this.rateLimitPerSecond = rateLimitPerSecond;
        this.rateLimitBurst = rateLimitBurst;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        CsrfTokenRequestAttributeHandler csrfTokenRequestHandler = new CsrfTokenRequestAttributeHandler();
        http.cors(Customizer.withDefaults())
                .csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(csrfTokenRequestHandler))
                .formLogin(form -> form.disable());
        if (rateLimitEnabled) {
            http.addFilterAfter(new com.swordforge.common.security.RateLimitFilter(rateLimitPerSecond, rateLimitBurst),
                    org.springframework.security.web.authentication.www.BasicAuthenticationFilter.class);
        }

        if (!securityEnabled) {
            http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
            return http.build();
        }

        http.authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/api/v1/health",
                                "/api/v1/security/csrf",
                                // player sign-in (guest, refresh, logout); CSRF still applies
                                "/api/v1/auth/**",
                                // Spring forwards rejected requests (e.g. CSRF 403) to /error.
                                // Keeping it public preserves the original status instead of turning it into 401.
                                "/error",
                                "/actuator/health",
                                "/actuator/info",
                                "/v3/api-docs/**",
                                "/swagger-ui.html",
                                "/swagger-ui/**"
                        ).permitAll()
                        .anyRequest().authenticated()
                )
                .httpBasic(Customizer.withDefaults())
                // players: Authorization: Bearer <access token> from /api/v1/auth (Basic Auth stays for admin/tools)
                .addFilterBefore(new com.swordforge.common.security.BearerTokenFilter(tokenService),
                        org.springframework.security.web.authentication.www.BasicAuthenticationFilter.class);

        return http.build();
    }
}
