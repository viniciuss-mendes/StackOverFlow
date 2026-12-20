package forum.web;

import java.time.Duration;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class ThemeController {

    /** A path of this site. Two slashes, or a slash and a backslash, would lead to another one. */
    private static final Pattern LOCAL_PATH = Pattern.compile("/(?![/\\\\])[\\x21-\\x7E&&[^\\\\]]*");

    @PostMapping("/tema")
    ResponseEntity<Void> choose(@RequestParam String tema, @RequestParam String voltar) {
        ResponseCookie cookie =
                ResponseCookie.from(Theme.COOKIE, Theme.of(tema).value())
                        .path("/")
                        .maxAge(Duration.ofDays(365))
                        .httpOnly(true)
                        .sameSite("Lax")
                        .build();
        String next = LOCAL_PATH.matcher(voltar).matches() ? voltar : "/";
        return ResponseEntity.status(HttpStatus.SEE_OTHER)
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .header(HttpHeaders.LOCATION, next)
                .build();
    }
}
