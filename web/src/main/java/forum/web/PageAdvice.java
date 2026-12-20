package forum.web;

import forum.service.ForumException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.ResponseStatus;

/** What every page needs. */
@ControllerAdvice
class PageAdvice {

    /** Who is signed in, or null. */
    @ModelAttribute("membro")
    Member member(@AuthenticationPrincipal Member member) {
        return member;
    }

    /** Only reading a post that does not exist gets here. The forms show the reason themselves. */
    @ExceptionHandler(ForumException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    String notFound(ForumException e, Model model) {
        model.addAttribute("mensagem", e.getMessage());
        return "error";
    }
}
