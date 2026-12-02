package com.restaurant.hrpayroll.config;

import com.restaurant.hrpayroll.service.AuthService;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.*;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.*;
import org.springframework.web.cors.*;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class SecurityConfig {

  @Bean
  CorsConfigurationSource corsConfigurationSource(
    @Value("${app.base-url:http://localhost:5173}") String baseUrl
  ) {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(
      new java.util.ArrayList<>(
        new java.util.LinkedHashSet<>(
          List.of(baseUrl, "http://localhost:5173", "http://127.0.0.1:5173")
        )
      )
    );
    config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    config.setAllowedHeaders(List.of("Content-Type", "X-XSRF-TOKEN", "Accept", "Origin"));
    config.setAllowCredentials(true);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", config);
    return source;
  }

  @Bean
  org.springframework.security.core.userdetails.UserDetailsService sessionOnlyUsers() {
    return username -> {
      throw new org.springframework.security.core.userdetails.UsernameNotFoundException(
        "Session authentication only"
      );
    };
  }

  @Bean
  SecurityFilterChain security(
    HttpSecurity http,
    AuthService auth
  ) throws Exception {
    var handler = new CsrfTokenRequestAttributeHandler();
    http
      .cors(Customizer.withDefaults())
      .csrf(csrf ->
        csrf
          .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
          .csrfTokenRequestHandler(handler)
      )
      .authorizeHttpRequests(a ->
        a
          .requestMatchers("/api/v1/health", "/api/v1/auth/**", "/error")
          .permitAll()
          .anyRequest()
          .authenticated()
      )
      .requestCache(c -> c.disable())
      .formLogin(c -> c.disable())
      .httpBasic(c -> c.disable())
      .logout(c -> c.disable())
      .exceptionHandling(e ->
        e
          .authenticationEntryPoint((req, res, ex) -> {
            res.setStatus(401);
            res.setContentType("application/json");
            res.getWriter().write("{\"message\":\"Bitte anmelden.\"}");
          })
          .accessDeniedHandler((req, res, ex) -> {
            res.setStatus(403);
            res.setContentType("application/json");
            res
              .getWriter()
              .write(
                "{\"message\":\"Zugriff verweigert oder Sicherheitstoken abgelaufen. Bitte neu laden.\"}"
              );
          })
      )
      .addFilterBefore(
        new OncePerRequestFilter() {
          @Override
          protected void doFilterInternal(
            HttpServletRequest req,
            HttpServletResponse res,
            FilterChain chain
          ) throws ServletException, IOException {
            var user = auth.identity(req, res);
            if (user != null
              && !req.getRequestURI().startsWith(req.getContextPath() + "/api/v1/auth/")
              && !req.getRequestURI().equals(req.getContextPath() + "/api/v1/health")
              && (user.mfaEnabled || AuthService.sensitive(user))
              && (!user.mfaEnabled || !auth.isMfaVerified(req))) {
              res.setStatus(403);
              res.setContentType("application/json;charset=UTF-8");
              res.getWriter().write("{\"message\":\"Bitte zuerst die Zwei-Faktor-Anmeldung abschließen.\"}");
              return;
            }
            if (
              user != null
            ) SecurityContextHolder.getContext().setAuthentication(
              UsernamePasswordAuthenticationToken.authenticated(
                user,
                null,
                List.of()
              )
            );
            try {
              chain.doFilter(req, res);
            } finally {
              SecurityContextHolder.clearContext();
            }
          }
        },
        UsernamePasswordAuthenticationFilter.class
      );
    return http.build();
  }
}
