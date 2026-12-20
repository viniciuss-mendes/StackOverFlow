package forum.cli;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.util.List;

/** Line-based input and output. Every question goes through here, so input is read in one way. */
public final class Terminal {

    private final BufferedReader in;
    private final PrintWriter out;
    private final Console console;

    /** A terminal over any input and output. Passwords are echoed. */
    public Terminal(Reader in, PrintWriter out) {
        this(in, out, null);
    }

    private Terminal(Reader in, PrintWriter out, Console console) {
        this.in = new BufferedReader(in);
        this.out = out;
        this.console = console;
    }

    /** The real console when there is one, which hides passwords. Otherwise, standard input. */
    public static Terminal system() {
        Console console = System.console();
        if (console != null) {
            return new Terminal(console.reader(), console.writer(), console);
        }
        return new Terminal(
                new InputStreamReader(System.in, Charset.defaultCharset()),
                new PrintWriter(System.out, true));
    }

    public void print(String text) {
        out.println(text);
        out.flush();
    }

    /**
     * @throws EndOfInputException when there is nothing left to read
     */
    public String ask(String label) {
        prompt(label);
        try {
            String line = in.readLine();
            if (line == null) {
                throw new EndOfInputException();
            }
            return line.strip();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public char[] askPassword(String label) {
        if (console == null) {
            return ask(label).toCharArray();
        }
        char[] password = console.readPassword("%s: ", label);
        if (password == null) {
            throw new EndOfInputException();
        }
        return password;
    }

    /** Shows numbered options and returns the chosen one, from 1. Returns 0 for the exit option. */
    public int choose(String title, List<String> options, String exit) {
        print("\n" + title);
        for (int i = 0; i < options.size(); i++) {
            print("  " + (i + 1) + ") " + options.get(i));
        }
        print("  0) " + exit);
        return askNumber("Opção", options.size());
    }

    /** Asks until the answer is a number from 0 to {@code max}. */
    public int askNumber(String label, int max) {
        while (true) {
            String answer = ask(label);
            if (answer.matches("\\d{1,9}") && Integer.parseInt(answer) <= max) {
                return Integer.parseInt(answer);
            }
            print("Digite um número de 0 a " + max + ".");
        }
    }

    public boolean confirm(String question) {
        while (true) {
            String answer = ask(question + " (s/n)").toLowerCase();
            if (answer.equals("s") || answer.equals("sim")) {
                return true;
            }
            if (answer.equals("n") || answer.equals("não") || answer.equals("nao")) {
                return false;
            }
        }
    }

    private void prompt(String label) {
        out.print(label + ": ");
        out.flush();
    }
}
