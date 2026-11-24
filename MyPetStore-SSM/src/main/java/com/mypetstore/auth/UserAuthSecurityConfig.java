package com.mypetstore.auth;

import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.web.servlet.ViewResolver;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class UserAuthSecurityConfig {
    private static final String[] PUBLIC_READS = {"/main", "/category", "/product", "/demo/product",
            "/css/**", "/images/**", "/js/**"};

    @Bean
    SecurityFilterChain userSecurityFilterChain(HttpSecurity http, AuthenticationManager userAuthenticationManager,
                                                LoginResponses loginResponses) throws Exception {
        return http
                .authorizeHttpRequests(requests -> requests
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_READS).permitAll()
                        .requestMatchers(HttpMethod.HEAD, PUBLIC_READS).permitAll()
                        .requestMatchers(HttpMethod.GET, "/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/login").permitAll()
                        .anyRequest().denyAll())
                .authenticationManager(userAuthenticationManager)
                .csrf(csrf -> csrf.csrfTokenRepository(new HttpSessionCsrfTokenRepository()))
                .exceptionHandling(errors -> errors.accessDeniedHandler(loginResponses))
                .sessionManagement(session -> session.sessionFixation(fixation -> fixation.changeSessionId()))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(login -> login.loginPage("/login").loginProcessingUrl("/login")
                        .authenticationDetailsSource(request -> null)
                        .defaultSuccessUrl("/main", true)
                        .failureHandler(loginResponses))
                .logout(AbstractHttpConfigurer::disable)
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    CustomerAuthenticationProvider customerAuthenticationProvider(UserAuthService accounts) {
        return new CustomerAuthenticationProvider(accounts);
    }

    @Bean
    AuthenticationManager userAuthenticationManager(CustomerAuthenticationProvider provider) {
        return new ProviderManager(provider);
    }

    @Bean
    LoginResponses loginResponses(@Qualifier("thymeleafViewResolver") ViewResolver views) {
        return new LoginResponses(views);
    }
}
