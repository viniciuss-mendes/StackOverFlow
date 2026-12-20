package forum.web;

import forum.service.AccountService;
import forum.service.ForumException;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Sign-up, sign-in page and password. Spring Security receives the sign-in itself. */
@Controller
class AccountController {

    private final AccountService accounts;
    private final SessionRegistry sessions;

    AccountController(AccountService accounts, SessionRegistry sessions) {
        this.accounts = accounts;
        this.sessions = sessions;
    }

    @GetMapping("/entrar")
    String signIn() {
        return "entrar";
    }

    @GetMapping("/cadastro")
    String signUp() {
        return "cadastro";
    }

    @PostMapping("/cadastro")
    String signUp(
            @RequestParam String nome,
            @RequestParam String email,
            @RequestParam String senha,
            HttpServletRequest request,
            Model model,
            RedirectAttributes next)
            throws IOException {
        try {
            accounts.register(nome, email, senha.toCharArray());
        } catch (ForumException e) {
            model.addAttribute("erro", e.getMessage());
            model.addAttribute("nome", nome);
            model.addAttribute("email", email);
            return "cadastro";
        }
        try {
            signIn(request, email, senha);
        } catch (ServletException e) {
            next.addFlashAttribute("aviso", "Conta criada. Agora é só entrar.");
            return "redirect:/entrar";
        }
        next.addFlashAttribute("aviso", "Conta criada. Você já pode perguntar, responder e votar.");
        return "redirect:/";
    }

    /** Does what the sign-in form does: a new session id, known to the registry. */
    private void signIn(HttpServletRequest request, String email, String password)
            throws ServletException {
        request.getSession();
        request.changeSessionId();
        request.login(email, password);
        Authentication member = (Authentication) request.getUserPrincipal();
        sessions.registerNewSession(request.getSession().getId(), member.getPrincipal());
    }

    @GetMapping("/senha")
    String password() {
        return "senha";
    }

    @PostMapping("/senha")
    String changePassword(
            @AuthenticationPrincipal Member member,
            @RequestParam String atual,
            @RequestParam String nova,
            HttpSession current,
            Model model,
            RedirectAttributes next)
            throws IOException {
        try {
            accounts.changePassword(member.id(), atual.toCharArray(), nova.toCharArray());
        } catch (ForumException e) {
            model.addAttribute("erro", e.getMessage());
            return "senha";
        }
        for (SessionInformation session : sessions.getAllSessions(member, false)) {
            if (!session.getSessionId().equals(current.getId())) {
                session.expireNow();
            }
        }
        next.addFlashAttribute("aviso", "Senha alterada. Quem estava usando a conta em outro lugar precisa entrar de novo.");
        return "redirect:/";
    }
}
