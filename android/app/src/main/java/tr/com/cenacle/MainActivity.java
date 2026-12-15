// SPDX-License-Identifier: AGPL-3.0-only
package tr.com.cenacle;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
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
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (!request.isForMainFrame()) return super.shouldOverrideUrlLoading(view, request);
            Uri url = request.getUrl();
            String target = url.toString();
            if (SCHEME.equalsIgnoreCase(url.getScheme())) {
                if ("servers".equalsIgnoreCase(url.getHost())) view.loadUrl(bridge.getLocalUrl() + "/?change");
                return true;
            }
            if (signIn(view, target)) return true;
            switch (NavigationPolicy.decide(bridge.getLocalUrl(), view.getUrl(), target, request.isRedirect(), request.hasGesture())) {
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
                CookieManager cookies = CookieManager.getInstance();
                cookies.setCookie(p.server, AppSignIn.sessionCookie(p.server, token, expires), (ok) -> {
                    cookies.flush();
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
