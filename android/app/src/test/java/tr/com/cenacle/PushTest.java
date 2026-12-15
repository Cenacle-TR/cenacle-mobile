// SPDX-License-Identifier: AGPL-3.0-only
package tr.com.cenacle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class PushTest {

    private static final String SERVER = "https://chat.example.com";

    @Test
    public void readsTheServersPayload() {
        PushServiceImpl.Note n = PushServiceImpl.Note.parse(
            "{\"title\":\"Ayşe in #design\",\"body\":\"Ready?\",\"url\":\"https://chat.example.com/c/9\",\"tag\":\"c-9\",\"channel_id\":\"9\"}",
            SERVER
        );
        assertEquals("Ayşe in #design", n.title);
        assertEquals("Ready?", n.body);
        assertEquals("c-9", n.tag);
        assertEquals(SERVER + "/c/9", n.link);
    }

    @Test
    public void opensOnlyTheSendersPages() {
        PushServiceImpl.Note n = PushServiceImpl.Note.parse("{\"title\":\"x\",\"url\":\"https://evil.example/c/9\"}", SERVER);
        assertEquals(SERVER + "/", n.link);
        assertNull(PushServiceImpl.Note.parse("{\"body\":\"no title\"}", SERVER));
        assertNull(PushServiceImpl.Note.parse("not json", SERVER));
    }

    @Test
    public void turnsOnlyPushOnInTheServersOwnPrefs() throws Exception {
        String on = Push.withPushOn(new org.json.JSONObject("{\"prefs\":{\"push\":false,\"volume\":40},\"push_public_key\":\"K\"}"));
        org.json.JSONObject prefs = new org.json.JSONObject(on);
        assertEquals(true, prefs.getBoolean("push"));
        assertEquals(40, prefs.getInt("volume"));
        assertEquals(2, prefs.length());
        assertNull(Push.withPushOn(new org.json.JSONObject("{\"prefs\":{\"push\":true}}")));
        assertNull(Push.withPushOn(new org.json.JSONObject("{}")));
        // A server before push had no field: it is off, so the app turns it on.
        assertEquals(true, new org.json.JSONObject(Push.withPushOn(new org.json.JSONObject("{\"prefs\":{}}"))).getBoolean("push"));
    }

    @Test
    public void takesTheSessionFromTheCookie() {
        assertEquals("tok", Servers.sessionToken("a=b; __Host-cenacle_session=tok; c=d", true));
        assertNull(Servers.sessionToken("cenacle_session=tok", true));
        assertEquals("tok", Servers.sessionToken("cenacle_session=tok", false));
        assertNull(Servers.sessionToken(null, true));
        assertNull(Servers.sessionToken("__Host-cenacle_session=", true));
    }
}
