package pe.lendix.config;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.ServerSecurityContextRepository;
import org.springframework.security.web.server.context.WebSessionServerSecurityContextRepository;
import org.springframework.web.server.session.CookieWebSessionIdResolver;
import org.springframework.web.server.session.WebSessionIdResolver;
import org.springframework.security.web.server.csrf.CsrfWebFilter;
import org.springframework.security.web.server.csrf.WebSessionServerCsrfTokenRepository;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.security.config.Customizer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.authentication.UserDetailsRepositoryReactiveAuthenticationManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.r2dbc.core.DatabaseClient;
import pe.lendix.auth.DatabaseReactiveUserDetailsService;

import java.util.LinkedHashMap;
import java.util.Map;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {
    @Value("${LENDIX_COOKIE_SECURE:false}")
    private boolean secureCookies;

    @Bean
    WebSessionIdResolver webSessionIdResolver() {
        var resolver = new CookieWebSessionIdResolver();
        resolver.setCookieName("LENDIX_SESSION");
        resolver.addCookieInitializer(cookie -> cookie.httpOnly(true).secure(secureCookies).sameSite("Lax").path("/"));
        return resolver;
    }

    @Bean
    ServerSecurityContextRepository securityContextRepository() {
        return new WebSessionServerSecurityContextRepository();
    }

    @Bean
    ReactiveAuthenticationManager authenticationManager(ReactiveUserDetailsService users, PasswordEncoder encoder) {
        var manager = new UserDetailsRepositoryReactiveAuthenticationManager(users);
        manager.setPasswordEncoder(encoder);
        return manager;
    }

    @Bean
    SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http) {
        var disbursementPaths = ServerWebExchangeMatchers.pathMatchers(
                "/api/v1/group-loans/*/members/*/disbursement",
                "/api/v1/group-loans/*/disburse",
                "/api/v1/group-loans/*/members/*/installments/*/pay",
                "/api/v1/group-loans/*/members/*/installments/*/reset",
                "/api/v1/group-loans/*/pay-all",
                "/api/v1/loans/*/payments",
                "/api/v1/payments/*/date",
                "/api/v1/payments/*/method",
                "/api/v1/payments/*/reverse");
        var customerUpdatePath = ServerWebExchangeMatchers.pathMatchers(HttpMethod.PUT, "/api/v1/customers/*");
        var loanUpdatePath = ServerWebExchangeMatchers.pathMatchers(HttpMethod.PUT, "/api/v1/loans/*");
        var customerCreatePath = ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST, "/api/v1/customers");
        var groupCreatePath = ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST, "/api/v1/group-loans");
        var loanCreatePath = ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST, "/api/v1/loans", "/api/v1/loans/simulate");
        var expenseCreatePath = ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST, "/api/v1/expenses", "/api/v1/cash/closing");
        var csrfExemptPaths = (org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher) exchange ->
                disbursementPaths.matches(exchange).flatMap(first -> first.isMatch()
                        ? org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult.match()
                                : customerUpdatePath.matches(exchange).flatMap(update -> update.isMatch()
                                ? org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult.match()
                                : loanUpdatePath.matches(exchange).flatMap(loanUpdate -> loanUpdate.isMatch()
                                ? org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult.match()
                                : customerCreatePath.matches(exchange).flatMap(create -> create.isMatch()
                                        ? org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult.match()
                                        : groupCreatePath.matches(exchange).flatMap(group -> group.isMatch()
                                                ? org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult.match()
                                                : loanCreatePath.matches(exchange).flatMap(loan -> loan.isMatch()
                                                        ? org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult.match()
                                                        : expenseCreatePath.matches(exchange)))))));
        return http
                .csrf(csrf -> csrf.csrfTokenRepository(new WebSessionServerCsrfTokenRepository())
                        .requireCsrfProtectionMatcher(exchange -> csrfExemptPaths.matches(exchange)
                                .flatMap(disbursement -> disbursement.isMatch()
                                        ? org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult.notMatch()
                                        : CsrfWebFilter.DEFAULT_CSRF_MATCHER.matches(exchange)
                                        .flatMap(defaultResult -> ServerWebExchangeMatchers.pathMatchers("/api/v1/auth/login")
                                                .matches(exchange)
                                                .flatMap(loginResult -> defaultResult.isMatch() && !loginResult.isMatch()
                                                        ? org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult.match()
                                                        : org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher.MatchResult.notMatch())))))
                .cors(Customizer.withDefaults())
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((exchange, exception) -> {
                            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
                            return exchange.getResponse().setComplete();
                        }))
                .headers(headers -> headers
                        .contentTypeOptions(options -> {})
                        .frameOptions(frame -> frame.mode(org.springframework.security.web.server.header.XFrameOptionsServerHttpHeadersWriter.Mode.SAMEORIGIN))
                        .referrerPolicy(policy -> policy.policy(org.springframework.security.web.server.header.ReferrerPolicyServerHttpHeadersWriter.ReferrerPolicy.SAME_ORIGIN)))
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers("/api/v1/health", "/actuator/health", "/api/v1/auth/login", "/api/v1/auth/csrf").permitAll()
                        .anyExchange().authenticated())
                .build();
    }

    @Bean
    ReactiveUserDetailsService users(DatabaseClient db,
                                     @Value("${LENDIX_ADMIN_USERS:}") String configuredUsers,
                                     @Value("${LENDIX_ADMIN_USERNAME:admin}") String legacyUsername,
                                     @Value("${LENDIX_ADMIN_PASSWORD:}") String legacyPassword,
                                     PasswordEncoder encoder) {
        var users = new LinkedHashMap<String, org.springframework.security.core.userdetails.UserDetails>();
        if (!configuredUsers.isBlank()) {
            for (String entry : configuredUsers.split(";")) {
                var parts = entry.trim().split("=", 2);
                if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
                    throw new IllegalStateException("LENDIX_ADMIN_USERS debe usar usuario=contraseña;usuario=contraseña");
                }
                users.put(parts[0].trim(), org.springframework.security.core.userdetails.User
                        .withUsername(parts[0].trim())
                        .password(encoder.encode(parts[1]))
                        .roles("ADMIN")
                        .build());
            }
        } else {
            if (legacyPassword.isBlank()) throw new IllegalStateException("LENDIX_ADMIN_USERS o LENDIX_ADMIN_PASSWORD debe configurarse");
            users.put(legacyUsername, org.springframework.security.core.userdetails.User
                    .withUsername(legacyUsername).password(encoder.encode(legacyPassword)).roles("ADMIN").build());
        }
        return new DatabaseReactiveUserDetailsService(db, users);
    }

    @Bean
    PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }
}

