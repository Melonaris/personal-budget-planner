package ch.personalbudget.security;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** The backend's build ids (X-Build) and the frontend's own ids must be the same, or every page reloads. */
class BuildHeaderTest {

    private static String frontendId(String file) throws Exception {
        String text = Files.readString(Path.of("../frontend/src/app/sso", file));
        var m = java.util.regex.Pattern.compile("BUILD_ID = '([0-9a-f]+)'").matcher(text);
        assertThat(m.find()).as(file).isTrue();
        return m.group(1);
    }

    @Test
    void theFrontendBuildsHaveTheBackendsIds() throws Exception {
        assertThat(frontendId("build-id.ts")).isEqualTo(Mode.NORMAL.buildId());
        assertThat(frontendId("build-id.full.ts")).isEqualTo(Mode.FULL.buildId());
        assertThat(Mode.NORMAL.buildId()).isNotEqualTo(Mode.FULL.buildId());
    }
}
