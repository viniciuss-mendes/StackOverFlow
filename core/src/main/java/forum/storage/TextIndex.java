package forum.storage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Full-text search: finds the records that contain any of the terms and ranks them with BM25.
 *
 * <p>A term counts more the rarer it is, and the more often it appears in a record. Long records get a
 * discount, as they contain more of everything.
 *
 * <p>Two files hold an {@link InvertedIndex}. A third one has the length of each record, at a position
 * given by its id: number of records (int), total length (long), then one int per id.
 */
public final class TextIndex {

    /** A record found, and how well it matches. */
    public record Hit(int id, double score) {}

    // The usual values: how soon repeating a term stops helping, and how much the length matters.
    private static final double K1 = 1.2;
    private static final double B = 0.75;

    private static final int TOTAL_OFFSET = Integer.BYTES;
    private static final int HEADER_SIZE = Integer.BYTES + Long.BYTES;

    private final InvertedIndex terms;
    private final DataFile lengths;

    public TextIndex(Store store, String name) throws IOException {
        this.terms = new InvertedIndex(store, name);
        this.lengths = store.file(name + "-lengths.idx");
        if (lengths.length() == 0) {
            lengths.write(0, new byte[HEADER_SIZE]);
        }
    }

    /**
     * Replaces the terms of a record.
     *
     * @param before the weight of each term until now. Empty for a new record
     * @param after the weight of each term from now on. Empty to take the record out
     */
    public void update(int id, Map<String, Integer> before, Map<String, Integer> after)
            throws IOException {
        for (String term : before.keySet()) {
            if (!after.containsKey(term)) {
                terms.remove(term, id);
            }
        }
        for (Map.Entry<String, Integer> term : after.entrySet()) {
            if (!Objects.equals(before.get(term.getKey()), term.getValue())) {
                terms.add(term.getKey(), id, term.getValue());
            }
        }
        setLength(id, sum(after));
    }

    /** The records that contain at least one of the terms, best match first. */
    public List<Hit> search(Collection<String> query) throws IOException {
        int records = lengths.readInt(0);
        double average = records == 0 ? 1 : (double) lengths.readLong(TOTAL_OFFSET) / records;
        Map<Integer, Double> scores = new HashMap<>();
        for (String term : new LinkedHashSet<>(query)) {
            List<InvertedIndex.Posting> found = terms.find(term);
            double rarity = Math.log(1 + (records - found.size() + 0.5) / (found.size() + 0.5));
            for (InvertedIndex.Posting posting : found) {
                double size = length(posting.id()) / average;
                double weight = posting.weight();
                double score = rarity * weight * (K1 + 1) / (weight + K1 * (1 - B + B * size));
                scores.merge(posting.id(), score, Double::sum);
            }
        }
        List<Hit> hits = new ArrayList<>();
        scores.forEach((id, score) -> hits.add(new Hit(id, score)));
        // Between equal scores, the newest first.
        hits.sort(Comparator.comparingDouble(Hit::score).thenComparingInt(Hit::id).reversed());
        return hits;
    }

    /** The records that contain the term, by ascending id. */
    public List<Integer> find(String term) throws IOException {
        return terms.find(term).stream().map(InvertedIndex.Posting::id).toList();
    }

    /** How many different terms there are. */
    public long size() throws IOException {
        return terms.size();
    }

    public int height() throws IOException {
        return terms.height();
    }

    /** The nodes of the dictionary that a search for the term reads, from the root to a leaf. */
    public List<TreeNode> pathTo(String term) throws IOException {
        return terms.pathTo(term);
    }

    /**
     * Compares the index with what it should contain.
     *
     * @param expected the weight of each term of each record
     * @throws IOException if they differ, or the files are damaged
     */
    public void check(Map<Integer, Map<String, Integer>> expected) throws IOException {
        terms.check();
        Map<Integer, Map<String, Integer>> actual = new HashMap<>();
        for (InvertedIndex.Term term : terms.terms()) {
            for (InvertedIndex.Posting posting : terms.find(term.text())) {
                actual.computeIfAbsent(posting.id(), id -> new HashMap<>())
                        .put(term.text(), posting.weight());
            }
        }
        long total = 0;
        boolean sameLengths = true;
        for (Map.Entry<Integer, Map<String, Integer>> record : actual.entrySet()) {
            int sum = sum(record.getValue());
            sameLengths &= sum == length(record.getKey());
            total += sum;
        }
        if (!sameLengths
                || !actual.equals(expected)
                || lengths.readInt(0) != actual.size()
                || lengths.readLong(TOTAL_OFFSET) != total) {
            throw new IOException("The text index does not match the records");
        }
    }

    private static int sum(Map<String, Integer> weights) {
        return weights.values().stream().mapToInt(Integer::intValue).sum();
    }

    private static long position(int id) {
        return HEADER_SIZE + (long) id * Integer.BYTES;
    }

    private int length(int id) throws IOException {
        return position(id) < lengths.length() ? lengths.readInt(position(id)) : 0;
    }

    private void setLength(int id, int length) throws IOException {
        int previous = length(id);
        if (position(id) > lengths.length()) {
            lengths.write(
                    lengths.length(), new byte[(int) (position(id) - lengths.length())]);
        }
        lengths.writeInt(position(id), length);
        lengths.writeLong(TOTAL_OFFSET, lengths.readLong(TOTAL_OFFSET) + length - previous);
        int change = Integer.signum(length) - Integer.signum(previous);
        lengths.writeInt(0, lengths.readInt(0) + change);
    }
}
