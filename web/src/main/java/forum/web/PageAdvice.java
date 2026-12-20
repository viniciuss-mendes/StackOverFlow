package forum.web;

import forum.service.ForumException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.util.WebUtils;

/** What every page needs. */
@ControllerAdvice
class PageAdvice {

    private final boolean showcase;

    PageAdvice(@Value("${forum.showcase}") boolean showcase) {
        this.showcase = showcase;
    }

    /** Who is signed in, or null. */
    @ModelAttribute("membro")
    Member member(@AuthenticationPrincipal Member member) {
        return member;
    }

    /** The colors that the reader chose. */
    @ModelAttribute("tema")
    Theme theme(@CookieValue(name = Theme.COOKIE, defaultValue = "") String chosen) {
        return Theme.of(chosen);
    }

    /** This page, to come back to it after changing the colors. */
    @ModelAttribute("endereco")
    String address(HttpServletRequest request) {
        String query = request.getQueryString();
        return request.getRequestURI() + (query == null ? "" : "?" + query);
    }

    /** Whether the pages are to be copied to a site that cannot receive forms. */
    @ModelAttribute("vitrine")
    boolean showcase() {
        return showcase;
    }

    /** Only reading something that does not exist gets here. The forms show the reason themselves. */
    @ExceptionHandler(ForumException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    String notFound(ForumException e, HttpServletRequest request, Model model) {
        // The attributes above are not there after an exception.
        Cookie theme = WebUtils.getCookie(request, Theme.COOKIE);
        model.addAttribute("tema", Theme.of(theme == null ? "" : theme.getValue()));
        model.addAttribute("mensagem", e.getMessage());
        return "error";
    }
}
