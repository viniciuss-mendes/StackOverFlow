package forum.web;

import forum.domain.Answer;
import forum.domain.Question;
import forum.service.AccountService;
import forum.service.ForumService;
import java.io.IOException;

/** Sample accounts and questions, to try the forum without typing everything first. */
final class DemoData {

    static final String PASSWORD = "demo-1234";

    private final AccountService accounts;
    private final ForumService forum;

    DemoData(AccountService accounts, ForumService forum) {
        this.accounts = accounts;
        this.forum = forum;
    }

    void fillWhenEmpty() throws IOException {
        if (accounts.signIn("ana@example.com", PASSWORD.toCharArray()).isPresent()
                || !forum.latest(1).isEmpty()) {
            return;
        }
        int ana = register("Ana", "ana@example.com");
        int bruno = register("Bruno", "bruno@example.com");
        int carla = register("Carla", "carla@example.com");

        forum.ask(
                carla,
                "Qual a diferença entre HashMap e TreeMap?\n\nOs dois guardam pares de chave e valor."
                        + " Quando vale a pena usar um ou outro?",
                "java;coleções");
        Question git =
                forum.ask(
                        bruno,
                        "Como desfazer o último commit sem perder as alterações?\n\n"
                                + "Ainda não enviei para o servidor.",
                        "git");
        Question sort =
                forum.ask(
                        ana,
                        "Como ordenar uma lista de objetos por um campo?\n\n"
                                + "Tenho uma List<Produto> e preciso ordenar pelo preço:\n\n"
                                + "record Produto(String nome, double preco) {}",
                        "java;coleções;ordenação");

        forum.answer(ana, git.id(), "git reset --soft HEAD~1\n\nAs alterações continuam preparadas.");
        Answer weak = forum.answer(carla, sort.id(), "Dá para fazer um bubble sort na mão.");
        Answer good =
                forum.answer(
                        bruno,
                        sort.id(),
                        "Use um Comparator:\n\n"
                                + "produtos.sort(Comparator.comparingDouble(Produto::preco));");
        forum.comment(ana, good.target(), "Funcionou, obrigada!");
        forum.comment(bruno, sort.target(), "Crescente ou decrescente?");
        forum.vote(ana, good.target(), true);
        forum.vote(carla, good.target(), true);
        forum.vote(bruno, weak.target(), false);
        forum.vote(bruno, sort.target(), true);
    }

    private int register(String name, String email) throws IOException {
        return accounts.register(name, email, PASSWORD.toCharArray()).id();
    }
}
