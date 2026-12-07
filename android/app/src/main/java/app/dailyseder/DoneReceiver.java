package app.dailyseder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Done on a reminder: tick the item off, without opening the app. Only the app's own notifications can send this. */
public class DoneReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String item = i.getStringExtra(Reminders.EXTRA_ITEM), day = i.getStringExtra(Reminders.EXTRA_DAY);
        if (item == null || item.isEmpty() || day == null || day.isEmpty()) return;
        Reminders.done(c, item, day, i.getIntExtra(Reminders.EXTRA_NID, 0));
        // If Daily Seder is already open (even in the background), tick it there, so its screen stays up to date.
        MainActivity open = MainActivity.live;
        if (open != null && !open.isFinishing()) { open.runOnUiThread(open::applyDone); return; }
        // Otherwise save it with a hidden copy of the page. If that can't start, it's saved the next time the app opens.
        try { c.startService(new Intent(c, TickService.class)); } catch (Exception ignored) { }
    }
}
