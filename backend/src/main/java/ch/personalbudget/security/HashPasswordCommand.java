package ch.personalbudget.security;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * {@code java -jar app.jar hash-password}: asks for the password twice and prints the line
 * {@code APP_PASSWORD_HASH='...'} for the .env file. Runs without Spring, so it needs no database and no settings.
 * Nothing is logged.
 *
 * <p>On a console the password is read without echo and asked again after a mistake (three tries). When stdin is not a
 * terminal it reads two lines (the password, then again); any problem ends with exit code 1 and nothing on stdout.
 */
public final class HashPasswordCommand {

    public static final String NAME = "hash-password";

    static final int MIN_LENGTH = 12;
    /** bcrypt uses no more than this. */
    static final int MAX_BYTES = 72;
    private static final int CONSOLE_TRIES = 3;

    private HashPasswordCommand() {
    }

    /** Where the password comes from. Null at the end of the input. */
    @FunctionalInterface
    interface PasswordPrompt {
        char[] read(String prompt) throws IOException;
    }

    /** Returns the exit code. {@code console} may be null (piped input); then stdin is read line by line. */
    public static int run(Console console, InputStream in, PrintStream out, PrintStream err) {
        if (console != null) {
            return run(console::readPassword, CONSOLE_TRIES, out, err);
        }
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        return run(prompt -> {
            String line = reader.readLine();
            return line == null ? null : line.toCharArray();
        }, 1, out, err);
    }

    static int run(PasswordPrompt prompt, int tries, PrintStream out, PrintStream err) {
        try {
            for (int i = 1; i <= tries; i++) {
                char[] first = prompt.read("Password: ");
                char[] second = first == null ? null : prompt.read("Repeat the password: ");
                if (second == null) {
                    err.println("No input. Without a terminal, give two lines: the password, then the password again.");
                    return 1;
                }
                String problem = problem(first, second);
                if (problem == null) {
                    out.println("APP_PASSWORD_HASH='" + new BCryptPasswordEncoder().encode(CharBuffer.wrap(first)) + "'");
                }
                Arrays.fill(first, '\0');
                Arrays.fill(second, '\0');
                if (problem == null) {
                    return 0;
                }
                err.println(problem);
            }
            return 1;
        } catch (IOException e) {
            err.println("Could not read the password: " + e.getMessage());
            return 1;
        }
    }

    private static String problem(char[] first, char[] second) {
        if (first.length < MIN_LENGTH) {
            return "The password needs at least " + MIN_LENGTH + " characters.";
        }
        if (StandardCharsets.UTF_8.encode(CharBuffer.wrap(first)).limit() > MAX_BYTES) {
            return "The password is too long: at most " + MAX_BYTES + " bytes.";
        }
        return Arrays.equals(first, second) ? null : "The two entries do not match.";
    }
}
