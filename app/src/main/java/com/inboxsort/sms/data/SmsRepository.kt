package com.inboxsort.sms.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import org.json.JSONArray
import java.util.Calendar

class SmsRepository(private val context: Context) {

    private val prefs = context.getSharedPreferences("inboxsort_prefs", Context.MODE_PRIVATE)
    private val contactNameCache = mutableMapOf<String, String>()

    fun getStarredIds(): Set<Long> {
        return prefs.getStringSet("starred_ids", emptySet())
            ?.mapNotNull { it.toLongOrNull() }
            ?.toSet()
            ?: emptySet()
    }

    fun toggleStar(messageId: Long): Boolean {
        val current = getStarredIds().toMutableSet()
        val nowStarred = if (current.contains(messageId)) {
            current.remove(messageId)
            false
        } else {
            current.add(messageId)
            true
        }
        prefs.edit().putStringSet("starred_ids", current.map { it.toString() }.toSet()).apply()
        return nowStarred
    }

    fun getOtpRetentionHours(): Int = prefs.getInt("otp_retention_hours", 24)

    fun setOtpRetentionHours(hours: Int) {
        prefs.edit().putInt("otp_retention_hours", hours).apply()
    }

    fun getActiveSims(): List<SimCardInfo> {
        return try {
            val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            val list = sm.activeSubscriptionInfoList.orEmpty()
            list.sortedBy { it.simSlotIndex }.map { info ->
                val slotNum = info.simSlotIndex + 1
                val carrier = (info.displayName?.toString()
                    ?.takeIf { it.isNotBlank() }
                    ?: info.carrierName?.toString()
                    ?: "").trim()
                val shortLabel = "SIM $slotNum"
                val label = if (carrier.isNotBlank()) "SIM $slotNum • $carrier" else "SIM $slotNum"
                SimCardInfo(
                    subscriptionId = info.subscriptionId,
                    slotIndex = info.simSlotIndex,
                    label = label,
                    shortLabel = shortLabel
                )
            }
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getSimLabel(subId: Int, activeSims: List<SimCardInfo>): String? {
        if (subId < 0) return null
        return activeSims.find { it.subscriptionId == subId }?.shortLabel
            ?: "SIM #$subId"
    }

    fun resolveDisplayName(address: String): String {
        if (address.isBlank()) return "Unknown"
        contactNameCache[address]?.let { return it }

        if (SmsClassifier.isBusinessSender(address)) {
            contactNameCache[address] = address
            return address
        }

        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(address)
        )
        val name = try {
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: SecurityException) {
            null
        } ?: address

        contactNameCache[address] = name
        return name
    }

    fun loadAllMessages(
        activeSims: List<SimCardInfo> = getActiveSims(),
        limit: Int = 2000
    ): List<SmsMessage> {
        val starred = getStarredIds()
        val messages = mutableListOf<SmsMessage>()
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE,
            Telephony.Sms.READ,
            Telephony.Sms.SUBSCRIPTION_ID
        )

        try {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                projection,
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(Telephony.Sms._ID)
                val threadIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.THREAD_ID)
                val addrIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
                val typeIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.TYPE)
                val readIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.READ)
                val subIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)

                var count = 0
                while (cursor.moveToNext() && count < limit) {
                    val id = cursor.getLong(idIdx)
                    val threadId = cursor.getLong(threadIdx)
                    val address = cursor.getString(addrIdx) ?: "Unknown"
                    val body = cursor.getString(bodyIdx) ?: ""
                    val date = cursor.getLong(dateIdx)
                    val type = cursor.getInt(typeIdx)
                    val isRead = cursor.getInt(readIdx) == 1
                    val isSent = type == Telephony.Sms.MESSAGE_TYPE_SENT
                    val subId = if (subIdx >= 0 && !cursor.isNull(subIdx)) cursor.getInt(subIdx) else -1

                    val category = SmsClassifier.classify(address, body)
                    val otpCode = if (category == SmsCategory.OTP) SmsClassifier.extractOtp(body) else null
                    val txn = if (category == SmsCategory.TRANSACTIONS) SmsClassifier.extractTransaction(body) else null

                    messages.add(
                        SmsMessage(
                            id = id,
                            threadId = threadId,
                            address = address,
                            displayName = resolveDisplayName(address),
                            body = body,
                            timestamp = date,
                            isSentByMe = isSent,
                            isRead = isRead,
                            category = category,
                            otpCode = otpCode,
                            transaction = txn,
                            isStarred = starred.contains(id),
                            subscriptionId = subId,
                            simSlotLabel = getSimLabel(subId, activeSims)
                        )
                    )
                    count++
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        }
        return messages
    }

    fun restoreMessagesFromJson(msgArray: JSONArray): Int {
        val existingKeys = loadAllMessages(limit = 5000)
            .map { "${it.address}|${it.timestamp}|${it.body.hashCode()}" }
            .toHashSet()

        var restored = 0
        for (i in 0 until msgArray.length()) {
            val obj = msgArray.getJSONObject(i)
            val address = obj.optString("address")
            val body = obj.optString("body")
            val timestamp = obj.optLong("timestamp")
            val isSent = obj.optBoolean("isSentByMe", false)
            val isRead = obj.optBoolean("isRead", true)
            val subId = obj.optInt("subscriptionId", -1)

            val key = "$address|$timestamp|${body.hashCode()}"
            if (existingKeys.contains(key)) continue

            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, address)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, timestamp)
                put(Telephony.Sms.READ, if (isRead) 1 else 0)
                put(Telephony.Sms.SEEN, 1)
                put(
                    Telephony.Sms.TYPE,
                    if (isSent) Telephony.Sms.MESSAGE_TYPE_SENT else Telephony.Sms.MESSAGE_TYPE_INBOX
                )
                if (subId >= 0) {
                    put(Telephony.Sms.SUBSCRIPTION_ID, subId)
                }
            }
            val uri = if (isSent) Telephony.Sms.Sent.CONTENT_URI else Telephony.Sms.Inbox.CONTENT_URI
            val inserted = try {
                context.contentResolver.insert(uri, values)
            } catch (_: Exception) {
                null
            }
            if (inserted != null) {
                restored++
                existingKeys.add(key)
            }
        }
        return restored
    }

    fun groupThreads(messages: List<SmsMessage>): List<SmsThread> {
        return messages
            .groupBy { it.threadId }
            .map { (threadId, threadMsgs) ->
                val sorted = threadMsgs.sortedByDescending { it.timestamp }
                val latest = sorted.first()
                val incoming = sorted.filter { !it.isSentByMe }
                val dominantCategory = incoming.firstOrNull()?.category ?: latest.category
                val lastWithSim = incoming.firstOrNull { it.subscriptionId >= 0 }
                    ?: sorted.firstOrNull { it.subscriptionId >= 0 }
                SmsThread(
                    threadId = threadId,
                    address = latest.address,
                    displayName = latest.displayName,
                    lastMessage = latest,
                    messageCount = sorted.size,
                    unreadCount = sorted.count { !it.isRead && !it.isSentByMe },
                    category = dominantCategory,
                    isStarred = sorted.any { it.isStarred },
                    preferredSubId = lastWithSim?.subscriptionId ?: -1,
                    preferredSimLabel = lastWithSim?.simSlotLabel
                )
            }
            .sortedByDescending { it.lastMessage.timestamp }
    }

    fun computeMonthlyFinanceSummary(messages: List<SmsMessage>): FinanceSummary {
        val cal = Calendar.getInstance()
        val currentMonth = cal.get(Calendar.MONTH)
        val currentYear = cal.get(Calendar.YEAR)

        var totalDebit = 0.0
        var totalCredit = 0.0
        var txnCount = 0

        for (msg in messages) {
            val txn = msg.transaction ?: continue
            cal.timeInMillis = msg.timestamp
            if (cal.get(Calendar.MONTH) == currentMonth && cal.get(Calendar.YEAR) == currentYear) {
                when (txn.type) {
                    TxnType.DEBIT -> {
                        totalDebit += txn.amount
                        txnCount++
                    }
                    TxnType.CREDIT -> {
                        totalCredit += txn.amount
                        txnCount++
                    }
                    TxnType.UNKNOWN -> Unit
                }
            }
        }
        return FinanceSummary(totalDebit, totalCredit, txnCount)
    }

    fun insertIncomingSms(address: String, body: String, timestamp: Long, subscriptionId: Int = -1) {
        val values = ContentValues().apply {
            put(Telephony.Sms.ADDRESS, address)
            put(Telephony.Sms.BODY, body)
            put(Telephony.Sms.DATE, timestamp)
            put(Telephony.Sms.READ, 0)
            put(Telephony.Sms.SEEN, 0)
            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            if (subscriptionId >= 0) {
                put(Telephony.Sms.SUBSCRIPTION_ID, subscriptionId)
            }
        }
        context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
    }

    private fun smsManagerForSubId(subId: Int): SmsManager {
        return if (subId >= 0) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java).createForSubscriptionId(subId)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getSmsManagerForSubscriptionId(subId)
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
        }
    }

    fun sendSms(address: String, body: String, subscriptionId: Int = -1): Result<Unit> {
        return try {
            val smsManager = smsManagerForSubId(subscriptionId)
            val parts = smsManager.divideMessage(body)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(address, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(address, null, body, null, null)
            }

            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, address)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, System.currentTimeMillis())
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT)
                if (subscriptionId >= 0) {
                    put(Telephony.Sms.SUBSCRIPTION_ID, subscriptionId)
                }
            }
            context.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, values)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun markThreadAsRead(threadId: Long) {
        try {
            val values = ContentValues().apply { put(Telephony.Sms.READ, 1) }
            context.contentResolver.update(
                Telephony.Sms.CONTENT_URI,
                values,
                "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0",
                arrayOf(threadId.toString())
            )
        } catch (_: Exception) {
        }
    }

    fun deleteMessage(messageId: Long): Boolean {
        return try {
            val deleted = context.contentResolver.delete(
                Uri.withAppendedPath(Telephony.Sms.CONTENT_URI, messageId.toString()),
                null,
                null
            )
            deleted > 0
        } catch (_: Exception) {
            false
        }
    }

    fun deleteExpiredOtps(olderThanHours: Int = getOtpRetentionHours()): Int {
        val cutoff = System.currentTimeMillis() - (olderThanHours * 3600_000L)
        val starred = getStarredIds()
        val messages = loadAllMessages()
        var deletedCount = 0
        for (msg in messages) {
            if (msg.category == SmsCategory.OTP &&
                !msg.isSentByMe &&
                msg.timestamp < cutoff &&
                !starred.contains(msg.id)
            ) {
                if (deleteMessage(msg.id)) deletedCount++
            }
        }
        return deletedCount
    }

    fun countExpiredOtps(messages: List<SmsMessage>, olderThanHours: Int = getOtpRetentionHours()): Int {
        val cutoff = System.currentTimeMillis() - (olderThanHours * 3600_000L)
        return messages.count {
            it.category == SmsCategory.OTP && !it.isSentByMe && it.timestamp < cutoff && !it.isStarred
        }
    }
}
