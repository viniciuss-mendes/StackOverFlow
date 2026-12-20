package forum.web;

import forum.domain.User;
import forum.service.AccountService;
import java.io.IOException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.web.SecurityFilterChain;

/** Anyone can read. Everything else needs an account. */
@Configuration
class SecurityConfiguration {

    /** The pages have no scripts, so none is allowed to run. */
    private static final String CONTENT_POLICY =
            "default-src 'none'; style-src 'self'; img-src 'self'; form-action 'self';"
                    + " base-uri 'none'; frame-ancestors 'none'";

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(
                        requests ->
                                requests.requestMatchers(
                                                "/entrar", "/cadastro", "/error", "/estilo.css",
                                                "/icone.svg")
                                        .permitAll()
                                        .requestMatchers("/perguntas/nova")
                                        .authenticated()
                                        .requestMatchers(HttpMethod.GET, "/", "/perguntas/*")
                                        .permitAll()
                                        .anyRequest()
                                        .authenticated())
                .formLogin(
                        login ->
                                login.loginPage("/entrar")
                                        .usernameParameter("email")
                                        .passwordParameter("senha")
                                        .failureUrl("/entrar?erro"))
                .logout(logout -> logout.logoutUrl("/sair").logoutSuccessUrl("/"))
                .headers(
                        headers ->
                                headers.contentSecurityPolicy(
                                        policy -> policy.policyDirectives(CONTENT_POLICY)))
                .build();
    }

    @Bean
    AuthenticationProvider authentication(AccountService accounts) {
        return new AccountAuthentication(accounts);
    }

    /** Checks the email and password with the same rules as the command line. */
    private record AccountAuthentication(AccountService accounts)
            implements AuthenticationProvider {

        @Override
        public Authentication authenticate(Authentication request) {
            String password = String.valueOf(request.getCredentials());
            try {
                User user =
                        accounts.signIn(request.getName(), password.toCharArray())
                                .orElseThrow(() -> new BadCredentialsException("Wrong sign-in"));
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
