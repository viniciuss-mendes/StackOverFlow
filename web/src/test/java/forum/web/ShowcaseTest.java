package forum.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"forum.demo=true", "forum.showcase=true"})
@AutoConfigureMockMvc
@DirtiesContext
class ShowcaseTest {

    @TempDir static Path folder;

    @Autowired private MockMvc web;

    @DynamicPropertySource
    static void dataFolder(DynamicPropertyRegistry properties) {
        properties.add("forum.data", folder::toString);
    }

    @Test
    void hasNothingThatNeedsAServer() throws Exception {
        for (String page :
                new String[] {"/", "/perguntas/1", "/pessoas/1", "/motor", "/motor/laboratorio"}) {
            web.perform(get(page))
                    .andExpect(content().string(containsString("cópia só para leitura")))
                    .andExpect(content().string(not(containsString("<form"))))
                    .andExpect(content().string(not(containsString("/entrar"))));
        }
    }
}
