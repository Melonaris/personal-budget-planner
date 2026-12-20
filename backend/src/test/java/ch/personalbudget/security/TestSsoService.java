package ch.personalbudget.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Stands in for the SSO service in tests: a P-256 key made at run time (no key in the repository), its public half
 * served as a key set on a free local port, and tokens signed like the real ones (ES256, iss, aud, exp, mode).
 */
public final class TestSsoService {

    public static final String ISSUER = "https://sso.test";
    public static final String AUDIENCE = "budget.test";

    private static final ECKey KEY = newKey("test-key");
    /** A key the app does not know: its tokens must be refused. */
    private static final ECKey OTHER_KEY = newKey("test-key");
    private static HttpServer server;

    private TestSsoService() {
    }

    /** Where the key set is; starts the small server on first use. */
    public static synchronized String jwksUri() {
        if (server == null) {
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            server.createContext("/.well-known/jwks.json", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.start();
        }
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/.well-known/jwks.json";
    }

    /** A valid token of this mode ("normal" or "full"). */
    public static String token(String mode) {
        return token(c -> c.claim("mode", mode));
    }

    /** A valid normal token, changed by {@code change} (claims can be replaced or removed). */
    public static String token(Consumer<JWTClaimsSet.Builder> change) {
        return sign(KEY, change);
    }

    /** A token that is valid in every claim, but signed with a key the app does not know. */
    public static String tokenOfAnotherKey(String mode) {
        return sign(OTHER_KEY, c -> c.claim("mode", mode));
    }

    private static String sign(ECKey key, Consumer<JWTClaimsSet.Builder> change) {
        Instant now = Instant.now();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .subject("owner")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(60)))
                .claim("mode", "normal");
        change.accept(claims);
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(key.getKeyID()).build(),
                claims.build());
        try {
            jwt.sign(new ECDSASigner(key));
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
        return jwt.serialize();
    }

    /** The settings that point the app at this stand-in. */
    public static Map<String, String> properties() {
        return Map.of("app.sso.enabled", "true", "app.sso.issuer", ISSUER, "app.sso.audience", AUDIENCE,
                "app.sso.jwks-uri", jwksUri());
    }

    private static ECKey newKey(String id) {
        try {
            return new ECKeyGenerator(Curve.P_256).keyID(id).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
