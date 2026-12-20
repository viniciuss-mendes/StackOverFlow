package forum.web;

import forum.data.ForumDatabase;
import forum.service.AccountService;
import forum.service.ForumService;
import forum.service.PasswordHasher;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Creates the core objects, which know nothing about Spring. */
@Configuration
class ForumConfiguration {

    @Bean
    ForumDatabase database(@Value("${forum.data}") Path folder) throws IOException {
        return new ForumDatabase(folder);
    }

    @Bean
    AccountService accounts(ForumDatabase database) {
        return new AccountService(database, new PasswordHasher());
    }

    @Bean
    ForumService forum(ForumDatabase database) {
        return new ForumService(database, Clock.systemUTC());
    }

    /** Runs before the server starts, so that nobody sees the forum half filled. */
    @Bean
    @ConditionalOnProperty("forum.demo")
    InitializingBean demoData(AccountService accounts, ForumDatabase database) {
        return () -> new DemoData(accounts, database).fillWhenEmpty();
    }
}
