package forum.web;

import forum.domain.User;
import forum.service.AccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.session.HttpSessionEventPublisher;

/** Anyone can read. Everything else needs an account. */
@Configuration
class SecurityConfiguration {

    /** The pages have no scripts, so none is allowed to run. */
    private static final String CONTENT_POLICY =
            "default-src 'none'; style-src 'self'; img-src 'self'; form-action 'self';"
                    + " base-uri 'none'; frame-ancestors 'none'";

    @Bean
    SecurityFilterChain security(HttpSecurity http, SessionRegistry sessions) throws Exception {
        return http.authorizeHttpRequests(
                        requests ->
                                requests.requestMatchers(
                                                "/entrar", "/cadastro", "/tema", "/error",
                                                "/estilo.css", "/icone.svg")
                                        .permitAll()
                                        .requestMatchers("/perguntas/nova")
                                        .authenticated()
                                        .requestMatchers(
                                                HttpMethod.GET,
                                                "/",
                                                "/busca",
                                                "/perguntas/*",
                                                "/palavras",
                                                "/pessoas/*",
                                                "/motor",
                                                "/motor/laboratorio")
                                        .permitAll()
                                        .anyRequest()
                                        .authenticated())
                // Choosing the colors changes nothing on the server, and needs no session.
                .csrf(csrf -> csrf.ignoringRequestMatchers("/tema"))
                .formLogin(
                        login ->
                                login.loginPage("/entrar")
                                        .usernameParameter("email")
                                        .passwordParameter("senha")
                                        .failureHandler(
                                                (request, response, failure) ->
                                                        response.sendRedirect(
                                                                failure instanceof LockedException
                                                                        ? "/entrar?espere"
                                                                        : "/entrar?erro")))
                .logout(logout -> logout.logoutUrl("/sair").logoutSuccessUrl("/"))
                // Without a limit of sessions, only so that changing the password can end the others.
                .sessionManagement(
                        management ->
                                management
                                        .maximumSessions(-1)
                                        .sessionRegistry(sessions)
                                        .expiredUrl("/entrar?expirou"))
                .exceptionHandling(
                        failures -> failures.accessDeniedHandler(SecurityConfiguration::refuse))
                .headers(
                        headers ->
                                headers.contentSecurityPolicy(
                                                policy -> policy.policyDirectives(CONTENT_POLICY))
                                        .referrerPolicy(
                                                referrer ->
                                                        referrer.policy(
                                                                ReferrerPolicy.SAME_ORIGIN)))
                .build();
    }

    /** A form without a valid token was open for too long, or came from another site. */
    private static void refuse(
            HttpServletRequest request, HttpServletResponse response, AccessDeniedException reason)
            throws IOException {
        if (reason instanceof CsrfException) {
            boolean signUp = request.getRequestURI().equals("/cadastro");
            response.sendRedirect(signUp ? "/cadastro?vencido" : "/entrar?vencido");
        } else {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
        }
    }

    @Bean
    SessionRegistry sessions() {
        return new SessionRegistryImpl();
    }

    /** Tells the registry when a session ends. */
    @Bean
    HttpSessionEventPublisher sessionEvents() {
        return new HttpSessionEventPublisher();
    }

    @Bean
    AuthenticationProvider authentication(AccountService accounts) {
        return new AccountAuthentication(accounts, new SignInLimiter(Clock.systemUTC()));
    }

    /** Checks the email and password with the same rules as the command line. */
    private record AccountAuthentication(AccountService accounts, SignInLimiter limiter)
            implements AuthenticationProvider {

        @Override
        public Authentication authenticate(Authentication request) {
            String email = request.getName();
            String address =
                    request.getDetails() instanceof WebAuthenticationDetails details
                            ? details.getRemoteAddress()
                            : "";
            if (!limiter.tryAcquire(address, email)) {
                throw new LockedException("Too many wrong passwords");
            }
            String password = String.valueOf(request.getCredentials());
            try {
                User user =
                        accounts.signIn(email, password.toCharArray())
                                .orElseThrow(() -> new BadCredentialsException("Wrong sign-in"));
                limiter.succeeded(address, email);
                return UsernamePasswordAuthenticationToken.authenticated(
                        new Member(user.id(), user.name()),
                        null,
                        AuthorityUtils.createAuthorityList("ROLE_MEMBER"));
            } catch (IOException e) {
                throw new AuthenticationServiceException("Could not read the accounts", e);
            }
        }

        @Override
        public boolean supports(Class<?> type) {
            return UsernamePasswordAuthenticationToken.class.isAssignableFrom(type);
        }
    }
}
