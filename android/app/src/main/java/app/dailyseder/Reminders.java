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
    static final String ACTION_DONE = "app.dailyseder.DONE";
    static final String EXTRA_ITEM = "item", EXTRA_DAY = "day", EXTRA_NID = "nid";
    private static final long KEEP_DONE = 3L * 24 * 60 * 60_000L;   // a Done not yet saved is kept 3 days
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
                show(c, x.optString("title", "Daily Seder"), x.optString("body", ""), (x.optString("rid") + ":" + t).hashCode(),
                        x.optString("item", ""), dayKey(t));
            if (t > newest) newest = t;
        }
        prefs(c).edit().putLong("lastFired", newest).apply();
        arm(c);
    }

    static void show(Context c, String title, String body, int id) { show(c, title, body, id, "", ""); }

    /** A reminder for one item gets a Done button that ticks it off without opening the app. */
    static void show(Context c, String title, String body, int id, String item, String day) {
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
        if (item != null && !item.isEmpty() && day != null && !day.isEmpty()) {
            PendingIntent done = PendingIntent.getBroadcast(c, id,
                    new Intent(c, ReminderReceiver.class).setAction(ACTION_DONE)
                            .putExtra(EXTRA_ITEM, item).putExtra(EXTRA_DAY, day).putExtra(EXTRA_NID, id),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            b.addAction(new NotificationCompat.Action.Builder(R.drawable.ic_check, "Done", done).build());
        }
        try { NotificationManagerCompat.from(c).notify(id, b.build()); } catch (SecurityException ignored) { }
    }

    static String dayKey(long t) {
        java.util.Calendar k = java.util.Calendar.getInstance();
        k.setTimeInMillis(t);
        return String.format(java.util.Locale.US, "%04d-%02d-%02d", k.get(java.util.Calendar.YEAR), k.get(java.util.Calendar.MONTH) + 1, k.get(java.util.Calendar.DAY_OF_MONTH));
    }

    /** Done was tapped: close the reminder, keep the tick until the seder has saved it, and skip the rest of today's reminders for it. */
    static synchronized void done(Context c, String item, String day, int nid) {
        NotificationManagerCompat.from(c).cancel(nid);
        long now = System.currentTimeMillis();
        java.util.Calendar k = java.util.Calendar.getInstance();
        String at = dayKey(now).equals(day)
                ? String.format(java.util.Locale.US, "%02d:%02d", k.get(java.util.Calendar.HOUR_OF_DAY), k.get(java.util.Calendar.MINUTE)) : "";
        JSONArray q = doneQueue(c), out = new JSONArray();
        try {
            for (int i = 0; i < q.length(); i++) {
                JSONObject x = q.optJSONObject(i);
                if (x == null || (item.equals(x.optString("id")) && day.equals(x.optString("day")))) continue;
                out.put(x);
            }
            out.put(new JSONObject().put("id", item).put("day", day).put("at", at).put("t", now));
        } catch (Exception ignored) { }
        prefs(c).edit().putString("doneQueue", out.toString()).apply();

        JSONArray a = list(c), keep = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x != null && item.equals(x.optString("item")) && x.optLong("fireAt", 0) > now && day.equals(dayKey(x.optLong("fireAt", 0)))) continue;
            keep.put(x);
        }
        prefs(c).edit().putString("sched", keep.toString()).apply();
        arm(c);
    }

    /** Ticks waiting to be saved in the seder (older than 3 days are dropped). */
    static synchronized JSONArray doneQueue(Context c) {
        JSONArray q, out = new JSONArray();
        try { q = new JSONArray(prefs(c).getString("doneQueue", "[]")); } catch (Exception e) { q = new JSONArray(); }
        long now = System.currentTimeMillis();
        for (int i = 0; i < q.length(); i++) {
            JSONObject x = q.optJSONObject(i);
            if (x != null && now - x.optLong("t", 0) < KEEP_DONE) out.put(x);
        }
        return out;
    }

    /** The seder saved these ticks ("id|day"): forget them. */
    static synchronized void doneSaved(Context c, String keysJson) {
        java.util.Set<String> keys = new java.util.HashSet<>();
        try { JSONArray k = new JSONArray(keysJson); for (int i = 0; i < k.length(); i++) keys.add(k.optString(i)); } catch (Exception e) { return; }
        JSONArray q = doneQueue(c), out = new JSONArray();
        for (int i = 0; i < q.length(); i++) {
            JSONObject x = q.optJSONObject(i);
            if (!keys.contains(x.optString("id") + "|" + x.optString("day"))) out.put(x);
        }
        prefs(c).edit().putString("doneQueue", out.toString()).apply();
    }

    static boolean hasDone(Context c) { return doneQueue(c).length() > 0; }
}
