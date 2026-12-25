package com.ayojon.config;

import com.ayojon.model.UserRepository;
import java.util.Locale;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

/** Who may open which URL, and how login and logout work. */
@Configuration
public class SecurityConfig {

    /** Passwords are never stored as plain text. BCrypt turns each one into a hash. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** Tells Spring Security how to find a user in our database when someone logs in. */
    @Bean
    UserDetailsService userDetailsService(UserRepository users) {
        return email -> users.findByEmail(email.trim().toLowerCase(Locale.ROOT))
                .map(user -> User.withUsername(user.email())
                        .password(user.passwordHash())
                        .roles(user.role())
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                // Spring uses the first rule that matches, so the order is important.
                .authorizeHttpRequests(rules -> rules
                        // 1. Open to everyone
                        .requestMatchers(
                                "/", "/index.html", "/styles.css", "/app.js", "/favicon.ico",
                                "/assets/branding/**", "/assets/js/**", "/error",
                                "/api/auth/csrf", "/api/auth/signup", "/api/auth/me").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/api/attendance/events/{eventId}/count",
                                "/api/attendance/leaderboard",
                                "/api/attendance/badges").permitAll()

                        // 2. Only admins
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")

                        // 3. Only organizers
                        .requestMatchers(HttpMethod.POST, "/api/events").hasRole("ORGANIZER")
                        .requestMatchers(HttpMethod.PUT, "/api/events/**").hasRole("ORGANIZER")
                        .requestMatchers(HttpMethod.DELETE, "/api/events/{id}").hasRole("ORGANIZER")
                        .requestMatchers("/api/events/mine").hasRole("ORGANIZER")

                        // 4. Everything else needs a login
                        .anyRequest().authenticated())

                .formLogin(login -> login
                        .loginProcessingUrl("/api/auth/login")
                        .usernameParameter("email")
                        .successHandler((request, response, user) -> {
                            response.setContentType("application/json");
                            response.getWriter().write("{\"ok\":true}");
                        })
                        .failureHandler((request, response, error) -> {
                            response.setStatus(401);
                            response.setContentType("application/json");
                            response.getWriter().write("{\"message\":\"Email or password is incorrect.\"}");
                        })
                        .permitAll())

                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .logoutSuccessHandler((request, response, user) -> response.setStatus(204)))

                // Without a login, answer 401 instead of showing Spring's own login page.
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) -> response.setStatus(401)))
                .build();
    }
}
