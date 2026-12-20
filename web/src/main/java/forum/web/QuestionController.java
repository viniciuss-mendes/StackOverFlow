package forum.web;

import forum.domain.Question;
import forum.domain.Target;
import forum.service.ForumException;
import forum.service.ForumService;
import java.io.IOException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
class QuestionController {

    private static final int LATEST = 30;

    private final ForumService forum;
    private final Pages pages;

    QuestionController(ForumService forum, Pages pages) {
        this.forum = forum;
        this.pages = pages;
    }

    @GetMapping("/")
    String home(@RequestParam(defaultValue = "") String busca, Model model) throws IOException {
        model.addAttribute("busca", busca);
        if (busca.isBlank()) {
            model.addAttribute("perguntas", pages.list(forum.latest(LATEST)));
            return "inicio";
        }
        try {
            model.addAttribute("perguntas", pages.list(forum.search(busca)));
        } catch (ForumException e) {
            model.addAttribute("erro", e.getMessage());
        }
        return "inicio";
    }

    @GetMapping("/minhas")
    String own(@AuthenticationPrincipal Member member, Model model) throws IOException {
        model.addAttribute("perguntas", pages.list(forum.questionsBy(member.id())));
        return "minhas";
    }

    @GetMapping("/perguntas/nova")
    String newQuestion() {
        return "nova";
    }

    @PostMapping("/perguntas/nova")
    String ask(
            @AuthenticationPrincipal Member member,
            @RequestParam String texto,
            @RequestParam String palavras,
            Model model,
            RedirectAttributes next)
            throws IOException {
        try {
            Question question = forum.ask(member.id(), texto, palavras);
            next.addFlashAttribute("aviso", "Pergunta publicada.");
            return toQuestion(question.id());
        } catch (ForumException e) {
            model.addAttribute("erro", e.getMessage());
            model.addAttribute("texto", texto);
            model.addAttribute("palavras", palavras);
            return "nova";
        }
    }

    @GetMapping("/perguntas/{id}")
    String question(@PathVariable int id, @AuthenticationPrincipal Member member, Model model)
            throws IOException {
        model.addAttribute("pagina", pages.question(id, member));
        return "pergunta";
    }

    @PostMapping("/perguntas/{id}/editar")
    String editQuestion(
            @PathVariable int id,
            @AuthenticationPrincipal Member member,
            @RequestParam String texto,
            @RequestParam String palavras,
            RedirectAttributes next)
            throws IOException {
        attempt(
                next,
                "Pergunta alterada.",
                () -> forum.editQuestion(member.id(), id, texto, palavras));
        return toQuestion(id);
    }

    @PostMapping("/perguntas/{id}/arquivar")
    String archiveQuestion(
            @PathVariable int id,
            @AuthenticationPrincipal Member member,
            RedirectAttributes next)
            throws IOException {
        attempt(next, "Pergunta arquivada.", () -> forum.archiveQuestion(member.id(), id));
        return "redirect:/minhas";
    }

    @PostMapping("/perguntas/{id}/respostas")
    String answer(
            @PathVariable int id,
            @AuthenticationPrincipal Member member,
            @RequestParam String texto,
            RedirectAttributes next)
            throws IOException {
        attempt(next, "Resposta publicada.", () -> forum.answer(member.id(), id, texto));
        return toQuestion(id);
    }

    @PostMapping("/perguntas/{id}/respostas/{resposta}/editar")
    String editAnswer(
            @PathVariable int id,
            @PathVariable int resposta,
            @AuthenticationPrincipal Member member,
            @RequestParam String texto,
            RedirectAttributes next)
            throws IOException {
        attempt(next, "Resposta alterada.", () -> forum.editAnswer(member.id(), resposta, texto));
        return toQuestion(id);
    }

    @PostMapping("/perguntas/{id}/respostas/{resposta}/arquivar")
    String archiveAnswer(
            @PathVariable int id,
            @PathVariable int resposta,
            @AuthenticationPrincipal Member member,
            RedirectAttributes next)
            throws IOException {
        attempt(next, "Resposta arquivada.", () -> forum.archiveAnswer(member.id(), resposta));
        return toQuestion(id);
    }

    /**
     * @param resposta the answer to comment on. Without it, the comment is on the question.
     */
    @PostMapping("/perguntas/{id}/comentarios")
    String comment(
            @PathVariable int id,
            @AuthenticationPrincipal Member member,
            @RequestParam(required = false) Integer resposta,
            @RequestParam String texto,
            RedirectAttributes next)
            throws IOException {
        Target target = target(id, resposta);
        attempt(next, "Comentário publicado.", () -> forum.comment(member.id(), target, texto));
        return toQuestion(id);
    }

    /**
     * @param resposta the answer to vote on. Without it, the vote is on the question.
     */
    @PostMapping("/perguntas/{id}/votos")
    String vote(
            @PathVariable int id,
            @AuthenticationPrincipal Member member,
            @RequestParam(required = false) Integer resposta,
            @RequestParam boolean positivo,
            RedirectAttributes next)
            throws IOException {
        Target target = target(id, resposta);
        attempt(next, "Voto registrado.", () -> forum.vote(member.id(), target, positivo));
        return toQuestion(id);
    }

    private static Target target(int question, Integer answer) {
        return answer == null
                ? new Target(Target.Type.QUESTION, question)
                : new Target(Target.Type.ANSWER, answer);
    }

    private static String toQuestion(int id) {
        return "redirect:/perguntas/" + id;
    }

    /** Runs the action and leaves a message for the next page, with the result or the refusal. */
    private static void attempt(RedirectAttributes next, String done, Action action)
            throws IOException {
        try {
            action.run();
            next.addFlashAttribute("aviso", done);
        } catch (ForumException e) {
            next.addFlashAttribute("erro", e.getMessage());
        }
    }

    @FunctionalInterface
    private interface Action {
        void run() throws IOException;
    }
}
