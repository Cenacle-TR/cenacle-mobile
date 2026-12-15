// SPDX-License-Identifier: AGPL-3.0-only
package tr.com.cenacle;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.CookieManager;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The servers the app has signed in to and the one it shows, for links and
 * notifications from outside. The pairing page keeps its own list of recent
 * servers; this one only holds servers with a session.
 */
final class Servers {

    private static final String PREFS = "cenacle.servers";
    private static final String KNOWN = "known";
    private static final String ACTIVE = "active";

    private Servers() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Records that the app signed in to server (its own code exchange). */
    static void signedIn(Context context, String server) {
        Set<String> known = new LinkedHashSet<>(prefs(context).getStringSet(KNOWN, new LinkedHashSet<>()));
        known.add(server);
        prefs(context).edit().putStringSet(KNOWN, known).putString(ACTIVE, server).apply();
    }

    /**
     * Records that server is shown. Only servers the app signed in to count:
     * a site a page leads to does not become a server of the app.
     */
    static void shown(Context context, String server) {
        if (known(context, server)) prefs(context).edit().putString(ACTIVE, server).apply();
    }

    static boolean known(Context context, String server) {
        return prefs(context).getStringSet(KNOWN, new LinkedHashSet<>()).contains(server);
    }

    static String active(Context context) {
        return prefs(context).getString(ACTIVE, null);
    }

    /** The known server with this host, or null. */
    static String byHost(Context context, String host) {
        for (String s : prefs(context).getStringSet(KNOWN, new LinkedHashSet<>())) {
            if (hostOf(s).equals(host.toLowerCase(Locale.ROOT))) return s;
        }
        return null;
    }

    /**
     * Records that server sent the app to origin by redirect while the app
     * signed in to it: its Cenacle ID, or the organization's provider.
     */
    static void addSignInSite(Context context, String server, String origin) {
        String key = "sign-in:" + server;
        Set<String> sites = new LinkedHashSet<>(prefs(context).getStringSet(key, new LinkedHashSet<>()));
        if (sites.add(origin)) prefs(context).edit().putStringSet(key, sites).apply();
    }

    /** Whether origin (as NavigationPolicy.origin writes it) is a sign-in site of server. */
    static boolean signInSite(Context context, String server, String origin) {
        return origin != null && prefs(context).getStringSet("sign-in:" + server, new LinkedHashSet<>()).contains(origin);
    }

    /** Whether the app has turned on server's push setting once (see Push). */
    static boolean pushTurnedOn(Context context, String server) {
        return prefs(context).getBoolean("push-on:" + server, false);
    }

    static void setPushTurnedOn(Context context, String server) {
        prefs(context).edit().putBoolean("push-on:" + server, true).apply();
    }

    /** host[:port] of a server as AppSignIn.base writes it. */
    private static String hostOf(String server) {
        return server.substring(server.indexOf("://") + 3).toLowerCase(Locale.ROOT);
    }

    /** The session token in the web view's cookie for server, or null when signed out. */
    static String token(String server) {
        String cookies = CookieManager.getInstance().getCookie(server);
        return sessionToken(cookies, server.toLowerCase(Locale.ROOT).startsWith("https:"));
    }

    static String sessionToken(String cookieHeader, boolean secure) {
        if (cookieHeader == null) return null;
        String name = secure ? "__Host-cenacle_session" : "cenacle_session";
        for (String part : cookieHeader.split(";")) {
            String p = part.trim();
            if (p.startsWith(name + "=")) {
                String v = p.substring(name.length() + 1);
                return v.isEmpty() ? null : v;
            }
        }
        return null;
    }
}
