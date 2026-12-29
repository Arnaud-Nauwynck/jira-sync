package fr.an.projectanalysis.security;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Local requests are accepted as they are. Remote requests, possible only when server.address is overridden,
 * require HTTP Basic authentication (spring.security.user.name / password; without a configured password,
 * Spring Boot generates one and logs it at startup).
 */
@Configuration
public class WebSecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        RequestMatcher loopback = new LoopbackRequestMatcher();
        RequestMatcher mcp = PathPatternRequestMatcher.withDefaults().matcher("/mcp");
        return http
                .authorizeHttpRequests(requests -> requests
                        // internal forward to /error: refusing it would turn a 403 into a 401
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(loopback).permitAll()
                        .anyRequest().authenticated())
                .httpBasic(Customizer.withDefaults())
                // browsers resend Basic credentials by themselves, so remote writes also need the CSRF token
                // (sent by the Angular HttpClient). /mcp clients are not browsers.
                .csrf(csrf -> csrf.spa().ignoringRequestMatchers(loopback, mcp))
                .build();
    }
}
