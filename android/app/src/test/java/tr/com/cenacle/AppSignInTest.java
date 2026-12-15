// SPDX-License-Identifier: AGPL-3.0-only
package tr.com.cenacle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AppSignInTest {

    private static final String SERVER = "https://chat.example.com";

    @Test
    public void challengeIsS256OfTheVerifier() {
        // RFC 7636, appendix B.
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            AppSignIn.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
        );
        String v = AppSignIn.newVerifier();
        assertEquals(43, v.length());
        assertNotEquals(v, AppSignIn.newVerifier());
    }

    @Test
    public void addsTheChallengeToTheServersSignIn() {
        assertEquals(
            SERVER + "/api/auth/login?return_to=%2Fc%2F1&desktop=CH",
            AppSignIn.appLogin(SERVER, SERVER + "/api/auth/login?return_to=%2Fc%2F1", "CH")
        );
        assertEquals(SERVER + "/api/auth/login?desktop=CH", AppSignIn.appLogin(SERVER + "/c/1", SERVER + "/api/auth/login", "CH"));
        // Already the app's, another path, another server: left alone.
        assertNull(AppSignIn.appLogin(SERVER, SERVER + "/api/auth/login?desktop=X", "CH"));
        assertNull(AppSignIn.appLogin(SERVER, SERVER + "/api/auth/logout", "CH"));
        assertNull(AppSignIn.appLogin(SERVER, "https://evil.example/api/auth/login", "CH"));
    }

    @Test
    public void returnsOnlyToPathsInsideTheApp() {
        assertEquals("/c/1", AppSignIn.returnTo(SERVER + "/api/auth/login?return_to=%2Fc%2F1"));
        assertEquals("/", AppSignIn.returnTo(SERVER + "/api/auth/login"));
        assertEquals("/", AppSignIn.returnTo(SERVER + "/api/auth/login?return_to=%2F%2Fevil.example"));
        assertEquals("/", AppSignIn.returnTo(SERVER + "/api/auth/login?return_to=https%3A%2F%2Fevil.example"));
    }

    @Test
    public void takesTheCodeOnlyOnTheServer() {
        assertEquals("abc", AppSignIn.signedInCode(SERVER, SERVER + "/desktop/signed-in?code=abc"));
        assertEquals("abc", AppSignIn.signedInCode(SERVER, "https://CHAT.example.com:443/desktop/signed-in?code=abc"));
        assertNull(AppSignIn.signedInCode(SERVER, "https://id.example.com/desktop/signed-in?code=abc"));
        assertNull(AppSignIn.signedInCode(SERVER, SERVER + "/desktop/signed-in"));
        assertNull(AppSignIn.signedInCode(SERVER, SERVER + "/signin?code=abc"));
    }

    @Test
    public void setsTheCookieTheServerWould() {
        String c = AppSignIn.sessionCookie(SERVER, "Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9", "2026-12-16T10:00:00.123456789Z");
        assertTrue(c, c.startsWith("__Host-cenacle_session=Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9; Path=/; HttpOnly; SameSite=Lax; Secure"));
        assertTrue(c, c.endsWith("; Expires=Wed, 16 Dec 2026 10:00:00 GMT"));
        assertEquals(
            "cenacle_session=Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9; Path=/; HttpOnly; SameSite=Lax",
            AppSignIn.sessionCookie("http://localhost:8180", "Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9_Ab9", "")
        );
    }

    @Test
    public void refusesATokenThatWouldAddToTheCookie() {
        assertNull(AppSignIn.sessionCookie(SERVER, "x; Domain=evil.example", ""));
        assertNull(AppSignIn.sessionCookie(SERVER, "", ""));
    }

    @Test
    public void baseDropsTheUsualPort() {
        assertEquals(SERVER, AppSignIn.base("https://Chat.Example.com:443/c/1?x=1"));
        assertEquals("http://localhost:8180", AppSignIn.base("http://localhost:8180/"));
    }
}
