package forum.service;

import forum.storage.InvertedIndex;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Cleans what people type. */
final class Texts {

    static final int MAX_LENGTH = 5_000;
    static final int MAX_TITLE_LENGTH = 150;
    static final int MAX_KEYWORDS = 10;

    private Texts() {}

    /**
     * A single line of text. Control characters are removed, because they could rewrite the screen
     * of whoever reads it in a terminal.
     */
    static String line(String text) {
        return text.replaceAll("\\p{Cc}+", " ").strip();
    }

    /** The text of a question, whose first line is the title. */
    static String question(String text) {
        String clean = post(text, "A pergunta está vazia.");
        if (clean.lines().findFirst().orElseThrow().length() > MAX_TITLE_LENGTH) {
            throw new ForumException(
                    "O título, que é a primeira linha, passa de "
                            + MAX_TITLE_LENGTH
                            + " caracteres.");
        }
        return clean;
    }

    /** The text of a post, which may have several lines. */
    static String post(String text, String whenEmpty) {
        String clean =
                text.replaceAll("\\R", "\n").replaceAll("[\\p{Cc}&&[^\n]]+", " ").strip();
        if (clean.isEmpty()) {
            throw new ForumException(whenEmpty);
        }
        if (clean.length() > MAX_LENGTH) {
            throw new ForumException("O texto passa de " + MAX_LENGTH + " caracteres.");
        }
        return clean;
    }

    /**
     * Splits on semicolons and reduces each keyword to lowercase letters and digits without accents,
     * plus the symbols in names such as C++, C# and Node.js. Spaces become hyphens.
     */
    static List<String> keywords(String text) {
        List<String> keywords = new ArrayList<>();
        for (String part : text.split(";")) {
            String keyword =
                    Normalizer.normalize(part, Normalizer.Form.NFD)
                            .toLowerCase(Locale.ROOT)
                            .strip()
                            .replaceAll("\\s+", "-")
                            .replaceAll("[^\\p{L}\\p{N}+#.-]", "");
            if (keyword.isEmpty() || keywords.contains(keyword)) {
                continue;
            }
            if (keyword.getBytes(StandardCharsets.UTF_8).length > InvertedIndex.MAX_TERM_BYTES) {
                throw new ForumException("Palavra-chave muito longa: " + keyword);
            }
            keywords.add(keyword);
        }
        if (keywords.isEmpty()) {
            throw new ForumException("Informe pelo menos uma palavra-chave.");
        }
        if (keywords.size() > MAX_KEYWORDS) {
            throw new ForumException("Use no máximo " + MAX_KEYWORDS + " palavras-chave.");
        }
        return keywords;
    }
}
