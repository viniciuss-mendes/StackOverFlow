package forum.web;

import forum.data.DatabaseInUseException;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Explains the failure in the log, in place of a stack trace. */
class DatabaseInUseAnalyzer extends AbstractFailureAnalyzer<DatabaseInUseException> {

    @Override
    protected FailureAnalysis analyze(Throwable root, DatabaseInUseException cause) {
        return new FailureAnalysis(
                cause.getMessage(),
                "Close the other copy, or choose another folder with --forum.data=<folder>",
                cause);
    }
}
