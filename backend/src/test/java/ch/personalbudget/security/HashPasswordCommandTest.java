package ch.personalbudget.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HashPasswordCommandTest {

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private int run(String input) {
        return HashPasswordCommand.run(null, new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    @Test
    void itPrintsTheQuotedLineForTheEnvFileAndTheHashPassesTheStartupCheck() {
        String password = "Zürich-test-pass-1";
        assertThat(run(password + "\n" + password + "\n")).isZero();
        String line = out.toString(StandardCharsets.UTF_8).strip();
        assertThat(line).startsWith("APP_PASSWORD_HASH='$2a$10$").endsWith("'").doesNotContain(password);
        String hash = line.substring("APP_PASSWORD_HASH='".length(), line.length() - 1);
        PasswordHashStartupCheck.validate(hash);
        assertThat(new BCryptPasswordEncoder().matches(password, hash)).isTrue();
    }

    @Test
    void itRefusesShortTooLongDifferentAndMissingEntries() {
        assertThat(run("short\nshort\n")).isOne();
        assertThat(run("ü".repeat(37) + "\n" + "ü".repeat(37) + "\n")).isOne(); // 74 bytes
        assertThat(run("long-enough-pass-1\nlong-enough-pass-2\n")).isOne();
        assertThat(run("long-enough-pass-1\n")).isOne();
        assertThat(out.size()).isZero();
        assertThat(err.toString(StandardCharsets.UTF_8))
                .contains("at least 12", "at most 72 bytes", "do not match", "two lines")
                .doesNotContain("long-enough-pass");
    }

    @Test
    void aQuotedOrCutHashIsNotAccepted() {
        for (String wrong : new String[] {null, " ", "{bcrypt}$2a$10$" + "a".repeat(53), "'$2a$10$" + "a".repeat(53) + "'",
                "$2a$10$tooShort", "$2a$99$" + "a".repeat(53)}) {
            assertThatThrownBy(() -> PasswordHashStartupCheck.validate(wrong)).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("single quotes");
        }
    }
}
