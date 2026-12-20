package forum.web;

import forum.data.SearchTerms;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Code;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HardLineBreak;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.Node;
import org.commonmark.node.SoftLineBreak;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.DefaultUrlSanitizer;
import org.commonmark.renderer.html.HtmlRenderer;

/**
 * Turns what people write into HTML that is safe to put in a page: HTML in the text is shown, not
 * obeyed, links only go to web or email addresses, and images become links.
 */
final class Markdown {

    /** A piece of text, and whether it is one of the words searched for. */
    record Segment(String text, boolean match) {}

    private static final int SNIPPET_LENGTH = 220;
    private static final Parser PARSER = Parser.builder().build();

    private static final HtmlRenderer RENDERER =
            HtmlRenderer.builder()
                    .escapeHtml(true)
                    .sanitizeUrls(true)
                    .urlSanitizer(new DefaultUrlSanitizer(List.of("http", "https", "mailto")))
                    .softbreak("<br>\n")
                    .attributeProviderFactory(context -> Markdown::addAttributes)
                    .build();

    private Markdown() {}

    static String toHtml(String text) {
        Node document = PARSER.parse(text);
        document.accept(new Adapter());
        return RENDERER.render(document);
    }

    /** The start of the text, or the part around the first match, without any formatting. */
    static List<Segment> snippet(String text, Collection<String> terms) {
        PlainText plain = new PlainText();
        PARSER.parse(text).accept(plain);
        String content = plain.content.toString().replaceAll("\\s+", " ").strip();

        Set<String> wanted = Set.copyOf(terms);
        int start =
                SearchTerms.words(content).stream()
                        .filter(word -> wanted.contains(word.term()))
                        .findFirst()
                        .map(word -> Math.max(0, word.start() - SNIPPET_LENGTH / 3))
                        .orElse(0);
        if (start > 0) {
            start = content.indexOf(' ', start) + 1;
        }
        int end = Math.min(content.length(), start + SNIPPET_LENGTH);
        if (end < content.length()) {
            int space = content.lastIndexOf(' ', end);
            end = space > start ? space : end;
        }
        String shown =
                (start > 0 ? "… " : "")
                        + content.substring(start, end)
                        + (end < content.length() ? " …" : "");
        return highlight(shown, terms);
    }

    /** Splits the text so that a page can mark the matches and still escape everything. */
    static List<Segment> highlight(String text, Collection<String> terms) {
        Set<String> wanted = Set.copyOf(terms);
        List<Segment> segments = new ArrayList<>();
        int done = 0;
        for (SearchTerms.Word word : SearchTerms.words(text)) {
            if (wanted.contains(word.term())) {
                if (word.start() > done) {
                    segments.add(new Segment(text.substring(done, word.start()), false));
                }
                segments.add(new Segment(text.substring(word.start(), word.end()), true));
                done = word.end();
            }
        }
        if (done < text.length()) {
            segments.add(new Segment(text.substring(done), false));
        }
        return segments;
    }

    private static void addAttributes(Node node, String tag, Map<String, String> attributes) {
        if (node instanceof Link) {
            attributes.put("rel", "nofollow ugc noopener noreferrer");
        } else if (tag.equals("pre")) {
            // Long lines scroll, so the keyboard has to reach them.
            attributes.put("tabindex", "0");
        }
    }

    /** Adapts a document to the page where it goes. */
    private static final class Adapter extends AbstractVisitor {

        /** The page already has titles of levels 1 and 2. */
        @Override
        public void visit(Heading heading) {
            heading.setLevel(Math.min(6, heading.getLevel() + 2));
            visitChildren(heading);
        }

        /** An image would tell its server who reads the page. */
        @Override
        public void visit(Image image) {
            Link link = new Link(image.getDestination(), image.getTitle());
            if (image.getFirstChild() == null) {
                link.appendChild(new Text(image.getDestination()));
            }
            while (image.getFirstChild() != null) {
                link.appendChild(image.getFirstChild());
            }
            image.insertAfter(link);
            image.unlink();
            visitChildren(link);
        }
    }

    private static final class PlainText extends AbstractVisitor {

        private final StringBuilder content = new StringBuilder();

        private void add(String text) {
            content.append(text);
        }

        @Override
        public void visit(Text text) {
            add(text.getLiteral());
        }

        @Override
        public void visit(Code code) {
            add(code.getLiteral());
        }

        @Override
        public void visit(HtmlInline html) {
            add(html.getLiteral());
        }

        @Override
        public void visit(HtmlBlock html) {
            add(html.getLiteral() + " ");
        }

        @Override
        public void visit(FencedCodeBlock code) {
            add(code.getLiteral() + " ");
        }

        @Override
        public void visit(IndentedCodeBlock code) {
            add(code.getLiteral() + " ");
        }

        @Override
        public void visit(SoftLineBreak lineBreak) {
            add(" ");
        }

        @Override
        public void visit(HardLineBreak lineBreak) {
            add(" ");
        }

        /** Blocks need a space between them. */
        @Override
        protected void visitChildren(Node parent) {
            super.visitChildren(parent);
            if (parent instanceof org.commonmark.node.Block) {
                add(" ");
            }
        }
    }
}
