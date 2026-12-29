package am.cyberhayq.chat.lock

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The auto-lock time ended while the phone slept: [AppLock] takes the text out of the notifications. */
class LockAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) = AppLock.alarm()
}
