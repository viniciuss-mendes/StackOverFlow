package forum.cli;

import forum.domain.Answer;
import forum.domain.Question;
import forum.domain.Target;
import forum.service.ForumException;
import forum.service.ForumService;
import java.io.IOException;
import java.util.List;

/** What a signed-in user does with questions and answers. */
final class QuestionScreens {

    private static final int MAX_RESULTS = 20;

    private final Terminal terminal;
    private final ForumService forum;
    private final PostPrinter printer;
    private final int userId;

    QuestionScreens(Terminal terminal, ForumService forum, PostPrinter printer, int userId) {
        this.terminal = terminal;
        this.forum = forum;
        this.printer = printer;
        this.userId = userId;
    }

    void ask() throws IOException {
        String text = terminal.ask("\nPergunta");
        String keywords = terminal.ask("Palavras-chave, separadas por ponto e vírgula (;)");
        if (terminal.confirm("Publicar a pergunta?")) {
            forum.ask(userId, text, keywords);
            terminal.print("Pergunta publicada.");
        }
    }

    void search() throws IOException {
        String query = terminal.ask("\nBusca (para filtrar por palavra-chave, use colchetes: [java])");
        ForumService.Results results = forum.search(query, 0, MAX_RESULTS);
        List<Question> found = results.questions();
        if (found.isEmpty()) {
            terminal.print("Nenhuma pergunta encontrada.");
            return;
        }
        if (results.total() > found.size()) {
            terminal.print("As " + found.size() + " melhores de " + results.total() + ":");
        }
        printer.list(found);
        int number = terminal.askNumber("Abrir a pergunta (0 para voltar)", found.size());
        if (number > 0) {
            open(found.get(number - 1).id());
        }
    }

    void manageOwn() throws IOException {
        List<Question> questions = forum.questionsBy(userId);
        if (questions.isEmpty()) {
            terminal.print("Você ainda não fez perguntas.");
            return;
        }
        terminal.print("\nMINHAS PERGUNTAS");
        printer.list(questions);
        int number = terminal.askNumber("Escolha uma pergunta (0 para voltar)", questions.size());
        if (number == 0) {
            return;
        }
        Question question = questions.get(number - 1);
        if (!question.active()) {
            terminal.print("Perguntas arquivadas não podem ser alteradas.");
            return;
        }
        List<String> options = List.of("Abrir", "Alterar", "Arquivar");
        switch (terminal.choose(question.title(), options, "Voltar")) {
            case 1 -> open(question.id());
            case 2 -> edit(question);
            case 3 -> {
                if (terminal.confirm("Arquivar? Não dá para desfazer.")) {
                    forum.archiveQuestion(userId, question.id());
                    terminal.print("Pergunta arquivada.");
                }
            }
            default -> {
                // Back to the previous menu.
            }
        }
    }

    private void edit(Question question) throws IOException {
        String text = terminal.ask("Nova pergunta");
        String keywords = terminal.ask("Novas palavras-chave (Enter mantém as atuais)");
        if (terminal.confirm("Salvar a alteração?")) {
            forum.editQuestion(userId, question.id(), text, keywords);
            terminal.print("Pergunta alterada.");
        }
    }

    private void open(int questionId) throws IOException {
        while (true) {
            // Read again after every action, so the page always shows the current state.
            Question question = forum.question(questionId);
            List<Answer> answers = forum.answersTo(questionId);
            printer.page(question, answers);
            int option =
                    terminal.choose(
                            "PERGUNTA",
                            List.of(
                                    "Responder",
                                    "Comentar",
                                    "Votar",
                                    "Alterar ou arquivar resposta",
                                    "Aceitar uma resposta"),
                            "Voltar");
            if (option == 0) {
                return;
            }
            try {
                switch (option) {
                    case 1 -> answer(question);
                    case 2 -> comment(question, answers);
                    case 3 -> vote(question, answers);
                    case 4 -> manageAnswer(answers);
                    default -> accept(question, answers);
                }
            } catch (ForumException e) {
                terminal.print(e.getMessage());
            }
        }
    }

    private void answer(Question question) throws IOException {
        String text = terminal.ask("Resposta");
        if (terminal.confirm("Publicar a resposta?")) {
            forum.answer(userId, question.id(), text);
            terminal.print("Resposta publicada.");
        }
    }

    private void comment(Question question, List<Answer> answers) throws IOException {
        Target target = chooseTarget(question, answers);
        String text = terminal.ask("Comentário");
        if (terminal.confirm("Publicar o comentário?")) {
            forum.comment(userId, target, text);
            terminal.print("Comentário publicado.");
        }
    }

    private void vote(Question question, List<Answer> answers) throws IOException {
        Target target = chooseTarget(question, answers);
        int current = forum.voteOf(userId, target);
        if (current != 0) {
            terminal.print("Seu voto atual: " + (current > 0 ? "gostei." : "não gostei."));
        }
        List<String> options = List.of("Gostei", "Não gostei", "Retirar o voto");
        int option = terminal.choose("SEU VOTO", options, "Cancelar");
        if (option > 0) {
            forum.vote(userId, target, option == 1 ? 1 : option == 2 ? -1 : 0);
            terminal.print(option == 3 ? "Voto retirado." : "Voto registrado.");
        }
    }

    private void accept(Question question, List<Answer> answers) throws IOException {
        if (answers.isEmpty()) {
            terminal.print("Ainda não há respostas para aceitar.");
            return;
        }
        int number = terminal.askNumber("Número da resposta (0 para voltar)", answers.size());
        if (number > 0) {
            Answer answer = answers.get(number - 1);
            forum.accept(userId, answer.id());
            terminal.print(
                    answer.id() == question.acceptedAnswerId()
                            ? "A resposta não está mais aceita."
                            : "Resposta aceita.");
        }
    }

    /** Asks for the number of an answer. Zero means the question itself. */
    private Target chooseTarget(Question question, List<Answer> answers) {
        if (answers.isEmpty()) {
            return question.target();
        }
        int number =
                terminal.askNumber("Número da resposta (0 para a própria pergunta)", answers.size());
        return number == 0 ? question.target() : answers.get(number - 1).target();
    }

    private void manageAnswer(List<Answer> answers) throws IOException {
        List<Answer> own = answers.stream().filter(a -> a.authorId() == userId).toList();
        if (own.isEmpty()) {
            terminal.print("Você não tem respostas nesta pergunta.");
            return;
        }
        List<String> texts = own.stream().map(Answer::summary).toList();
        int number = terminal.choose("SUAS RESPOSTAS", texts, "Voltar");
        if (number == 0) {
            return;
        }
        Answer answer = own.get(number - 1);
        switch (terminal.choose(answer.summary(), List.of("Alterar", "Arquivar"), "Voltar")) {
            case 1 -> {
                forum.editAnswer(userId, answer.id(), terminal.ask("Nova resposta"));
                terminal.print("Resposta alterada.");
            }
            case 2 -> {
                if (terminal.confirm("Arquivar? Não dá para desfazer.")) {
                    forum.archiveAnswer(userId, answer.id());
                    terminal.print("Resposta arquivada.");
                }
            }
            default -> {
                // Back to the question.
            }
        }
    }
}
