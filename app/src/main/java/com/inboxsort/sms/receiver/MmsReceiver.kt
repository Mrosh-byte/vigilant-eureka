package com.inboxsort.sms.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Required placeholder receiver so Android allows InboxSort to be chosen as the Default SMS app.
 */
class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // MMS delivery hook
    }
}
