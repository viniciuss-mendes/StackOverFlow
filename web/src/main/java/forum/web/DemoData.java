package forum.web;

import forum.data.ForumDatabase;
import forum.domain.Answer;
import forum.domain.Question;
import forum.service.AccountService;
import forum.service.ForumService;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** Sample accounts and questions, to try the forum without typing everything first. */
final class DemoData {

    static final String PASSWORD = "demo-1234";

    private final AccountService accounts;
    private final ForumDatabase database;
    private final MovingClock clock = new MovingClock();
    private final ForumService forum;

    DemoData(AccountService accounts, ForumDatabase database) {
        this.accounts = accounts;
        this.database = database;
        this.forum = new ForumService(database, clock);
    }

    void fillWhenEmpty() throws IOException {
        if (database.read(() -> database.user(1)).isPresent()) {
            return;
        }
        int ana = register("Ana", "ana@example.com");
        int bruno = register("Bruno", "bruno@example.com");
        int carla = register("Carla", "carla@example.com");

        clock.daysAgo(40);
        Question sort =
                forum.ask(
                        ana,
                        """
                        Como ordenar uma lista de objetos por um campo?

                        Tenho uma `List<Produto>` e preciso ordenar pelo preço, do menor para o maior:

                        ```java
                        record Produto(String nome, double preco) {}
                        ```

                        O `Collections.sort` reclama que `Produto` não é `Comparable`.
                        """,
                        "java;coleções;ordenação");
        Answer bubble =
                forum.answer(carla, sort.id(), "Dá para fazer um *bubble sort* na mão, com dois laços.");
        Answer comparator =
                forum.answer(
                        bruno,
                        sort.id(),
                        """
                        Passe um `Comparator` para o `sort`:

                        ```java
                        produtos.sort(Comparator.comparingDouble(Produto::preco));
                        ```

                        Para desempatar pelo nome, acrescente `.thenComparing(Produto::nome)`.
                        """);
        forum.comment(bruno, bubble.target(), "Funciona, mas fica lento com listas grandes.");
        forum.comment(ana, comparator.target(), "Funcionou, obrigada!");
        forum.vote(bruno, bubble.target(), -1);
        forum.vote(ana, comparator.target(), 1);
        forum.vote(carla, comparator.target(), 1);
        forum.vote(bruno, sort.target(), 1);
        forum.accept(ana, comparator.id());

        clock.daysAgo(33);
        Question undo =
                forum.ask(
                        bruno,
                        """
                        Como desfazer o último commit sem perder as alterações?

                        Esqueci um arquivo. Ainda não enviei nada para o servidor.
                        """,
                        "git");
        Answer reset =
                forum.answer(
                        ana,
                        undo.id(),
                        """
                        ```
                        git reset --soft HEAD~1
                        ```

                        As alterações continuam preparadas para o próximo commit. Se for só para incluir o
                        arquivo, `git commit --amend` resolve em um passo.
                        """);
        forum.vote(bruno, reset.target(), 1);
        forum.vote(carla, reset.target(), 1);
        forum.accept(bruno, reset.id());

        clock.daysAgo(26);
        Question maps =
                forum.ask(
                        carla,
                        """
                        Qual a diferença entre HashMap e TreeMap?

                        Os dois guardam pares de chave e valor. Quando vale a pena usar um ou outro?
                        """,
                        "java;coleções");
        Answer tree =
                forum.answer(
                        ana,
                        maps.id(),
                        """
                        O `HashMap` encontra uma chave em tempo constante, mas não mantém ordem nenhuma. O
                        `TreeMap` leva tempo proporcional ao logaritmo do tamanho e mantém as chaves
                        ordenadas.

                        - Só precisa encontrar pela chave: `HashMap`.
                        - Precisa percorrer em ordem, ou buscar um intervalo: `TreeMap`.
                        - Precisa da ordem em que foram inseridas: `LinkedHashMap`.
                        """);
        forum.vote(carla, tree.target(), 1);
        forum.vote(bruno, maps.target(), 1);

        clock.daysAgo(19);
        Question indexes =
                forum.ask(
                        ana,
                        """
                        Por que um índice deixa a consulta mais rápida e a gravação mais lenta?

                        Criei índices em todas as colunas de uma tabela, e os `INSERT` ficaram bem mais
                        demorados.
                        """,
                        "banco-de-dados;sql;índices");
        Answer pages =
                forum.answer(
                        bruno,
                        indexes.id(),
                        """
                        Um índice é outra estrutura, quase sempre uma árvore B+, guardada ao lado da tabela.

                        1. Na consulta, o banco desce poucos níveis da árvore em vez de ler a tabela inteira.
                        2. Na gravação, precisa alterar a tabela **e cada um dos índices**.

                        Crie só os que as suas consultas usam. O `EXPLAIN` mostra quais são.
                        """);
        forum.comment(carla, pages.target(), "E apague os que nenhuma consulta usa.");
        forum.vote(ana, pages.target(), 1);
        forum.vote(carla, pages.target(), 1);
        forum.vote(carla, indexes.target(), 1);
        forum.accept(ana, pages.id());

        clock.daysAgo(12);
        Question nulls =
                forum.ask(
                        bruno,
                        """
                        Quando usar Optional em vez de devolver null?

                        Vi código com `Optional` até nos campos da classe e nos parâmetros. Isso é recomendado?
                        """,
                        "java;boas-práticas");
        Answer optional =
                forum.answer(
                        carla,
                        nulls.id(),
                        """
                        > Isso é recomendado?

                        Não. Ele foi feito para o **retorno** de métodos que podem não achar nada, porque
                        obriga quem chama a pensar nesse caso. Em parâmetros, prefira duas versões do método.
                        """);
        forum.vote(ana, optional.target(), 1);
        forum.vote(ana, nulls.target(), 1);

        clock.daysAgo(8);
        Question center =
                forum.ask(
                        carla,
                        """
                        Como centralizar um elemento na vertical e na horizontal?

                        O `text-align: center` só resolve metade do problema.
                        """,
                        "css;html");
        Answer grid =
                forum.answer(
                        bruno,
                        center.id(),
                        """
                        No elemento de fora:

                        ```css
                        .pai {
                          display: grid;
                          place-items: center;
                        }
                        ```

                        Ele precisa ter altura, ou não há espaço para centralizar.
                        """);
        forum.vote(carla, grid.target(), 1);
        forum.accept(carla, grid.id());

        clock.daysAgo(4);
        Question conflict =
                forum.ask(
                        ana,
                        """
                        Como resolver um conflito de merge no git?

                        Juntei duas branches, e o arquivo ficou cheio de `<<<<<<<` e `>>>>>>>`.
                        """,
                        "git;merge");
        forum.answer(
                carla,
                conflict.id(),
                "Edite cada trecho marcado até ficar como deve, apague as marcas e rode `git add` no"
                        + " arquivo. Depois, `git commit` termina o merge.");

        clock.daysAgo(1);
        Question threads =
                forum.ask(
                        carla,
                        """
                        Duas threads somam no mesmo contador e o resultado sai errado

                        Cada uma soma 1.000 vezes, mas o total quase nunca dá 2.000:

                        ```java
                        static int total;

                        static void somar() {
                            for (int i = 0; i < 1_000; i++) total++;
                        }
                        ```
                        """,
                        "java;threads");
        forum.vote(ana, threads.target(), 1);
        forum.vote(bruno, threads.target(), 1);
        forum.comment(bruno, threads.target(), "Os dois métodos rodam ao mesmo tempo?");

        clock.daysAgo(0);
        forum.ask(
                bruno,
                """
                Como ler um arquivo grande sem carregar tudo na memória?

                É um arquivo de log de 8 GB, e só preciso das linhas com a palavra `ERROR`.
                """,
                "java;arquivos");
    }

    private int register(String name, String email) throws IOException {
        return accounts.register(name, email, PASSWORD.toCharArray()).id();
    }

    /** Spreads the samples over the last weeks. */
    private static final class MovingClock extends Clock {
        private final Instant start = Instant.now();
        private Instant now = start;

        private void daysAgo(int days) {
            now = start.minus(Duration.ofDays(days));
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
