package ek.dk.yogaFestival.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) {
        http.authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/registration", "/login", "/error", "/css/**",
                                "/js/registration.js", "/js/registration-result-message.js").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/activities", "/api/festivals").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/participants/registrations","/api/activity-registrations").permitAll()
                        .requestMatchers("/activities", "/organizer", "/js/activities.js", "/js/organizer.js",
                                "/api/activities/*/participants", "/api/activities/*/cancelled-participants",
                                "/api/activities/*/participants/*/cancel", "/api/activities/*/waitlist",
                                "/api/activities/*/manual-reservations",
                                "/api/activities/*/waitlist/*/manual-reserve",
                                "/api/activities/*/manual-reservations/*/accept",
                                "/api/activities/*/manual-reservations/*/release",
                                "/api/activities/*/participants/*/offer-given",
                                "/api/activities/*/participants/*/offer/accept",
                                "/api/activities/*/participants/*/offer/decline",
                                "/api/activities/*/offers/history")
                        .hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/activities").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/activities/**").hasRole("ADMIN")
                        .anyRequest().hasRole("ADMIN")
                )
                .csrf(csrf -> csrf.ignoringRequestMatchers("/error","/api/participants/registrations","/api/activity-registrations").spa())
                .formLogin(form -> form
                        .loginPage("/login")
                        .loginProcessingUrl("/api/login")
                        .defaultSuccessUrl("/organizer", true)
                        .failureUrl("/login?error")
                )
                .logout(logout -> logout
                        .logoutUrl("/api/logout")
                        .logoutSuccessUrl("/login?logout")
                )
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, exception) -> {
                            if (request.getRequestURI().startsWith(request.getContextPath() + "/api/")) {
                                response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
                            } else {
                                new LoginUrlAuthenticationEntryPoint("/login")
                                        .commence(request, response, exception);
                            }
                        })
                );
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
