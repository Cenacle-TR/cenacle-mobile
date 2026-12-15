// SPDX-License-Identifier: AGPL-3.0-only
package tr.com.cenacle;

import android.app.Activity;
import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import kotlin.Unit;
import org.json.JSONObject;
import org.unifiedpush.android.connector.UnifiedPush;

/**
 * Notifications through UnifiedPush (ADR 0075): the server sends the same
 * encrypted Web Push (RFC 8291, VAPID) it sends browsers, to an endpoint of
 * the push distributor installed on the phone (ntfy, for example), which
 * hands it to the app. No push service is built in and none is required:
 * without a distributor the app simply gets no notifications while closed.
 * Each server is a registration of its own (its origin is the instance).
 */
final class Push {

    private static final ExecutorService NETWORK = Executors.newSingleThreadExecutor();
    /** Servers registered since the app started; registering again each start refreshes the endpoint. */
    private static final Set<String> STARTED = new HashSet<>();

    private Push() {}

    /** Registers for the notifications of server, signed in, if it sends push and a distributor is there. */
    static void ensure(Activity activity, String server) {
        synchronized (STARTED) {
            if (!STARTED.add(server)) return;
        }
        String token = Servers.token(server);
        if (token == null) {
            forget(server);
            return;
        }
        Context app = activity.getApplicationContext();
        NETWORK.execute(() -> {
            String vapid = publicKey(server, token);
            if (vapid == null) return;
            activity.runOnUiThread(() ->
                UnifiedPush.tryUseCurrentOrDefaultDistributor(activity, (ok) -> {
                    if (ok) {
                        try {
                            UnifiedPush.register(app, server, "Cenacle " + server.substring(server.indexOf("://") + 3), vapid);
                        } catch (RuntimeException ignored) {
                            // A key the distributor cannot use: no notifications.
                        }
                    }
                    return Unit.INSTANCE;
                })
            );
        });
    }

    /** Forgets server's registration once signed out there, so its next sign-in registers again. */
    static void forget(String server) {
        synchronized (STARTED) {
            STARTED.remove(server);
        }
    }

    /**
     * Signed out of server: stop its notifications on this phone too and take
     * the ones still shown away, so no message text stays behind.
     */
    static void signedOut(Context context, String server) {
        forget(server);
        UnifiedPush.unregister(context, server);
        PushServiceImpl.clear(context, server);
    }

    /** The server's VAPID key, or null when it has no web push (or the session ended). */
    private static String publicKey(String server, String token) {
        try {
            JSONObject settings = new JSONObject(request(server, token, "GET", "/api/me/notifications", null));
            String key = settings.isNull("push_public_key") ? "" : settings.optString("push_public_key", "");
            return key.isEmpty() ? null : key;
        } catch (Exception e) {
            return null;
        }
    }

    /** Hands a new endpoint of server's registration to the server. */
    static void subscribe(Context context, String server, String endpoint, String p256dh, String auth) {
        String token = Servers.token(server);
        if (token == null) return;
        Context app = context.getApplicationContext();
        NETWORK.execute(() -> {
            try {
                JSONObject keys = new JSONObject().put("p256dh", p256dh).put("auth", auth);
                JSONObject body = new JSONObject().put("endpoint", endpoint).put("keys", keys);
                request(server, token, "POST", "/api/me/push-subscriptions", body.toString());
                turnOnOnce(app, server, token);
            } catch (Exception ignored) {
                // Tried again at the next start.
            }
        });
    }

    /**
     * Turns on the person's "notify me when Cenacle is closed" setting the first
     * time this phone subscribes to server. The setting is off until someone
     * turns it on, and its switch belongs to browsers (a web view has no Push
     * API, so the app never shows it): allowing the app's notifications is the
     * person's choice here. Once only, so turning it off later is respected.
     */
    private static void turnOnOnce(Context context, String server, String token) throws Exception {
        if (Servers.pushTurnedOn(context, server)) return;
        JSONObject settings = new JSONObject(request(server, token, "GET", "/api/me/notifications", null));
        String prefs = withPushOn(settings);
        if (prefs != null) request(server, token, "PUT", "/api/me/notifications", prefs);
        Servers.setPushTurnedOn(context, server);
    }

    /** The settings' prefs with push on, or null when push is already on (or there are none). */
    static String withPushOn(JSONObject settings) throws org.json.JSONException {
        JSONObject prefs = settings.optJSONObject("prefs");
        if (prefs == null || prefs.optBoolean("push", false)) return null;
        return prefs.put("push", true).toString();
    }

    /** One call of the server's API with the app's session; the response body, or an IOException. */
    private static String request(String server, String token, String method, String path, String json) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(server + path).openConnection();
        try {
            c.setConnectTimeout(15_000);
            c.setReadTimeout(15_000);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestMethod(method);
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("Accept", "application/json");
            if (json != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = c.getOutputStream()) {
                    out.write(json.getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = c.getResponseCode();
            if (status < 200 || status >= 300) throw new IOException("status " + status);
            if (status == 204) return "";
            try (InputStream in = c.getInputStream()) {
                return read(in);
            }
        } finally {
            c.disconnect();
        }
    }

    static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        int total = 0;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > 2 * 1024 * 1024) throw new IOException("response too large");
            out.write(buf, 0, n);
        }
        return out.toString("UTF-8");
    }
}
