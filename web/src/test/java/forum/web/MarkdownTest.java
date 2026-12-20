package forum.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MarkdownTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "<script>alert(1)</script>",
                "a <img src=x onerror=alert(1)> b",
                "[a](javascript:alert(1))",
                "[a](JaVaScRiPt:alert(1))",
                "![a](javascript:alert(1))",
                "<javascript:alert(1)>",
                "[a](data:text/html;base64,PHNjcmlwdD4=)",
                "[a](https://a.com \"x\\\" onmouseover=\\\"alert(1)\")",
                "```\" onclick=\"alert(1)\ncode\n```"
            })
    void neverLetsTheTextRunAnything(String text) {
        String html = Markdown.toHtml(text);

        assertFalse(html.contains("<script"), html);
        assertFalse(html.contains("<img"), html);
        assertFalse(html.matches("(?is).*href=\"(javascript|data):.*"), html);
        assertFalse(html.matches("(?is).*<[^>]*\\s on[a-z]+=\"?alert.*"), html);
    }

    @Test
    void turnsImagesIntoLinksAndLowersTheTitles() {
        String image = Markdown.toHtml("![um gráfico](https://example.com/a.png)");
        assertTrue(image.contains("href=\"https://example.com/a.png\""), image);
        assertTrue(image.contains(">um gráfico</a>"), image);
        assertTrue(Markdown.toHtml("# Título").startsWith("<h3>"));
    }

    @Test
    void showsThePartOfTheTextThatMatches() {
        String text = "palavra ".repeat(60) + "as **listas** ordenadas " + "fim ".repeat(80);

        List<Markdown.Segment> snippet = Markdown.snippet(text, List.of("lista"));

        assertEquals(
                List.of("listas"),
                snippet.stream()
                        .filter(Markdown.Segment::match)
                        .map(Markdown.Segment::text)
                        .toList());
        String shown =
                snippet.stream().map(Markdown.Segment::text).collect(Collectors.joining());
        assertTrue(shown.startsWith("… ") && shown.endsWith(" …"), shown);
        assertTrue(shown.length() < 240, shown);
    }
}
