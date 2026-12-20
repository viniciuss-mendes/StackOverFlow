package forum.data;

import forum.domain.Answer;
import forum.domain.Question;
import forum.storage.InvertedIndex;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns text into the terms that the search index stores and looks for. */
public final class SearchTerms {

    /** Where a word is in the original text, and the term it became. */
    public record Word(int start, int end, String term) {}

    /** How much a word of the title or of the keywords counts, compared with one of the text. */
    private static final int TITLE_WEIGHT = 4;

    /** Letters, marks and digits, plus the ending of names such as C++ and C#. */
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+(?:\\+\\+|#)?");

    /** Words so common in Portuguese that they say nothing about a question. */
    private static final Set<String> IGNORED =
            Set.of(
                    "a", "ao", "aos", "as", "com", "como", "da", "das", "de", "do", "dos", "e",
                    "em", "entre", "essa", "esse", "esta", "este", "eu", "isso", "ja", "mais",
                    "mas", "me", "meu", "minha", "na", "nao", "nas", "no", "nos", "o", "os", "ou",
                    "para", "pela", "pelo", "por", "qual", "quando", "que", "se", "sem", "ser",
                    "seu", "sua", "tem", "tenho", "um", "uma");

    private SearchTerms() {}

    /** The terms of a text, in order, with repetitions. */
    public static List<String> of(String text) {
        return words(text).stream().map(Word::term).toList();
    }

    /** Like {@link #of}, with the place of each word, so that it can be highlighted. */
    public static List<Word> words(String text) {
        List<Word> words = new ArrayList<>();
        Matcher matcher = WORD.matcher(text);
        while (matcher.find()) {
            String term = singular(plain(matcher.group()));
            if (!term.isEmpty()
                    && !IGNORED.contains(term)
                    && term.getBytes(StandardCharsets.UTF_8).length
                            <= InvertedIndex.MAX_TERM_BYTES) {
                words.add(new Word(matcher.start(), matcher.end(), term));
            }
        }
        return words;
    }

    /** What the index stores for a question and the given answers to it. */
    static Map<String, Integer> weights(Question question, List<Answer> answers) {
        Map<String, Integer> weights = new HashMap<>();
        if (question.active()) {
            add(weights, question.title(), TITLE_WEIGHT);
            add(weights, String.join(" ", question.keywords()), TITLE_WEIGHT);
            add(weights, question.details(), 1);
            for (Answer answer : answers) {
                if (answer.active()) {
                    add(weights, answer.text(), 1);
                }
            }
        }
        return weights;
    }

    private static void add(Map<String, Integer> weights, String text, int weight) {
        for (String term : of(text)) {
            weights.merge(term, weight, Integer::sum);
        }
    }

    /** Lowercase, without accents. */
    private static String plain(String word) {
        return Normalizer.normalize(word, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
    }

    /**
     * Brings the most common plurals of Portuguese to the singular, so that "listas" finds "lista". It
     * does not need to give a real word, only the same one for both.
     */
    private static String singular(String word) {
        if (word.length() < 4 || !word.endsWith("s") || word.endsWith("ss")) {
            return word;
        }
        String stem = word.substring(0, word.length() - 2);
        return switch (word.substring(word.length() - 3)) {
            case "oes", "aes" -> word.substring(0, word.length() - 3) + "ao";
            case "ais", "eis" -> stem + "l";
            case "res", "zes" -> stem;
            default -> word.endsWith("ns") ? stem + "m" : stem + word.charAt(word.length() - 2);
        };
    }
}
