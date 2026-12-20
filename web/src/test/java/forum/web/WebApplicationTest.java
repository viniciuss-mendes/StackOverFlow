package forum.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import forum.domain.Question;
import forum.service.ForumException;
import forum.service.ForumService;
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

    @Test
    void visitorsReadAndSearchButDoNotPost() throws Exception {
        web.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(startsWith("<!DOCTYPE html>")))
                .andExpect(content().string(containsString("Como ordenar uma lista")))
                .andExpect(content().string(containsString("Criar conta")));
        web.perform(get("/").param("busca", "java;ordenação"))
                .andExpect(content().string(containsString("Como ordenar uma lista")))
                .andExpect(content().string(not(containsString("HashMap"))));
        web.perform(get("/perguntas/3"))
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
        web.perform(post("/perguntas/3/respostas").with(csrf()).param("texto", "Oi"))
                .andExpect(redirectedUrl("/entrar"));
    }

    @Test
    void asksAnswersCommentsAndVotes() throws Exception {
        MockHttpSession ana = signIn("ana@example.com");
        String url =
                web.perform(
                                form("/perguntas/nova", ana)
                                        .param("texto", "O que é <script>alert(1)</script>?\nDetalhe")
                                        .param("palavras", "html"))
                        .andReturn()
                        .getResponse()
                        .getRedirectedUrl();
        int id = Integer.parseInt(url.substring(url.lastIndexOf('/') + 1));

        MockHttpSession bruno = signIn("BRUNO@example.com");
        web.perform(form(url + "/respostas", bruno).param("texto", "Uma resposta"))
                .andExpect(redirectedUrl(url));
        int answer = forum.answersTo(id).get(0).id();
        web.perform(
                form(url + "/comentarios", ana)
                        .param("resposta", "" + answer)
                        .param("texto", "Um comentário"));
        web.perform(
                form(url + "/votos", ana).param("resposta", "" + answer).param("positivo", "true"));
        web.perform(form(url + "/votos", bruno).param("positivo", "false"));
        web.perform(form(url + "/votos", bruno).param("positivo", "false"))
                .andExpect(flash().attribute("erro", "Você já votou aqui."));

        assertEquals(1, forum.answersTo(id).get(0).score());
        assertEquals(-1, forum.question(id).score());
        web.perform(get(url).session(bruno))
                .andExpect(content().string(containsString("&lt;script&gt;")))
                .andExpect(content().string(not(containsString("<script"))))
                .andExpect(content().string(containsString("Um comentário")));
    }

    @Test
    void onlyTheAuthorEditsAndArchives() throws Exception {
        Question question = forum.ask(1, "Texto original", "java");
        String url = "/perguntas/" + question.id();
        MockHttpSession ana = signIn("ana@example.com");
        MockHttpSession carla = signIn("carla@example.com");

        web.perform(get(url).session(carla))
                .andExpect(content().string(not(containsString(url + "/arquivar"))));
        web.perform(form(url + "/editar", carla).param("texto", "X").param("palavras", "x"))
                .andExpect(flash().attribute("erro", "Só quem escreveu pode alterar."));
        web.perform(form(url + "/arquivar", carla))
                .andExpect(flash().attribute("erro", "Só quem escreveu pode alterar."));
        assertEquals("Texto original", forum.question(question.id()).text());

        web.perform(get(url).session(ana))
                .andExpect(content().string(containsString(url + "/arquivar")));
        web.perform(form(url + "/editar", ana).param("texto", "Novo").param("palavras", "java"));
        assertEquals("Novo", forum.question(question.id()).text());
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
        web.perform(
                        post("/cadastro")
                                .with(csrf())
                                .param("nome", "Davi")
                                .param("email", "davi@example.com")
                                .param("senha", DemoData.PASSWORD))
                .andExpect(redirectedUrl("/entrar"));

        MockHttpSession davi = signIn("davi@example.com");
        web.perform(form("/senha", davi).param("atual", "errada").param("nova", "nova-senha"))
                .andExpect(content().string(containsString("Senha atual incorreta.")));
        web.perform(
                        form("/senha", davi)
                                .param("atual", DemoData.PASSWORD)
                                .param("nova", "nova-senha"))
                .andExpect(redirectedUrl("/"));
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

        web.perform(post("/perguntas/2/votos").session(ana).param("positivo", "true"))
                .andExpect(status().isForbidden());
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
        web.perform(get("/perguntas/abc")).andExpect(status().isBadRequest());
        web.perform(get("/").param("busca", ";"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Informe pelo menos uma palavra-chave.")));
    }
}
