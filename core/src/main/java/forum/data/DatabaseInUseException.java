package forum.data;

import java.io.IOException;
import java.nio.file.Path;

/** Another running program has the data folder open. */
public final class DatabaseInUseException extends IOException {

    private static final long serialVersionUID = 1L;

    DatabaseInUseException(Path folder) {
        super("The folder " + folder + " is being used by another program");
    }
}
