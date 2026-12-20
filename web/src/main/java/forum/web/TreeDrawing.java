package forum.web;

import forum.storage.TreeNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Where to draw each part of a tree: leaves side by side, and each node centered over its children. */
record TreeDrawing(int width, int height, List<Box> boxes, List<Line> lines) {

    /**
     * @param changed whether the last operation wrote it
     * @param read whether a search for the last key goes through it
     */
    record Box(
            int x, int y, int width, boolean leaf, boolean changed, boolean read, List<Cell> cells) {}

    /**
     * @param x the middle of the cell
     */
    record Cell(int x, String text) {}

    record Line(int x1, int y1, int x2, int y2, boolean read) {}

    static final int BOX_HEIGHT = 34;

    private static final int CELL_WIDTH = 42;
    private static final int GAP = 22;
    private static final int LEVEL_HEIGHT = 88;
    private static final int MARGIN = 4;

    /**
     * @param nodes every node, with the root first
     * @param read pages that a search for the last key reads
     */
    static TreeDrawing of(List<TreeNode> nodes, Set<TreeNode> changed, Set<Long> read) {
        Layout layout = new Layout(nodes, changed, read);
        layout.place(nodes.get(0), 0);
        int bottom = layout.boxes.stream().mapToInt(Box::y).max().orElseThrow();
        return new TreeDrawing(
                layout.nextLeaf - GAP + MARGIN,
                bottom + BOX_HEIGHT + MARGIN,
                layout.boxes,
                layout.lines);
    }

    private static final class Layout {
        private final Map<Long, TreeNode> nodes;
        private final Set<TreeNode> changed;
        private final Set<Long> read;
        private final List<Box> boxes = new ArrayList<>();
        private final List<Line> lines = new ArrayList<>();
        private int nextLeaf = MARGIN;

        private Layout(List<TreeNode> nodes, Set<TreeNode> changed, Set<Long> read) {
            this.nodes = nodes.stream().collect(Collectors.toMap(TreeNode::page, Function.identity()));
            this.changed = changed;
            this.read = read;
        }

        /** Places the node and those below it. Returns the middle of the node. */
        private int place(TreeNode node, int level) {
            int width = Math.max(1, node.keys().size()) * CELL_WIDTH;
            int y = MARGIN + level * LEVEL_HEIGHT;
            List<Integer> children = new ArrayList<>();
            for (long child : node.children()) {
                children.add(place(nodes.get(child), level + 1));
            }
            int x;
            if (node.leaf()) {
                x = nextLeaf;
                nextLeaf += width + GAP;
            } else {
                x = (children.get(0) + children.get(children.size() - 1) - width) / 2;
            }
            boolean visited = read.contains(node.page());
            for (int i = 0; i < children.size(); i++) {
                lines.add(
                        new Line(
                                x + i * CELL_WIDTH,
                                y + BOX_HEIGHT,
                                children.get(i),
                                y + LEVEL_HEIGHT,
                                visited && read.contains(node.children().get(i))));
            }
            List<Cell> cells = new ArrayList<>();
            for (int i = 0; i < node.keys().size(); i++) {
                cells.add(new Cell(x + i * CELL_WIDTH + CELL_WIDTH / 2, node.keys().get(i)));
            }
            boxes.add(new Box(x, y, width, node.leaf(), changed.contains(node), visited, cells));
            return x + width / 2;
        }
    }
}
