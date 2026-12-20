package forum.data;

import forum.domain.Question;
import forum.storage.HashLookup;
import forum.storage.Index;
import forum.storage.InvertedIndex;
import forum.storage.Repository;
import forum.storage.Store;
import forum.storage.TextIndex;
import forum.storage.TreeNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * What the files and indexes look like inside, for the page that shows them.
 *
 * <p>Only indexes whose keys anyone can already see in the forum can be searched here. Emails, and who
 * voted on what, stay out: of those there are only sizes.
 */
public final class Engine {

    /** The indexes open to searches. */
    public enum Searchable {
        TEXT,
        KEYWORDS,
        QUESTIONS_BY_AUTHOR,
        ANSWERS_BY_QUESTION
    }

    /**
     * @param entries pairs of key and value
     * @param height nodes that a search reads
     */
    public record Structure(String name, long entries, int height, long bytes) {}

    /**
     * A search in a B+ tree.
     *
     * @param key the key as the index stores it
     * @param path the nodes that the search read, from the root to a leaf
     * @param ids the records it found
     */
    public record Search(String key, List<TreeNode> path, List<Integer> ids) {}

    record NamedIndex(String name, Index<?> index) {}

    private final Store store;
    private final Repository<Question> questions;
    private final List<NamedIndex> indexes;
    private final Index<Integer> questionsByAuthor;
    private final Index<Integer> answersByQuestion;
    private final InvertedIndex keywords;
    private final TextIndex text;

    Engine(
            Store store,
            Repository<Question> questions,
            List<NamedIndex> indexes,
            Index<Integer> questionsByAuthor,
            Index<Integer> answersByQuestion,
            InvertedIndex keywords,
            TextIndex text) {
        this.store = store;
        this.questions = questions;
        this.indexes = indexes;
        this.questionsByAuthor = questionsByAuthor;
        this.answersByQuestion = answersByQuestion;
        this.keywords = keywords;
        this.text = text;
    }

    public Store.Stats stats() {
        return store.stats();
    }

    /** Every B+ tree of the forum. */
    public List<Structure> trees() throws IOException {
        return store.read(
                () -> {
                    List<Structure> trees = new ArrayList<>();
                    trees.add(inverted("text", text.size(), text.height()));
                    trees.add(inverted("keywords", keywords.size(), keywords.height()));
                    for (NamedIndex named : indexes) {
                        trees.add(
                                new Structure(
                                        named.name,
                                        named.index.size(),
                                        named.index.height(),
                                        store.sizeOf(named.name + ".idx")));
                    }
                    return trees;
                });
    }

    /**
     * @param key a word, or an id for the indexes from id to id
     * @throws NumberFormatException if the index needs an id and the key is not a number
     */
    public Search search(Searchable index, String key) throws IOException {
        return store.read(
                () ->
                        switch (index) {
                            case TEXT -> {
                                List<String> terms = SearchTerms.of(key);
                                String term = terms.isEmpty() ? "" : terms.get(0);
                                yield new Search(term, text.pathTo(term), text.find(term));
                            }
                            case KEYWORDS ->
                                    new Search(
                                            key,
                                            keywords.pathTo(key),
                                            keywords.find(key).stream()
                                                    .map(InvertedIndex.Posting::id)
                                                    .toList());
                            case QUESTIONS_BY_AUTHOR -> search(questionsByAuthor, key);
                            case ANSWERS_BY_QUESTION -> search(answersByQuestion, key);
                        });
    }

    /** How the extendible hash finds the record of a question. */
    public HashLookup lookupQuestion(int id) throws IOException {
        return store.read(() -> questions.lookup(id));
    }

    private static Search search(Index<Integer> index, String key) throws IOException {
        int id = Integer.parseInt(key.strip());
        return new Search(String.valueOf(id), index.pathTo(id), index.findAll(id));
    }

    private Structure inverted(String name, long entries, int height) throws IOException {
        long bytes = store.sizeOf(name + "-terms.idx") + store.sizeOf(name + "-postings.idx");
        return new Structure(name, entries, height, bytes);
    }
}
