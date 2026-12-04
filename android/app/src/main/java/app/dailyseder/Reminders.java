package app.dailyseder;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

/** Daily Seder reminders, kept on the phone: the page hands over the next two weeks, the phone shows them on time. */
final class Reminders {
    static final String CHANNEL = "reminders";
    static final String ACTION_FIRE = "app.dailyseder.REMINDER";
    private static final long EARLY = 60_000L;          // show up to a minute early when batched
    private static final long STALE = 25 * 60_000L;     // skip ones more than 25 minutes late

    private Reminders() { }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("seder", Context.MODE_PRIVATE); }

    /** True only when a reminder would really show: notifications on for the app, and the Reminders channel not switched off. */
    static boolean allowed(Context c) {
        if (!NotificationManagerCompat.from(c).areNotificationsEnabled()) return false;
        return !channelOff(c);
    }

    /** The app's notifications are on, but the Reminders kind was switched off in the phone's settings. */
    static boolean channelOff(Context c) {
        if (Build.VERSION.SDK_INT < 26) return false;
        NotificationChannel ch = c.getSystemService(NotificationManager.class).getNotificationChannel(CHANNEL);
        return ch != null && ch.getImportance() == NotificationManager.IMPORTANCE_NONE;
    }

    static void channel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Nudges for what isn't checked off yet");
        c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    static synchronized void save(Context c, String json) {
        try { new JSONArray(json); } catch (Exception e) { return; }
        prefs(c).edit().putString("sched", json).apply();
        arm(c);
    }

    private static JSONArray list(Context c) {
        try { return new JSONArray(prefs(c).getString("sched", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    /** Sets one alarm for the next reminder. */
    static synchronized void arm(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, 1,
                new Intent(c, ReminderReceiver.class).setAction(ACTION_FIRE),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.cancel(pi);
        long now = System.currentTimeMillis(), last = prefs(c).getLong("lastFired", 0), next = Long.MAX_VALUE;
        JSONArray a = list(c);
        for (int i = 0; i < a.length(); i++) {
            long t = a.optJSONObject(i) == null ? 0 : a.optJSONObject(i).optLong("fireAt", 0);
            if (t > last && t > now - STALE && t < next) next = t;
        }
        if (next == Long.MAX_VALUE) return;
        if (next < now) next = now + 1000;
        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
    }

    /** Shows what's due now, then sets the alarm for the one after. */
    static synchronized void fire(Context c) {
        long now = System.currentTimeMillis(), last = prefs(c).getLong("lastFired", 0), newest = last;
        JSONArray a = list(c);
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x == null) continue;
            long t = x.optLong("fireAt", 0);
            if (t <= last || t > now + EARLY) continue;
            if (t >= now - STALE)
                show(c, x.optString("title", "Daily Seder"), x.optString("body", ""), (x.optString("rid") + ":" + t).hashCode());
            if (t > newest) newest = t;
        }
        prefs(c).edit().putLong("lastFired", newest).apply();
        arm(c);
    }

    static void show(Context c, String title, String body, int id) {
        if (!allowed(c)) return;
        channel(c);
        PendingIntent open = PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_mono)
                .setColor(ContextCompat.getColor(c, R.color.icon_bg))
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(open)
                .setAutoCancel(true);
        try { NotificationManagerCompat.from(c).notify(id, b.build()); } catch (SecurityException ignored) { }
    }
}
