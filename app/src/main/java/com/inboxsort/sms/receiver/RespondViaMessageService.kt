package com.inboxsort.sms.receiver

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Required service so Android allows InboxSort to be chosen as the Default SMS app.
 */
class RespondViaMessageService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
