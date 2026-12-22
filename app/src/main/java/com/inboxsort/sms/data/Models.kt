package com.inboxsort.sms.data

enum class SmsCategory(val label: String) {
    PERSONAL("Personal"),
    TRANSACTIONS("Transactions"),
    OTP("OTPs"),
    PROMOTIONS("Promos")
}

enum class TxnType {
    DEBIT, CREDIT, UNKNOWN
}

data class SimCardInfo(
    val subscriptionId: Int,
    val slotIndex: Int, // 0-based (0 = SIM 1, 1 = SIM 2)
    val label: String,  // e.g. "SIM 1 • Jio"
    val shortLabel: String // e.g. "SIM 1"
)

data class ParsedTransaction(
    val amount: Double,
    val type: TxnType,
    val accountLast4: String? = null,
    val balance: Double? = null
)

data class SmsMessage(
    val id: Long,
    val threadId: Long,
    val address: String,
    val displayName: String,
    val body: String,
    val timestamp: Long,
    val isSentByMe: Boolean,
    val isRead: Boolean,
    val category: SmsCategory,
    val otpCode: String? = null,
    val transaction: ParsedTransaction? = null,
    val isStarred: Boolean = false,
    val subscriptionId: Int = -1,
    val simSlotLabel: String? = null
)

data class SmsThread(
    val threadId: Long,
    val address: String,
    val displayName: String,
    val lastMessage: SmsMessage,
    val messageCount: Int,
    val unreadCount: Int,
    val category: SmsCategory,
    val isStarred: Boolean,
    val preferredSubId: Int = -1,
    val preferredSimLabel: String? = null
)

data class FinanceSummary(
    val totalDebit: Double,
    val totalCredit: Double,
    val transactionCount: Int
)

data class BackupState(
    val connectedEmail: String? = null,
    val lastBackupTime: Long = 0L,
    val lastBackupCount: Int = 0,
    val isBusy: Boolean = false,
    val statusText: String? = null
)
