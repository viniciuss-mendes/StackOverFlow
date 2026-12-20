package forum.storage;

import java.util.List;

/**
 * A node of a B+ tree, for whoever wants to look at it.
 *
 * @param page number of the page of the file that holds it
 * @param values in a leaf, what each key leads to
 * @param children pages of the nodes below, one more than the keys. Empty in a leaf
 */
public record TreeNode(
        long page, boolean leaf, List<String> keys, List<Integer> values, List<Long> children) {}
