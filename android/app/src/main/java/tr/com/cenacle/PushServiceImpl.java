// SPDX-License-Identifier: AGPL-3.0-only
package tr.com.cenacle;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.service.notification.StatusBarNotification;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
import org.unifiedpush.android.connector.FailedReason;
import org.unifiedpush.android.connector.PushService;
import org.unifiedpush.android.connector.data.PushEndpoint;
import org.unifiedpush.android.connector.data.PushMessage;

/** Receives what the push distributor hands the app (ADR 0075); the instance is the server. */
public class PushServiceImpl extends PushService {

    static final String CHANNEL = "messages";

    @Override
    public void onNewEndpoint(PushEndpoint endpoint, String instance) {
        // Only encrypted Web Push: without keys the server could not send to it anyway.
        if (endpoint.getPubKeySet() == null || !endpoint.getUrl().startsWith("https://")) return;
        Push.subscribe(this, instance,endpoint.getUrl(), endpoint.getPubKeySet().getPubKey(), endpoint.getPubKeySet().getAuth());
    }

    @Override
    public void onMessage(PushMessage message, String instance) {
        // A message that does not decrypt with the registration's keys is not the server's.
        if (!message.getDecrypted()) return;
        Note note = Note.parse(new String(message.getContent(), StandardCharsets.UTF_8), instance);
        if (note == null) return;
        show(this, note);
    }

    @Override
    public void onRegistrationFailed(FailedReason reason, String instance) {
        Push.forget(instance);
    }

    @Override
    public void onUnregistered(String instance) {
        Push.forget(instance);
    }

    /** What a notification of the server says, and the page it opens. */
    static final class Note {

        final String title;
        final String body;
        final String tag;
        final String link;
        final String server;

        Note(String title, String body, String tag, String link, String server) {
            this.title = title;
            this.body = body;
            this.tag = tag;
            this.link = link;
            this.server = server;
        }

        /** The server's payload ({title, body, url, tag}); null when it names nothing to show. */
        static Note parse(String json, String server) {
            try {
                JSONObject p = new JSONObject(json);
                String title = p.optString("title", "");
                if (title.isEmpty()) return null;
                String page = AppLinks.page(p.optString("url", ""), server);
                return new Note(
                    clip(title, 200),
                    clip(p.optString("body", ""), 1000),
                    clip(p.optString("tag", ""), 100),
                    page == null ? server + "/" : page,
                    server
                );
            } catch (Exception e) {
                return null;
            }
        }

        private static String clip(String s, int max) {
            return s.length() > max ? s.substring(0, max) : s;
        }
    }

    static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationChannel channel = new NotificationChannel(
            CHANNEL,
            context.getString(R.string.channel_messages),
            NotificationManager.IMPORTANCE_HIGH
        );
        channel.setDescription(context.getString(R.string.channel_messages_hint));
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    /** Takes away the notifications of server still shown. */
    static void clear(Context context, String server) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        for (StatusBarNotification n : manager.getActiveNotifications()) {
            if (server.equals(n.getNotification().getGroup())) manager.cancel(n.getTag(), n.getId());
        }
    }

    private static void show(Context context, Note note) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return;
        createChannel(context);
        Intent open = new Intent(context, MainActivity.class)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse(note.link))
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int id = (note.tag.isEmpty() ? note.link : note.tag).hashCode();
        PendingIntent tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationCompat.Builder b = new NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_cenacle)
            .setContentTitle(note.title)
            .setContentText(note.body)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(note.body))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            // Which server sent it, and the group sign-out clears.
            .setSubText(Uri.parse(note.server).getHost())
            .setGroup(note.server)
            .setContentIntent(tap);
        try {
            NotificationManagerCompat.from(context).notify(note.tag.isEmpty() ? null : note.tag, id, b.build());
        } catch (SecurityException ignored) {
            // The permission was taken back meanwhile.
        }
    }
}
