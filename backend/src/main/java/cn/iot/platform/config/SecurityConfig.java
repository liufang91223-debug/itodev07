package cn.iot.platform.config;

import cn.iot.platform.carrier.YiranCmLifecycleCallback;
import cn.iot.platform.common.*;
import cn.iot.platform.identity.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class SecurityConfig {
  @Bean
  SecurityFilterChain security(
      HttpSecurity http,
      Tokens tokens,
      IdentityService identities,
      ObjectMapper json,
      RequestAudit requestAudit)
      throws Exception {
    http.csrf(c -> c.disable())
        .cors(c -> c.disable())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .formLogin(c -> c.disable())
        .httpBasic(c -> c.disable())
        .logout(c -> c.disable())
        .authorizeHttpRequests(
            a ->
                a.requestMatchers(
                        "/actuator/health", "/api/v1/admin/auth/login", "/api/v1/client/auth/login")
                    .permitAll()
                    .requestMatchers(HttpMethod.POST, YiranCmLifecycleCallback.PATH, "/api/open/v1/**")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .exceptionHandling(
            e ->
                e.authenticationEntryPoint(
                        (req, res, ex) -> write(res, json, Api.unauthenticated()))
                    .accessDeniedHandler((req, res, ex) -> write(res, json, Api.denied())))
        .addFilterBefore(
            new OncePerRequestFilter() {
              @Override
              protected void doFilterInternal(
                  HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                  throws ServletException, IOException {
                String requestId = req.getHeader("X-Request-ID");
                if (requestId == null || !requestId.matches("[a-zA-Z0-9_-]{1,64}"))
                  requestId = UUID.randomUUID().toString();
                res.setHeader("X-Request-ID", requestId);
                String path = req.getRequestURI();
                boolean publicPath =
                    Set.of(
                            "/api/v1/admin/auth/login",
                            "/api/v1/client/auth/login",
                            "/actuator/health")
                        .contains(path) || path.startsWith("/api/open/v1/");
                String header = req.getHeader("Authorization");
                if (!publicPath && header != null) {
                  try {
                    if (!header.startsWith("Bearer ")) throw Api.unauthenticated();
                    Actor actor = identities.load(tokens.verify(header.substring(7)));
                    if (path.startsWith("/api/v1/admin/") && !actor.admin()
                        || path.startsWith("/api/v1/client/") && actor.admin()) throw Api.denied();
                    SecurityContextHolder.getContext()
                        .setAuthentication(
                            new UsernamePasswordAuthenticationToken(actor, null, List.of()));
                  } catch (Api.Failure failure) {
                    write(res, json, failure);
                    return;
                  }
                }
                Actor requestActor = null;
                var authentication = SecurityContextHolder.getContext().getAuthentication();
                if (authentication != null && authentication.getPrincipal() instanceof Actor a)
                  requestActor = a;
                long started = System.nanoTime();
                boolean failed = true;
                try {
                  chain.doFilter(req, res);
                  failed = false;
                } finally {
                  requestAudit.record(requestActor, req, res, started, failed);
                  SecurityContextHolder.clearContext();
                }
              }
            },
            UsernamePasswordAuthenticationFilter.class);
    return http.build();
  }

  private static void write(HttpServletResponse response, ObjectMapper json, Api.Failure failure)
      throws IOException {
    response.setStatus(failure.status);
    response.setContentType("application/json;charset=UTF-8");
    json.writeValue(response.getOutputStream(), Api.body(failure.code, failure.getMessage(), null));
  }
}
