// SPDX-License-Identifier: AGPL-3.0-only
package tr.com.cenacle;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import com.getcapacitor.Bridge;
import com.getcapacitor.BridgeActivity;
import com.getcapacitor.BridgeWebViewClient;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;
import org.unifiedpush.android.connector.UnifiedPush;

public class MainActivity extends BridgeActivity {

    /** The app's own scheme: cenacle://servers opens the pairing page to change servers. */
    static final String SCHEME = "cenacle";

    private final ExecutorService network = Executors.newSingleThreadExecutor();

    /** A sign-in under way: the server, its verifier and where it returns to. */
    private static final class Pending {

        final String server;
        final String verifier;
        final String returnTo;

        Pending(String server, String verifier, String returnTo) {
            this.server = server;
            this.verifier = verifier;
            this.returnTo = returnTo;
        }
    }

    private Pending pending;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (bridge == null) return;
        WebView web = bridge.getWebView();
        // Capacitor offers every page a way to set cookies of any site; the app has no use for it.
        web.removeJavascriptInterface("CapacitorCookiesAndroidInterface");
        // The server's pages tell the app from a browser by this (for its own screens only).
        WebSettings settings = web.getSettings();
        settings.setUserAgentString(settings.getUserAgentString() + " CenacleMobile/" + version());
        bridge.setWebViewClient(new GuardedWebViewClient(bridge));
        PushServiceImpl.createChannel(this);
        open(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        open(intent);
    }

    /**
     * Opens what a link from outside names: cenacle://open/<path>[?server=<host>]
     * or the page of a notification, on a server the app has signed in to.
     */
    private void open(Intent intent) {
        if (bridge == null || intent == null || intent.getData() == null) return;
        String link = intent.getData().toString();
        String scheme = intent.getData().getScheme();
        String target = null;
        if (SCHEME.equalsIgnoreCase(scheme)) {
            if ("servers".equalsIgnoreCase(intent.getData().getHost())) {
                bridge.getWebView().loadUrl(bridge.getLocalUrl() + "/?change");
                return;
            }
            String host = AppLinks.serverHost(link);
            String server = host != null ? Servers.byHost(this, host) : Servers.active(this);
            target = AppLinks.target(link, server);
        } else if ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) {
            String base = AppSignIn.base(link);
            String server = base == null ? null : Servers.byHost(this, base.substring(base.indexOf("://") + 3));
            target = server == null ? null : AppLinks.page(link, server);
        }
        if (target != null) bridge.getWebView().loadUrl(target);
    }

    /** A server's page finished loading: remember it and, signed in, its notifications. */
    private void shown(String url) {
        String origin = NavigationPolicy.origin(url);
        if (origin == null || origin.equals(NavigationPolicy.origin(bridge.getLocalUrl()))) return;
        String server = AppSignIn.base(url);
        if (server == null) return;
        if (!Servers.known(this, server)) return;
        if (Servers.token(server) == null) {
            Push.signedOut(this, server);
            return;
        }
        Servers.shown(this, server);
        if (UnifiedPush.getDistributors(this).isEmpty()) return;
        askForNotifications();
        Push.ensure(this, server);
    }

    /** Android 13 and later ask once whether the app may notify. */
    private void askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        SharedPreferences prefs = getSharedPreferences("cenacle.app", MODE_PRIVATE);
        if (prefs.getBoolean("asked_notifications", false)) return;
        prefs.edit().putBoolean("asked_notifications", true).apply();
        requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, 1);
    }

    @Override
    public void onDestroy() {
        network.shutdownNow();
        super.onDestroy();
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "0";
        }
    }

    /** Capacitor's web view client, with the app's sign-in and navigation policy in front. */
    private final class GuardedWebViewClient extends BridgeWebViewClient {

        private final Bridge bridge;

        GuardedWebViewClient(Bridge bridge) {
            super(bridge);
            this.bridge = bridge;
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            shown(url);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (!request.isForMainFrame()) return super.shouldOverrideUrlLoading(view, request);
            Uri url = request.getUrl();
            String target = url.toString();
            if (SCHEME.equalsIgnoreCase(url.getScheme())) {
                open(new Intent(Intent.ACTION_VIEW, url));
                return true;
            }
            if (signIn(view, target)) return true;
            String current = view.getUrl();
            String server = current == null ? null : AppSignIn.base(current);
            String to = NavigationPolicy.origin(target);
            if (request.isRedirect() && server != null && to != null && !to.equals(NavigationPolicy.origin(current))) {
                // A redirect from the server during its sign-in names its sign-in site.
                Pending p = pending;
                if ((p != null && p.server.equals(server)) || Servers.known(view.getContext(), server)) {
                    Servers.addSignInSite(view.getContext(), server, to);
                }
            }
            boolean signInSite = server != null && Servers.known(view.getContext(), server)
                    && Servers.signInSite(view.getContext(), server, to);
            switch (NavigationPolicy.decide(bridge.getLocalUrl(), current, target, request.isRedirect(), request.hasGesture(),
                    signInSite)) {
                case STAY:
                    return false;
                case BROWSER:
                    try {
                        view.getContext().startActivity(new Intent(Intent.ACTION_VIEW, url));
                    } catch (ActivityNotFoundException ignored) {
                        // No browser: the link goes nowhere rather than into the app.
                    }
                    return true;
                default:
                    return super.shouldOverrideUrlLoading(view, request);
            }
        }

        /** Takes over the steps of a sign-in on the server the app shows; true when it did. */
        private boolean signIn(WebView view, String target) {
            String current = view.getUrl();
            if (current == null || NavigationPolicy.origin(current) == null) return false;
            if (NavigationPolicy.origin(current).equals(NavigationPolicy.origin(bridge.getLocalUrl()))) return false;
            String server = AppSignIn.base(current);
            if (server == null) return false;
            String verifier = AppSignIn.newVerifier();
            String login = AppSignIn.appLogin(server, target, AppSignIn.challenge(verifier));
            if (login != null) {
                pending = new Pending(server, verifier, AppSignIn.returnTo(target));
                view.loadUrl(login);
                return true;
            }
            // The sign-in ends on the server the app started it on, after Cenacle ID's pages.
            Pending p = pending;
            String code = p == null ? null : AppSignIn.signedInCode(p.server, target);
            if (code == null) return false;
            pending = null;
            exchange(view, p, code);
            return true;
        }
    }

    /** Exchanges the code for the app's session and puts it into the web view's cookie. */
    private void exchange(WebView view, Pending p, String code) {
        network.execute(() -> {
            JSONObject session = null;
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(p.server + AppSignIn.TOKEN_PATH).openConnection();
                c.setConnectTimeout(15_000);
                c.setReadTimeout(15_000);
                c.setInstanceFollowRedirects(false);
                c.setUseCaches(false);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                byte[] body = new JSONObject().put("code", code).put("verifier", p.verifier).toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body);
                }
                if (c.getResponseCode() == 200) {
                    try (InputStream in = c.getInputStream()) {
                        session = new JSONObject(read(in));
                    }
                }
            } catch (Exception ignored) {
                // Reported below as a failed sign-in.
            } finally {
                if (c != null) c.disconnect();
            }
            String token = session == null ? "" : session.optString("token", "");
            String expires = session == null ? "" : session.optString("expires_at", "");
            view.post(() -> {
                if (token.isEmpty()) {
                    view.loadUrl(p.server + "/signin?error=failed");
                    return;
                }
                String cookie = AppSignIn.sessionCookie(p.server, token, expires);
                if (cookie == null) {
                    view.loadUrl(p.server + "/signin?error=failed");
                    return;
                }
                CookieManager cookies = CookieManager.getInstance();
                cookies.setCookie(p.server, cookie, (ok) -> {
                    cookies.flush();
                    // Only a server the app signed in to becomes a server of the app.
                    if (ok) Servers.signedIn(this, p.server);
                    view.loadUrl(p.server + (ok ? p.returnTo : "/signin?error=failed"));
                });
            });
        });
    }

    private static String read(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        int total = 0;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > 16 * 1024) throw new java.io.IOException("response too large");
            out.write(buf, 0, n);
        }
        return out.toString("UTF-8");
    }
}
