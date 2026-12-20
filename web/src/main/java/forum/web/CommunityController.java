package forum.web;

import forum.domain.Question;
import forum.service.ForumService;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** People and keywords. */
@Controller
class CommunityController {

    private static final int MAX_KEYWORDS = 200;

    private final ForumService forum;
    private final Pages pages;

    CommunityController(ForumService forum, Pages pages) {
        this.forum = forum;
        this.pages = pages;
    }

    @GetMapping("/pessoas/{id}")
    String person(@PathVariable int id, Model model) throws IOException {
        model.addAttribute("pessoa", pages.author(id));
        List<Question> questions = new ArrayList<>(forum.questionsBy(id));
        questions.removeIf(question -> !question.active());
        Collections.reverse(questions);
        model.addAttribute("perguntas", pages.list(questions, List.of()));
        model.addAttribute("respostas", pages.answersBy(id));
        return "pessoa";
    }

    @GetMapping("/palavras")
    String keywords(Model model) throws IOException {
        model.addAttribute(
                "palavras", forum.keywords().stream().limit(MAX_KEYWORDS).toList());
        return "palavras";
    }
}
