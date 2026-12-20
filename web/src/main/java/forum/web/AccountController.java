package forum.web;

import forum.service.AccountService;
import forum.service.ForumException;
import java.io.IOException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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

    AccountController(AccountService accounts) {
        this.accounts = accounts;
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
        next.addFlashAttribute("aviso", "Conta criada. Agora é só entrar.");
        return "redirect:/entrar";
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
            Model model,
            RedirectAttributes next)
            throws IOException {
        try {
            accounts.changePassword(member.id(), atual.toCharArray(), nova.toCharArray());
        } catch (ForumException e) {
            model.addAttribute("erro", e.getMessage());
            return "senha";
        }
        next.addFlashAttribute("aviso", "Senha alterada.");
        return "redirect:/";
    }
}
