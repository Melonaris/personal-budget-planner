package ch.personalbudget.web;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/**
 * The app's primary color in development (app.theme.hue, env APP_THEME_HUE). In production the gateway nginx answers
 * /_sso/theme.css itself and the property stays unset.
 *
 * @param hue the oklch hue, 0 to 360; null: not set, the app is grey
 */
@ConfigurationProperties("app.theme")
public record ThemeProperties(BigDecimal hue) {

    public ThemeProperties {
        if (hue != null && (hue.signum() < 0 || hue.compareTo(BigDecimal.valueOf(360)) > 0)) {
            throw new IllegalArgumentException("app.theme.hue (APP_THEME_HUE) must be a number from 0 to 360: " + hue);
        }
    }
}
