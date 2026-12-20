package forum.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import forum.domain.Question;
import forum.service.ForumException;
import forum.service.ForumService;
import jakarta.servlet.http.Cookie;
import java.nio.file.Path;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The whole application over the demo data, whose ids are known: Ana is 1, Bruno 2, Carla 3. */
@SpringBootTest(properties = "forum.demo=true")
@AutoConfigureMockMvc
@DirtiesContext // Closes the files, so that Windows can delete the folder.
class WebApplicationTest {

    @TempDir static Path folder;

    @Autowired private MockMvc web;
    @Autowired private ForumService forum;

    @DynamicPropertySource
    static void dataFolder(DynamicPropertyRegistry properties) {
        properties.add("forum.data", folder::toString);
    }

    private MockHttpSession signIn(String email) throws Exception {
        return (MockHttpSession)
                web.perform(
                                post("/entrar")
                                        .with(csrf())
                                        .param("email", email)
                                        .param("senha", DemoData.PASSWORD))
                        .andExpect(redirectedUrl("/"))
                        .andReturn()
                        .getRequest()
                        .getSession();
    }

    private static MockHttpServletRequestBuilder form(String url, MockHttpSession session) {
        return post(url).with(csrf()).session(session);
    }

    private static MockHttpServletRequestBuilder edit(
            String url, MockHttpSession session, String title, String details) {
        return form(url + "/editar", session).param("titulo", title).param("texto", details);
    }

    @Test
    void visitorsReadAndSearchButDoNotPost() throws Exception {
        web.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(startsWith("<!DOCTYPE html>")))
                .andExpect(content().string(containsString("Como ordenar uma lista")))
                .andExpect(content().string(containsString("Criar conta")));
        web.perform(get("/busca").param("q", "[java] ordenar listas"))
                .andExpect(content().string(containsString("<mark>ordenar</mark>")))
                .andExpect(content().string(not(containsString("git reset"))));
        web.perform(get("/perguntas/1"))
                .andExpect(status().isOk())
                .andExpect(content().string(startsWith("<!DOCTYPE html>")))
                .andExpect(
                        content().string(
                                        containsString(
                                                "<title>Como ordenar uma lista de objetos por um campo?")))
                .andExpect(content().string(containsString("Funcionou, obrigada!")))
                .andExpect(content().string(not(containsString("Publicar resposta"))));

        for (String page : new String[] {"/perguntas/nova", "/minhas", "/senha"}) {
            web.perform(get(page)).andExpect(redirectedUrl("/entrar"));
        }
        web.perform(post("/perguntas/1/respostas").with(csrf()).param("texto", "Oi"))
                .andExpect(redirectedUrl("/entrar"));
    }

    @Test
    void asksAnswersCommentsVotesAndAccepts() throws Exception {
        MockHttpSession ana = signIn("ana@example.com");
        String url =
                web.perform(
                                form("/perguntas/nova", ana)
                                        .param("titulo", "O que é <script>alert(1)</script>?")
                                        .param("texto", "Com **detalhes** e <script>alert(2)</script>")
                                        .param("palavras", "html"))
                        .andReturn()
                        .getResponse()
                        .getRedirectedUrl();
        int id = Integer.parseInt(url.substring(url.lastIndexOf('/') + 1));

        MockHttpSession bruno = signIn("BRUNO@example.com");
        web.perform(form(url + "/respostas", bruno).param("texto", "Uma resposta"))
                .andExpect(redirectedUrlPattern(url + "#resposta-*"));
        int answer = forum.answersTo(id).get(0).id();
        String place = url + "#resposta-" + answer;
        web.perform(
                        form(url + "/comentarios", ana)
                                .param("resposta", "" + answer)
                                .param("texto", "Um comentário"))
                .andExpect(redirectedUrl(place));
        web.perform(form(url + "/votos", ana).param("resposta", "" + answer).param("valor", "1"))
                .andExpect(redirectedUrl(place));
        web.perform(form(url + "/votos", bruno).param("valor", "1"));
        web.perform(form(url + "/votos", bruno).param("valor", "-1"));
        web.perform(form(url + "/votos", ana).param("valor", "1"))
                .andExpect(flash().attribute("erro", "Não dá para votar no que você escreveu."));
        web.perform(form(url + "/respostas/" + answer + "/aceitar", bruno))
                .andExpect(
                        flash().attribute("erro", "Só quem perguntou pode aceitar uma resposta."));
        web.perform(form(url + "/respostas/" + answer + "/aceitar", ana))
                .andExpect(redirectedUrl(place));

        assertEquals(1, forum.answersTo(id).get(0).score());
        assertEquals(-1, forum.question(id).score());
        assertEquals(answer, forum.question(id).acceptedAnswerId());
        web.perform(get(url).session(bruno))
                .andExpect(content().string(containsString("&lt;script&gt;alert(2)")))
                .andExpect(content().string(containsString("<strong>detalhes</strong>")))
                .andExpect(content().string(not(containsString("<script"))))
                .andExpect(content().string(containsString("Resposta aceita")))
                .andExpect(content().string(containsString("Um comentário")));
    }

    @Test
    void previewsAQuestionWithoutPublishingIt() throws Exception {
        MockHttpSession ana = signIn("ana@example.com");
        int newest = forum.latest(Integer.MAX_VALUE, 1, false).get(0).id();

        web.perform(
                        form("/perguntas/nova", ana)
                                .param("titulo", "Rascunho")
                                .param("texto", "Um `trecho`")
                                .param("palavras", "java")
                                .param("previa", "true"))
                .andExpect(content().string(containsString("<code>trecho</code>")))
                .andExpect(content().string(containsString("value=\"Rascunho\"")));
        assertEquals(newest, forum.latest(Integer.MAX_VALUE, 1, false).get(0).id());

        web.perform(
                        form("/perguntas/nova", ana)
                                .param("titulo", " ")
                                .param("texto", "Sem título")
                                .param("palavras", "java"))
                .andExpect(content().string(containsString("Escreva um título.")));
    }

    @Test
    void onlyTheAuthorEditsAndArchives() throws Exception {
        Question question = forum.ask(1, "Texto original", "java");
        String url = "/perguntas/" + question.id();
        MockHttpSession ana = signIn("ana@example.com");
        MockHttpSession carla = signIn("carla@example.com");

        web.perform(get(url).session(carla))
                .andExpect(content().string(not(containsString(url + "/arquivar"))));
        web.perform(edit(url, carla, "X", "").param("palavras", "x"))
                .andExpect(flash().attribute("erro", "Só quem escreveu pode alterar."));
        web.perform(form(url + "/arquivar", carla))
                .andExpect(flash().attribute("erro", "Só quem escreveu pode alterar."));
        assertEquals("Texto original", forum.question(question.id()).text());

        web.perform(get(url).session(ana))
                .andExpect(content().string(containsString(url + "/arquivar")));
        web.perform(edit(url, ana, "Novo", "Mais detalhes").param("palavras", "java"));
        assertEquals("Novo\n\nMais detalhes", forum.question(question.id()).text());
        web.perform(form(url + "/arquivar", ana)).andExpect(redirectedUrl("/minhas"));
        Assertions.assertThrows(ForumException.class, () -> forum.question(question.id()));
        web.perform(get("/minhas").session(ana))
                .andExpect(content().string(containsString("arquivada")));
        web.perform(get(url)).andExpect(status().isNotFound());
    }

    @Test
    void registersAndChangesThePassword() throws Exception {
        web.perform(
                        post("/cadastro")
                                .with(csrf())
                                .param("nome", "Davi")
                                .param("email", "ana@example.com")
                                .param("senha", DemoData.PASSWORD))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("E-mail já cadastrado.")))
                .andExpect(content().string(containsString("value=\"Davi\"")));
        MockHttpSession davi =
                (MockHttpSession)
                        web.perform(
                                post("/cadastro")
                                        .with(csrf())
                                        .param("nome", "Davi")
                                        .param("email", "davi@example.com")
                                        .param("senha", DemoData.PASSWORD))
                        .andExpect(redirectedUrl("/"))
                        .andReturn()
                        .getRequest()
                        .getSession();
        MockHttpSession elsewhere = signIn("davi@example.com");
        web.perform(form("/senha", davi).param("atual", "errada").param("nova", "nova-senha"))
                .andExpect(content().string(containsString("Senha atual incorreta.")));
        web.perform(
                        form("/senha", davi)
                                .param("atual", DemoData.PASSWORD)
                                .param("nova", "nova-senha"))
                .andExpect(redirectedUrl("/"));
        web.perform(get("/minhas").session(davi)).andExpect(status().isOk());
        web.perform(get("/minhas").session(elsewhere)).andExpect(redirectedUrl("/entrar?expirou"));
        web.perform(
                        post("/entrar")
                                .with(csrf())
                                .param("email", "davi@example.com")
                                .param("senha", DemoData.PASSWORD))
                .andExpect(redirectedUrl("/entrar?erro"));
    }

    @Test
    void refusesFormsFromOtherSites() throws Exception {
        MockHttpSession ana = signIn("ana@example.com");

        web.perform(post("/perguntas/2/votos").session(ana).param("valor", "1"))
                .andExpect(redirectedUrl("/entrar?vencido"));
        assertEquals(0, forum.voteOf(1, forum.question(2).target()));
        web.perform(post("/cadastro").param("nome", "Eva"))
                .andExpect(redirectedUrl("/cadastro?vencido"));
        web.perform(get("/cadastro").param("vencido", ""))
                .andExpect(content().string(containsString("aberto por tempo demais")));
        web.perform(get("/"))
                .andExpect(
                        header().string(
                                        "Content-Security-Policy",
                                        containsString("default-src 'none'")));
    }

    @Test
    void showsAPageForWhatDoesNotExist() throws Exception {
        web.perform(get("/perguntas/9999"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("não está mais disponível")));
        web.perform(get("/pessoas/9999")).andExpect(status().isNotFound());
        web.perform(get("/perguntas/abc")).andExpect(status().isBadRequest());
        web.perform(get("/busca").param("q", ";"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Escreva pelo menos uma palavra para buscar.")));
    }

    @Test
    void makesWhoeverGuessesPasswordsWait() throws Exception {
        for (int i = 0; i < SignInLimiter.MAX_FAILURES; i++) {
            attempt("carla@example.com").andExpect(redirectedUrl("/entrar?erro"));
        }
        attempt("carla@example.com").andExpect(redirectedUrl("/entrar?espere"));
        // Others are not affected.
        attempt("ninguem@example.com").andExpect(redirectedUrl("/entrar?erro"));
    }

    /** With a wrong password, from an address that no other test uses. */
    private ResultActions attempt(String email) throws Exception {
        return web.perform(
                post("/entrar")
                        .with(csrf())
                        .with(
                                request -> {
                                    request.setRemoteAddr("192.0.2.1");
                                    return request;
                                })
                        .param("email", email)
                        .param("senha", "senha-errada"));
    }

    @Test
    void remembersTheThemeAndOnlyReturnsToThisSite() throws Exception {
        web.perform(post("/tema").param("tema", "escuro").param("voltar", "/palavras"))
                .andExpect(header().string("Location", "/palavras"))
                .andExpect(header().string("Set-Cookie", startsWith("tema=escuro;")));
        web.perform(get("/palavras").cookie(new Cookie("tema", "escuro")))
                .andExpect(content().string(containsString("data-tema=\"escuro\"")));
        for (String elsewhere : new String[] {"//example.com", "/\\example.com", "https://a.com"}) {
            web.perform(post("/tema").param("tema", "claro").param("voltar", elsewhere))
                    .andExpect(header().string("Location", "/"));
        }
    }

    /** A session that starts while the page is being sent is an error. */
    @Test
    void readingStartsNoSession() throws Exception {
        for (String page : new String[] {"/", "/busca?q=java", "/perguntas/1", "/motor"}) {
            assertNull(web.perform(get(page)).andReturn().getRequest().getSession(false), page);
        }
    }

    @Test
    void showsPeopleAndKeywords() throws Exception {
        web.perform(get("/pessoas/2"))
                .andExpect(content().string(containsString("Como desfazer o último commit")))
                .andExpect(content().string(not(containsString("bruno@example.com"))));
        web.perform(get("/palavras"))
                .andExpect(content().string(containsString("/busca?q=%5Bjava%5D")));
        web.perform(get("/").param("abertas", "true"))
                .andExpect(content().string(containsString("Como ler um arquivo grande")))
                .andExpect(content().string(not(containsString("Como ordenar uma lista"))));
    }

    @Test
    void showsHowTheIndexesFindThings() throws Exception {
        web.perform(get("/motor").param("chave", "Listas").param("pergunta", "1"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<mark>lista</mark>")))
                .andExpect(content().string(containsString("questions.db")))
                .andExpect(content().string(not(containsString("example.com"))));
        web.perform(get("/motor").param("indice", "ANSWERS_BY_QUESTION").param("chave", "x"))
                .andExpect(content().string(containsString("Esse índice procura por número.")));
        web.perform(get("/motor").param("pergunta", "9999"))
                .andExpect(content().string(containsString("a pergunta não existe")));
        web.perform(get("/motor/laboratorio"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<svg")));
        web.perform(
                        get("/motor/laboratorio")
                                .param("chaves", "10,20,30")
                                .param("passo", "2")
                                .param("nova", "10")
                                .param("remover", "true"))
                .andExpect(redirectedUrl("/motor/laboratorio?chaves=10,20,-10&max=3"));
    }
}
