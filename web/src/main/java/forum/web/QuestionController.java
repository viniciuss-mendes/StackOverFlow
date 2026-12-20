package forum.web;

import forum.domain.Answer;
import forum.domain.Question;
import forum.domain.Target;
import forum.service.ForumException;
import forum.service.ForumService;
import java.io.IOException;
import java.util.List;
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

    private static final int PAGE_SIZE = 10;
    private static final int COMMON_KEYWORDS = 12;

    private final ForumService forum;
    private final Pages pages;

    QuestionController(ForumService forum, Pages pages) {
        this.forum = forum;
        this.pages = pages;
    }

    /**
     * @param antes only questions older than the one with this id
     */
    @GetMapping("/")
    String home(
            @RequestParam(defaultValue = "false") boolean abertas,
            @RequestParam(defaultValue = "" + Integer.MAX_VALUE) int antes,
            Model model)
            throws IOException {
        // One more than it shows, to know whether there are others.
        List<Question> found = forum.latest(antes, PAGE_SIZE + 1, abertas);
        List<Question> shown = found.stream().limit(PAGE_SIZE).toList();
        model.addAttribute("perguntas", pages.list(shown, List.of()));
        model.addAttribute("abertas", abertas);
        if (found.size() > shown.size()) {
            model.addAttribute("proxima", shown.get(shown.size() - 1).id());
        }
        model.addAttribute(
                "comuns", forum.keywords().stream().limit(COMMON_KEYWORDS).toList());
        return "inicio";
    }

    @GetMapping("/busca")
    String search(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "1") int pagina,
            Model model)
            throws IOException {
        model.addAttribute("busca", q);
        int page = Math.min(Math.max(pagina, 1), Integer.MAX_VALUE / PAGE_SIZE);
        try {
            ForumService.Results results = forum.search(q, (page - 1) * PAGE_SIZE, PAGE_SIZE);
            model.addAttribute("perguntas", pages.list(results.questions(), results.terms()));
            model.addAttribute("total", results.total());
            model.addAttribute("pagina", page);
            model.addAttribute("ultima", page >= (results.total() + PAGE_SIZE - 1) / PAGE_SIZE);
        } catch (ForumException e) {
            model.addAttribute("erro", e.getMessage());
        }
        return "busca";
    }

    @GetMapping("/minhas")
    String own(@AuthenticationPrincipal Member member, Model model) throws IOException {
        model.addAttribute("perguntas", pages.list(forum.questionsBy(member.id()), List.of()));
        return "minhas";
    }

    @GetMapping("/perguntas/nova")
    String newQuestion() {
        return "nova";
    }

    /**
     * @param previa show how the question will look instead of publishing it
     */
    @PostMapping("/perguntas/nova")
    String ask(
            @AuthenticationPrincipal Member member,
            @RequestParam String titulo,
            @RequestParam String texto,
            @RequestParam String palavras,
            @RequestParam(defaultValue = "false") boolean previa,
            Model model,
            RedirectAttributes next)
            throws IOException {
        if (previa) {
            model.addAttribute("previa", Markdown.toHtml(texto));
        } else {
            try {
                Question question = forum.ask(member.id(), join(titulo, texto), palavras);
                next.addFlashAttribute("aviso", "Pergunta publicada.");
                return toQuestion(question.id());
            } catch (ForumException e) {
                model.addAttribute("erro", e.getMessage());
            }
        }
        model.addAttribute("titulo", titulo);
        model.addAttribute("texto", texto);
        model.addAttribute("palavras", palavras);
        return "nova";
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
            @RequestParam String titulo,
            @RequestParam String texto,
            @RequestParam String palavras,
            RedirectAttributes next)
            throws IOException {
        attempt(
                next,
                "Pergunta alterada.",
                () -> forum.editQuestion(member.id(), id, join(titulo, texto), palavras));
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
        try {
            Answer answer = forum.answer(member.id(), id, texto);
            next.addFlashAttribute("aviso", "Resposta publicada.");
            return toPost(id, answer.id());
        } catch (ForumException e) {
            next.addFlashAttribute("erro", e.getMessage());
            return toQuestion(id);
        }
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
        return toPost(id, resposta);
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

    /** Accepts the answer, or takes that back when it was the accepted one. */
    @PostMapping("/perguntas/{id}/respostas/{resposta}/aceitar")
    String accept(
            @PathVariable int id,
            @PathVariable int resposta,
            @AuthenticationPrincipal Member member,
            RedirectAttributes next)
            throws IOException {
        attempt(next, null, () -> forum.accept(member.id(), resposta));
        return toPost(id, resposta);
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
        return toPost(id, resposta);
    }

    /**
     * @param resposta the answer to vote on. Without it, the vote is on the question.
     * @param valor 1, -1, or 0 to take the vote back
     */
    @PostMapping("/perguntas/{id}/votos")
    String vote(
            @PathVariable int id,
            @AuthenticationPrincipal Member member,
            @RequestParam(required = false) Integer resposta,
            @RequestParam int valor,
            RedirectAttributes next)
            throws IOException {
        Target target = target(id, resposta);
        // Anything else did not come from the form.
        int value = Integer.signum(valor);
        attempt(next, null, () -> forum.vote(member.id(), target, value));
        return toPost(id, resposta);
    }

    private static Target target(int question, Integer answer) {
        return answer == null
                ? new Target(Target.Type.QUESTION, question)
                : new Target(Target.Type.ANSWER, answer);
    }

    /** The first line of a question is its title. */
    private static String join(String title, String details) {
        if (title.isBlank()) {
            throw new ForumException("Escreva um título.");
        }
        return title.replaceAll("\\R", " ") + "\n\n" + details;
    }

    private static String toQuestion(int id) {
        return "redirect:/perguntas/" + id;
    }

    /** Back to the place in the page where the reader was. */
    private static String toPost(int id, Integer answer) {
        return toQuestion(id) + (answer == null ? "" : "#resposta-" + answer);
    }

    /**
     * Runs the action and leaves a message for the next page.
     *
     * @param done what to say when it works, or null when the page already shows it
     */
    private static void attempt(RedirectAttributes next, String done, Action action)
            throws IOException {
        try {
            action.run();
            if (done != null) {
                next.addFlashAttribute("aviso", done);
            }
        } catch (ForumException e) {
            next.addFlashAttribute("erro", e.getMessage());
        }
    }

    @FunctionalInterface
    private interface Action {
        void run() throws IOException;
    }
}
