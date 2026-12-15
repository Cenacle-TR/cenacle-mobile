// SPDX-License-Identifier: AGPL-3.0-only
package tr.com.cenacle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class AppLinksTest {

    private static final String SERVER = "https://chat.example.com";

    @Test
    public void opensPagesOfTheServer() {
        assertEquals(SERVER + "/c/42", AppLinks.target("cenacle://open/c/42", SERVER));
        assertEquals(SERVER + "/c/42?m=7", AppLinks.target("cenacle://open/c/42?server=chat.example.com&m=7", SERVER));
        assertEquals(SERVER + "/", AppLinks.target("cenacle://open", SERVER));
    }

    @Test
    public void neverAnotherSiteNorTheApi() {
        // A second slash cannot turn the path into another host.
        assertEquals(SERVER + "/evil.example/x", AppLinks.target("cenacle://open//evil.example/x", SERVER));
        assertNull(AppLinks.target("cenacle://open/%2F%2Fevil.example/x", SERVER));
        assertNull(AppLinks.target("cenacle://open/api/session", SERVER));
        assertNull(AppLinks.target("cenacle://open/%61pi/session", SERVER));
        assertNull(AppLinks.target("cenacle://open/WS", SERVER));
        assertNull(AppLinks.target("cenacle://servers", SERVER));
        assertNull(AppLinks.target("https://chat.example.com/c/1", SERVER));
        assertNull(AppLinks.target("cenacle://open/c/1", null));
        assertNull(AppLinks.page("https://evil.example/c/1", SERVER));
        assertEquals(SERVER + "/c/1", AppLinks.page(SERVER + "/c/1", SERVER));
        assertNull(AppLinks.page(SERVER + "/ws", SERVER));
        // The web view resolves dot segments before it asks.
        assertNull(AppLinks.target("cenacle://open/x/../api/session", SERVER));
        assertNull(AppLinks.target("cenacle://open/x/%2e%2e/ws", SERVER));
        assertNull(AppLinks.page(SERVER + "/c/./../api/me", SERVER));
        assertEquals(SERVER + "/c/1.2", AppLinks.page(SERVER + "/c/1.2", SERVER));
    }

    @Test
    public void readsTheServerParameter() {
        assertEquals("chat.example.com:8443", AppLinks.serverHost("cenacle://open/c/1?server=Chat.Example.com:8443"));
        assertNull(AppLinks.serverHost("cenacle://open/c/1"));
        assertNull(AppLinks.serverHost("https://x/?server=y"));
    }
}
