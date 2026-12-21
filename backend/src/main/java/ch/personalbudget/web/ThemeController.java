package ch.personalbudget.web;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The stylesheet with the app's hue, as the gateway nginx serves it in production. 404 without app.theme.hue. */
@RestController
@EnableConfigurationProperties(ThemeProperties.class)
public class ThemeController {

    public static final String PATH = "/_sso/theme.css";

    private final ThemeProperties theme;

    ThemeController(ThemeProperties theme) {
        this.theme = theme;
    }

    @GetMapping(PATH)
    ResponseEntity<String> themeCss() {
        if (theme.hue() == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.valueOf("text/css"))
                .cacheControl(CacheControl.noStore())
                .body(":root { --hue: " + theme.hue().toPlainString() + "; }\n");
    }
}
