// SPDX-License-Identifier: AGPL-3.0-only
package tr.com.cenacle;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Where a link from outside the app leads, as in the desktop app:
 * cenacle://open/<path>[?server=<host>] names a page of a server the app
 * knows, and a notification names a page of the server that sent it. Never
 * another site and never the server's API or WebSocket, which a link from
 * outside must not reach.
 */
final class AppLinks {

    private static final Pattern API = Pattern.compile("^[/\\\\]*(api|ws)([/\\\\].*)?$", Pattern.CASE_INSENSITIVE);

    private AppLinks() {}

    /** The host a cenacle://open link names with its server parameter, or null. */
    static String serverHost(String link) {
        try {
            URI u = new URI(link);
            if (!"cenacle".equalsIgnoreCase(u.getScheme()) || !"open".equalsIgnoreCase(u.getHost())) return null;
            String host = AppSignIn.param(u.getRawQuery(), "server");
            return host == null || host.isEmpty() ? null : host.toLowerCase(Locale.ROOT);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /** The page of server a cenacle://open link leads to, or null. */
    static String target(String link, String server) {
        String base = server == null ? null : AppSignIn.base(server);
        if (base == null) return null;
        URI u;
        try {
            u = new URI(link);
        } catch (URISyntaxException e) {
            return null;
        }
        if (!"cenacle".equalsIgnoreCase(u.getScheme()) || !"open".equalsIgnoreCase(u.getHost())) return null;
        String path = u.getRawPath() == null ? "" : u.getRawPath().replaceFirst("^[/\\\\]+", "/");
        if (path.isEmpty()) path = "/";
        String query = dropServer(u.getRawQuery());
        return page(base + path + (query == null ? "" : "?" + query), base);
    }

    /** url if it is a page of server (not its API or WebSocket), else null. */
    static String page(String url, String server) {
        String origin = NavigationPolicy.origin(server);
        if (origin == null || !origin.equals(NavigationPolicy.origin(url))) return null;
        URI u;
        try {
            u = new URI(url);
        } catch (URISyntaxException e) {
            return null;
        }
        // The server decodes the path ("/%61pi" is "/api"): check what it will see.
        String path;
        try {
            path = URLDecoder.decode(u.getRawPath() == null ? "/" : u.getRawPath().replace("+", "%2B"), "UTF-8");
        } catch (Exception e) {
            return null;
        }
        if (path.startsWith("//") || path.startsWith("/\\") || API.matcher(path).matches()) return null;
        // The web view resolves "." and ".." before it asks ("/x/../api" is "/api"): refuse them.
        for (String segment : path.split("[/\\\\]")) {
            if (segment.equals(".") || segment.equals("..")) return null;
        }
        return url;
    }

    private static String dropServer(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) return null;
        StringBuilder out = new StringBuilder();
        for (String pair : rawQuery.split("&")) {
            String key = pair.contains("=") ? pair.substring(0, pair.indexOf('=')) : pair;
            if (key.equals("server")) continue;
            if (out.length() > 0) out.append('&');
            out.append(pair);
        }
        return out.length() == 0 ? null : out.toString();
    }
}
