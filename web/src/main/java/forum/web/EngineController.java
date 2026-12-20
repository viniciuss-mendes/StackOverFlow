package forum.web;

import forum.data.Engine;
import forum.data.ForumDatabase;
import forum.storage.HashLookup;
import forum.storage.TreeNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Shows the files behind the forum, and lets people build a small tree. */
@Controller
class EngineController {

    record Tree(String file, String purpose, long entries, int height, long kilobytes) {}

    /** A key of a node, and whether it is the one searched for. */
    record Key(String text, boolean match) {}

    /**
     * A node that a search read, with only the keys around the place where it looked.
     *
     * @param before keys left out on the left
     * @param after keys left out on the right
     */
    record Visit(long page, boolean leaf, int size, int before, List<Key> keys, int after) {}

    /** An example of a search, for whoever does not know what to type. */
    record Example(Engine.Searchable index, String key, String label) {}

    private static final int KEYS_AROUND = 3;

    private static final Map<String, String> PURPOSES =
            Map.of(
                    "text", "palavra → perguntas e respostas que a usam",
                    "keywords", "palavra-chave → perguntas",
                    "users-by-email", "e-mail → pessoa",
                    "questions-by-author", "pessoa → perguntas",
                    "answers-by-author", "pessoa → respostas",
                    "answers-by-question", "pergunta → respostas",
                    "comments-by-target", "publicação → comentários",
                    "votes-by-user-and-target", "pessoa e publicação → voto");

    private static final List<Example> EXAMPLES =
            List.of(
                    new Example(Engine.Searchable.TEXT, "lista", "a palavra “lista”"),
                    new Example(Engine.Searchable.TEXT, "commit", "a palavra “commit”"),
                    new Example(Engine.Searchable.KEYWORDS, "java", "a palavra-chave “java”"),
                    new Example(Engine.Searchable.ANSWERS_BY_QUESTION, "1", "respostas da pergunta 1"));

    private final Engine engine;

    EngineController(ForumDatabase database) {
        this.engine = database.engine();
    }

    @GetMapping("/motor")
    String engine(
            @RequestParam(defaultValue = "TEXT") Engine.Searchable indice,
            @RequestParam(defaultValue = "") String chave,
            @RequestParam(required = false) Integer pergunta,
            Model model)
            throws IOException {
        model.addAttribute("indice", indice);
        model.addAttribute("chave", chave);
        model.addAttribute("exemplos", EXAMPLES);
        if (!chave.isBlank()) {
            try {
                Engine.Search search = engine.search(indice, chave.strip());
                boolean numbers =
                        indice != Engine.Searchable.TEXT && indice != Engine.Searchable.KEYWORDS;
                model.addAttribute("procurada", search.key());
                model.addAttribute("caminho", visits(search, numbers));
                model.addAttribute("ids", search.ids());
            } catch (NumberFormatException e) {
                model.addAttribute("erro", "Esse índice procura por número.");
            }
        }
        if (pergunta != null) {
            HashLookup lookup = engine.lookupQuestion(pergunta);
            model.addAttribute("busca_hash", lookup);
            model.addAttribute("entradas", 1 << lookup.globalDepth());
            model.addAttribute("bits", lowBits(lookup.key(), lookup.globalDepth()));
        }
        model.addAttribute("arvores", trees());
        model.addAttribute("numeros", engine.stats());
        return "motor";
    }

    /**
     * @param chaves the operations so far, as in {@link TreeScript}
     * @param passo how many of them to run. Without it, all
     * @param nova a key to insert or remove after that step
     */
    @GetMapping("/motor/laboratorio")
    String lab(
            @RequestParam(defaultValue = TreeScript.GROWING) String chaves,
            @RequestParam(defaultValue = "3") int max,
            @RequestParam(required = false) Integer passo,
            @RequestParam(required = false) Integer nova,
            @RequestParam(defaultValue = "false") boolean remover,
            Model model)
            throws IOException {
        TreeScript script = TreeScript.parse(chaves, max).upTo(passo);
        if (nova != null) {
            TreeScript longer = script.then(remover ? -nova : nova);
            return "redirect:/motor/laboratorio?chaves=" + longer.text() + "&max=" + longer.maxKeys();
        }
        model.addAttribute("roteiro", script);
        model.addAttribute("crescendo", TreeScript.GROWING);
        model.addAttribute("encolhendo", TreeScript.SHRINKING);
        model.addAttribute("resultado", script.run());
        return "laboratorio";
    }

    private List<Tree> trees() throws IOException {
        List<Tree> trees = new ArrayList<>();
        for (Engine.Structure tree : engine.trees()) {
            trees.add(
                    new Tree(
                            tree.name(),
                            PURPOSES.get(tree.name()),
                            tree.entries(),
                            tree.height(),
                            tree.bytes() / 1024));
        }
        return trees;
    }

    private static List<Visit> visits(Engine.Search search, boolean numbers) {
        Comparator<String> order =
                numbers ? Comparator.comparingInt(Integer::parseInt) : Comparator.naturalOrder();
        List<Visit> visits = new ArrayList<>();
        for (TreeNode node : search.path()) {
            List<String> keys = node.keys();
            int place =
                    (int) keys.stream().filter(k -> order.compare(k, search.key()) < 0).count();
            int from = Math.max(0, place - KEYS_AROUND);
            int to = Math.min(keys.size(), place + KEYS_AROUND + 1);
            visits.add(
                    new Visit(
                            node.page(),
                            node.leaf(),
                            keys.size(),
                            from,
                            keys.subList(from, to).stream()
                                    .map(key -> new Key(key, key.equals(search.key())))
                                    .toList(),
                            keys.size() - to));
        }
        return visits;
    }

    private static String lowBits(int key, int count) {
        char[] bits = new char[count];
        for (int i = 0; i < count; i++) {
            bits[count - 1 - i] = (key >> i & 1) == 1 ? '1' : '0';
        }
        return new String(bits);
    }
}
