package com.cosmetic.ecommerce.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import jakarta.servlet.http.HttpServletResponse;
import com.cosmetic.ecommerce.security.RequestThrottle;
import com.cosmetic.ecommerce.payhere.PayHereProperties;
import com.cosmetic.ecommerce.payzy.PayzyProperties;

import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Autowired
    private JwtFilter jwtFilter;

    // Some narrow controller tests omit PayzyProperties; the safe fallback remains admin-only.
    @Autowired(required = false)
    private PayzyProperties payzyProperties;

    @Autowired(required = false)
    private PayHereProperties payHereProperties;

    @Value("${app.cors.allowed-origins:https://www.sekkin.lk,https://sekkin-lk-frontend.vercel.app,http://localhost:5173,http://127.0.0.1:5173,http://localhost:4173,http://127.0.0.1:4173}")
    private String allowedOrigins;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public RequestThrottle requestThrottle() { return new RequestThrottle(); }

    @Bean
    public AbuseRateLimitFilter abuseRateLimitFilter(RequestThrottle throttle) { return new AbuseRateLimitFilter(throttle); }

    @Bean
    public FilterRegistrationBean<AbuseRateLimitFilter> abuseFilterRegistration(AbuseRateLimitFilter filter) {
        FilterRegistrationBean<AbuseRateLimitFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    /**
     * CRITICAL BUG FIX:
     * Spring Boot automatically discovers any bean implementing Filter and registers it
     * in the root servlet container. If JwtFilter is registered both in the servlet container
     * AND in Spring Security's SecurityFilterChain, it executes twice and gets skipped inside
     * SecurityFilterChain due to OncePerRequestFilter's ALREADY_FILTERED attribute!
     * Disabling auto-registration here ensures it ONLY runs inside SecurityFilterChain.
     */
    @Bean
    public FilterRegistrationBean<JwtFilter> jwtFilterRegistration(JwtFilter filter) {
        FilterRegistrationBean<JwtFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, AbuseRateLimitFilter abuseRateLimitFilter) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            response.setContentType("application/json");
                            response.getWriter().write("{\"error\":\"Unauthorized\",\"message\":\"Authentication required\"}");
                        })
                        .accessDeniedHandler((request, response, error) -> {
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                            response.setContentType("application/json");
                            response.getWriter().write("{\"error\":\"Forbidden\"}");
                        })
                )
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/register", "/api/auth/forgot-password", "/api/auth/reset-password").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/products/*/reviews").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/products/*/reviews/eligibility").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/products/**", "/uploads/**").permitAll()
                        .requestMatchers("/api/products/**", "/api/upload").hasAuthority("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/categories/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/store/delivery-fee").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/store/banners").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/payments/payzy/availability").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/payments/payzy/return").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/payments/payhere/availability").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/payments/bank-transfer/availability").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/payments/payhere/notify").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/payments/payhere/checkout/cart",
                                "/api/payments/payhere/checkout/direct")
                        .access((authentication, context) -> {
                            var account = authentication.get();
                            boolean signedIn = account != null && account.isAuthenticated()
                                    && !(account instanceof AnonymousAuthenticationToken);
                            boolean adminOnly = payHereProperties != null && payHereProperties.isAdminOnly();
                            boolean admin = signedIn && account.getAuthorities().stream()
                                    .anyMatch(authority -> "ADMIN".equals(authority.getAuthority()));
                            return new AuthorizationDecision(signedIn && (!adminOnly || admin));
                        })
                        .requestMatchers(HttpMethod.POST, "/api/payments/payzy/initiate",
                                "/api/payments/payzy/checkout/cart", "/api/payments/payzy/checkout/direct")
                        .access((authentication, context) -> {
                            var account = authentication.get();
                            boolean signedIn = account != null && account.isAuthenticated()
                                    && !(account instanceof AnonymousAuthenticationToken);
                            boolean adminOnly = payzyProperties == null || payzyProperties.isAdminOnly();
                            boolean admin = signedIn && account.getAuthorities().stream()
                                    .anyMatch(authority -> "ADMIN".equals(authority.getAuthority()));
                            return new AuthorizationDecision(signedIn && (!adminOnly || admin));
                        })
                        .requestMatchers(HttpMethod.POST, "/api/orders/direct", "/api/orders/direct/bank-transfer", "/api/orders/bank-transfer").authenticated()
                        .requestMatchers(HttpMethod.PUT, "/api/orders/*/status").hasAuthority("ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/orders/*/status").hasAuthority("ADMIN")
                        .requestMatchers("/api/admin/**").hasAuthority("ADMIN")
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(abuseRateLimitFilter, JwtFilter.class);

        return http.build();
    }

    @Bean
    public UrlBasedCorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();

        List<String> origins = java.util.Arrays.stream(allowedOrigins.split(",")).map(String::trim).toList();
        for (String origin : origins) {
            java.net.URI uri = java.net.URI.create(origin);
            if (!List.of("https", "http").contains(uri.getScheme()) || uri.getHost() == null
                    || origin.contains("*") || uri.getUserInfo() != null || uri.getQuery() != null
                    || uri.getFragment() != null || (uri.getPath() != null && !uri.getPath().isEmpty())) {
                throw new IllegalArgumentException("CORS origins must be explicit http(s) origins without paths");
            }
        }
        config.setAllowedOrigins(origins);

        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "Idempotency-Key"));
        config.setExposedHeaders(List.of("Authorization", "Retry-After"));
        config.setAllowCredentials(false); // This application uses explicit Bearer headers, not auth cookies.
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
