// SPDX-License-Identifier: AGPL-3.0-only
package tr.com.cenacle;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Locale;

/**
 * The app's sign-in (ADR 0074). The server's sign-in page links to
 * /api/auth/login; the app adds the S256 challenge of a verifier only it
 * knows, so the sign-in ends at /desktop/signed-in?code=… instead of setting a
 * browser cookie. The app exchanges the code with the verifier and puts the
 * session, which belongs to the app and works while the web app is turned
 * off, into the web view's session cookie. The pages never see the token.
 */
final class AppSignIn {

    static final String LOGIN_PATH = "/api/auth/login";
    static final String SIGNED_IN_PATH = "/desktop/signed-in";
    static final String TOKEN_PATH = "/api/auth/desktop/token";

    private static final SecureRandom RANDOM = new SecureRandom();

    private AppSignIn() {}

    /** A fresh PKCE verifier: 32 random bytes, base64url. */
    static String newVerifier() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return base64url(b);
    }

    /** The S256 challenge of a verifier. */
    static String challenge(String verifier) {
        try {
            byte[] sum = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return base64url(sum);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The address a navigation to the server's sign-in goes to instead, with
     * the app's challenge; null when target is not the server's sign-in or
     * already carries a challenge.
     */
    static String appLogin(String server, String target, String challenge) {
        URI u = at(server, target, LOGIN_PATH);
        if (u == null) return null;
        String query = u.getRawQuery();
        if (param(query, "desktop") != null) return null;
        String rest = query == null || query.isEmpty() ? "" : query + "&";
        return base(server) + LOGIN_PATH + "?" + rest + "desktop=" + challenge;
    }

    /** The path inside the app that a sign-in returns to ("/" unless it names one). */
    static String returnTo(String loginUrl) {
        try {
            String to = param(new URI(loginUrl).getRawQuery(), "return_to");
            if (to == null || !to.startsWith("/") || to.startsWith("//") || to.startsWith("/\\")) return "/";
            return to;
        } catch (URISyntaxException e) {
            return "/";
        }
    }

    /** The one-time code where the server's sign-in ends, or null for any other address. */
    static String signedInCode(String server, String target) {
        URI u = at(server, target, SIGNED_IN_PATH);
        if (u == null) return null;
        String code = param(u.getRawQuery(), "code");
        return code == null || code.isEmpty() ? null : code;
    }

    /**
     * The Set-Cookie value of the session cookie the server itself would set:
     * __Host-cenacle_session over https, cenacle_session on a local http server.
     */
    static String sessionCookie(String server, String token, String expiresAt) {
        // The server's tokens are base64url; anything else would add to the cookie.
        if (token == null || !token.matches("[A-Za-z0-9_-]{16,128}")) return null;
        boolean secure = server.toLowerCase(Locale.ROOT).startsWith("https:");
        StringBuilder c = new StringBuilder(secure ? "__Host-cenacle_session=" : "cenacle_session=");
        c.append(token).append("; Path=/; HttpOnly; SameSite=Lax");
        if (secure) c.append("; Secure");
        String expires = httpDate(expiresAt);
        if (expires != null) c.append("; Expires=").append(expires);
        return c.toString();
    }

    /** scheme://host[:port] of an http(s) address, as the pages use it. */
    static String base(String url) {
        try {
            URI u = new URI(url);
            String scheme = u.getScheme().toLowerCase(Locale.ROOT);
            String host = u.getHost().toLowerCase(Locale.ROOT);
            if (host.contains(":") && !host.startsWith("[")) host = "[" + host + "]";
            int port = u.getPort();
            boolean usual = port == -1 || (scheme.equals("https") && port == 443) || (scheme.equals("http") && port == 80);
            return scheme + "://" + host + (usual ? "" : ":" + port);
        } catch (URISyntaxException | NullPointerException e) {
            return null;
        }
    }

    /** target parsed, if it is path on the server's origin. */
    private static URI at(String server, String target, String path) {
        String origin = NavigationPolicy.origin(server);
        if (origin == null || !origin.equals(NavigationPolicy.origin(target))) return null;
        try {
            URI u = new URI(target);
            return path.equals(u.getPath()) ? u : null;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /** The decoded value of a query parameter, or null. */
    static String param(String rawQuery, String name) {
        if (rawQuery == null) return null;
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            if (decode(key).equals(name)) return eq < 0 ? "" : decode(pair.substring(eq + 1));
        }
        return null;
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String httpDate(String iso) {
        if (iso == null || iso.isEmpty()) return null;
        try {
            return DateTimeFormatter.RFC_1123_DATE_TIME.format(OffsetDateTime.parse(iso).withOffsetSameInstant(ZoneOffset.UTC));
        } catch (Exception e) {
            return null;
        }
    }

    private static String base64url(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
