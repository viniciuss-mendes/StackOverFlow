package forum.web;

import forum.storage.TreeLab;
import forum.storage.TreeNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A sequence of operations on a small tree, short enough to fit in an address. A number inserts that
 * key, and a negative one removes it.
 *
 * @param operations all of them
 * @param step how many to run
 * @param maxKeys keys that fit in each node
 */
record TreeScript(List<Integer> operations, int step, int maxKeys) {

    static final String GROWING = "10,20,30,40,50,60,70,80,90,100,35,36,37,38";
    static final String SHRINKING = "10,20,30,40,50,60,70,80,-80,-70,-60,-10,-20,-30";

    private static final int MAX_OPERATIONS = 60;
    private static final int MAX_KEY = 999;

    /**
     * @param drawing the tree after the last operation
     * @param explanation what that operation did
     */
    record Result(TreeDrawing drawing, String explanation, int height, int nodes) {}

    /** Leaves out anything that is not an operation, as the text comes from an address. */
    static TreeScript parse(String text, int maxKeys) {
        List<Integer> operations =
                Arrays.stream(text.split(","))
                        .map(String::strip)
                        .filter(part -> part.matches("-?[0-9]{1,3}"))
                        .map(Integer::valueOf)
                        .filter(TreeScript::valid)
                        .limit(MAX_OPERATIONS)
                        .toList();
        return new TreeScript(operations, operations.size(), Math.min(Math.max(maxKeys, 3), 5));
    }

    /**
     * @param newStep how many operations to run, or null for all
     */
    TreeScript upTo(Integer newStep) {
        int limit = operations.size();
        return newStep == null
                ? this
                : new TreeScript(operations, Math.min(Math.max(newStep, 0), limit), maxKeys);
    }

    /** Puts an operation after the current step, in the place of those that came next. */
    TreeScript then(int operation) {
        List<Integer> longer = new ArrayList<>(operations.subList(0, step));
        if (valid(operation) && longer.size() < MAX_OPERATIONS) {
            longer.add(operation);
        }
        return new TreeScript(longer, longer.size(), maxKeys);
    }

    /** The operations as {@link #parse} reads them. */
    public String text() {
        return operations.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    public boolean full() {
        return step >= MAX_OPERATIONS;
    }

    Result run() throws IOException {
        TreeLab tree = new TreeLab(maxKeys);
        List<TreeNode> before = List.of();
        boolean worked = false;
        for (int operation : operations.subList(0, step)) {
            before = tree.nodes();
            worked = operation > 0 ? tree.add(operation) : tree.remove(-operation);
        }
        List<TreeNode> after = tree.nodes();
        if (step == 0) {
            return new Result(
                    TreeDrawing.of(after, Set.of(), Set.of()),
                    "A árvore começa com uma folha vazia.",
                    1,
                    1);
        }
        int last = operations.get(step - 1);
        Set<TreeNode> changed = new HashSet<>(after);
        before.forEach(changed::remove);
        Set<Long> read =
                tree.pathTo(Math.abs(last)).stream()
                        .map(TreeNode::page)
                        .collect(Collectors.toSet());
        return new Result(
                TreeDrawing.of(after, changed, read),
                explain(last, worked, before, after, changed.size()),
                height(after),
                after.size());
    }

    private static String explain(
            int operation, boolean worked, List<TreeNode> before, List<TreeNode> after, int changed) {
        int key = Math.abs(operation);
        int taller = height(after) - height(before);
        if (!worked) {
            return operation > 0
                    ? "A chave " + key + " já estava na árvore, e nada mudou."
                    : "A chave " + key + " não estava na árvore, e nada mudou.";
        }
        if (operation > 0) {
            if (after.size() == before.size()) {
                return "Havia espaço na folha para a chave " + key + ".";
            }
            return "Não havia espaço na folha para a chave "
                    + key
                    + ": ela se dividiu em duas, e a menor chave da metade da direita foi copiada para"
                    + " cima."
                    + (taller > 0
                            ? " A divisão chegou à raiz, e a árvore ganhou um nível."
                            : after.size() - before.size() > 1
                                    ? " O nó de cima também estava cheio e se dividiu."
                                    : "");
        }
        if (after.size() < before.size()) {
            return "Sem a chave "
                    + key
                    + ", a folha ficou vazia demais, e a vizinha não tinha chaves de sobra: as duas"
                    + " viraram uma."
                    + (taller < 0 ? " A raiz ficou sem chaves, e a árvore perdeu um nível." : "");
        }
        return changed > 1
                ? "Sem a chave " + key + ", a folha ficou vazia demais e pegou uma chave da vizinha."
                : "A folha perdeu a chave " + key + " e continuou com chaves suficientes.";
    }

    private static boolean valid(int operation) {
        return operation != 0 && Math.abs(operation) <= MAX_KEY;
    }

    private static int height(List<TreeNode> nodes) {
        int height = 1;
        for (TreeNode node = nodes.get(0); !node.leaf(); height++) {
            long child = node.children().get(0);
            node = nodes.stream().filter(n -> n.page() == child).findFirst().orElseThrow();
        }
        return height;
    }
}
