package com.mypetstore.auth;

import java.util.ArrayList;
import java.util.List;

import jakarta.servlet.DispatcherType;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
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
import org.springframework.security.web.authentication.Http403ForbiddenEntryPoint;
import org.springframework.security.web.authentication.logout.LogoutFilter;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.web.servlet.ViewResolver;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class UserAuthSecurityConfig {
    private static final String[] PUBLIC_READS = {"/", "/main", "/category", "/product", "/community", "/demo/product",
            "/css/**", "/images/**", "/js/**", "/pet-photos/**"};
    private static final ProtectedCustomerRoute LOGOUT =
            new ProtectedCustomerRoute(HttpMethod.POST, "/logout", "ROLE_CUSTOMER");

    @Bean
    SecurityFilterChain userSecurityFilterChain(HttpSecurity http, AuthenticationManager userAuthenticationManager,
                                                LoginResponses loginResponses, UserAuthService accounts,
                                                LoginReturnTargets returnTargets,
                                                CustomerSessionInvalidation sessions,
                                                ObjectProvider<ProtectedCustomerRoute> extraRoutes,
                                                @Value("${server.servlet.session.cookie.name}") String sessionCookie)
            throws Exception {
        var rules = protectedRoutes(extraRoutes).stream().map(CustomerAccessFilter.Rule::new).toList();
        var access = new CustomerAccessFilter(rules, accounts, loginResponses, returnTargets, sessions);
        return http
                .authorizeHttpRequests(requests -> {
                    requests
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, PUBLIC_READS).permitAll()
                        .requestMatchers(HttpMethod.HEAD, PUBLIC_READS).permitAll()
                        .requestMatchers(HttpMethod.GET, "/login", "/logout").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/logout").permitAll()
                        .requestMatchers(HttpMethod.POST, "/login").permitAll()
                        .requestMatchers("/admin", "/admin/**").permitAll();
                    rules.forEach(rule -> requests.requestMatchers(rule.matcher()).hasAuthority(rule.route().authority()));
                    requests.anyRequest().denyAll();
                })
                .authenticationManager(userAuthenticationManager)
                .csrf(csrf -> csrf.csrfTokenRepository(new HttpSessionCsrfTokenRepository())
                        .ignoringRequestMatchers("/admin", "/admin/**"))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new Http403ForbiddenEntryPoint())
                        .accessDeniedHandler(loginResponses))
                .sessionManagement(session -> session.sessionFixation(fixation -> fixation.changeSessionId()))
                .requestCache(AbstractHttpConfigurer::disable)
                .formLogin(login -> login.loginPage("/login").loginProcessingUrl("/login")
                        .authenticationDetailsSource(request -> null)
                        .successHandler(returnTargets)
                        .failureHandler(loginResponses))
                .addFilterBefore(access, LogoutFilter.class)
                .logout(logout -> logout.logoutRequestMatcher(LOGOUT.matcher()).deleteCookies(sessionCookie)
                        .logoutSuccessHandler((request, response, authentication) ->
                                LoginReturnTargets.redirect(request, response, "/main")))
                .build();
    }

    @Bean
    LoginReturnTargets loginReturnTargets(ObjectProvider<ProtectedCustomerRoute> extraRoutes) {
        return new LoginReturnTargets(protectedRoutes(extraRoutes));
    }

    @Bean
    CustomerSessionInvalidation customerSessionInvalidation(@Value("${server.servlet.session.cookie.name}") String sessionCookie) {
        return new CustomerSessionInvalidation(sessionCookie);
    }

    private static List<ProtectedCustomerRoute> protectedRoutes(ObjectProvider<ProtectedCustomerRoute> extraRoutes) {
        var routes = new ArrayList<ProtectedCustomerRoute>();
        routes.add(LOGOUT);
        extraRoutes.orderedStream().forEach(routes::add);
        return List.copyOf(routes);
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
