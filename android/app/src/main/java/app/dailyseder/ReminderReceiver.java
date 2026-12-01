package app.dailyseder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The reminder alarm, and setting it again after a restart, an update or a time change. */
public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (Reminders.ACTION_FIRE.equals(i.getAction())) Reminders.fire(c);
        else Reminders.arm(c);
    }
}
