package com.inboxsort.sms.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.inboxsort.sms.data.AppThemeMode
import com.inboxsort.sms.data.BackupState
import com.inboxsort.sms.data.FinanceSummary
import com.inboxsort.sms.data.GoogleDriveBackupManager
import com.inboxsort.sms.data.PalettePreset
import com.inboxsort.sms.data.SimCardInfo
import com.inboxsort.sms.data.SmsCategory
import com.inboxsort.sms.data.SmsMessage
import com.inboxsort.sms.data.SmsRepository
import com.inboxsort.sms.data.SmsThread
import com.inboxsort.sms.data.ThemeConfig
import com.inboxsort.sms.data.ThemePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class InboxUiState(
    val isLoading: Boolean = false,
    val selectedCategory: SmsCategory = SmsCategory.PERSONAL,
    val searchQuery: String = "",
    val allMessages: List<SmsMessage> = emptyList(),
    val threads: List<SmsThread> = emptyList(),
    val activeSims: List<SimCardInfo> = emptyList(),
    val selectedThreadId: Long? = null,
    val financeSummary: FinanceSummary = FinanceSummary(0.0, 0.0, 0),
    val expiredOtpCount: Int = 0,
    val otpRetentionHours: Int = 24,
    val themeConfig: ThemeConfig = ThemeConfig(),
    val backupState: BackupState = BackupState(),
    val statusMessage: String? = null
)

class InboxViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = SmsRepository(application.applicationContext)
    private val themePrefs = ThemePreferences(application.applicationContext)
    private val driveManager = GoogleDriveBackupManager(application.applicationContext)

    private val _uiState = MutableStateFlow(
        InboxUiState(
            otpRetentionHours = repo.getOtpRetentionHours(),
            themeConfig = themePrefs.load(),
            backupState = BackupState(
                connectedEmail = driveManager.getLastSignedInAccount()?.email,
                lastBackupTime = driveManager.getLastBackupTime(),
                lastBackupCount = driveManager.getLastBackupCount()
            )
        )
    )
    val uiState: StateFlow<InboxUiState> = _uiState.asStateFlow()

    fun getGoogleSignInIntent(): Intent = driveManager.getSignInIntent()

    fun onGoogleAccountConnected(account: GoogleSignInAccount?) {
        _uiState.value = _uiState.value.copy(
            backupState = _uiState.value.backupState.copy(
                connectedEmail = account?.email,
                statusText = if (account != null) "Connected to ${account.email}" else "Sign-in cancelled or failed"
            )
        )
    }

    fun disconnectGoogleDrive() {
        driveManager.disconnect {
            _uiState.value = _uiState.value.copy(
                backupState = _uiState.value.backupState.copy(
                    connectedEmail = null,
                    statusText = "Disconnected from Google Drive"
                )
            )
        }
    }

    fun backupToGoogleDrive() {
        val account = driveManager.getLastSignedInAccount()
        if (account == null) {
            _uiState.value = _uiState.value.copy(
                backupState = _uiState.value.backupState.copy(statusText = "Connect a Google account first")
            )
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(
                backupState = _uiState.value.backupState.copy(isBusy = true, statusText = "Uploading backup to Drive...")
            )
            val messages = repo.loadAllMessages(limit = 5000)
            val result = driveManager.backupToDrive(
                account = account,
                messages = messages,
                otpRetentionHours = repo.getOtpRetentionHours(),
                themeConfig = _uiState.value.themeConfig
            )
            if (result.isSuccess) {
                val count = result.getOrDefault(0)
                _uiState.value = _uiState.value.copy(
                    backupState = _uiState.value.backupState.copy(
                        isBusy = false,
                        lastBackupTime = driveManager.getLastBackupTime(),
                        lastBackupCount = count,
                        statusText = "Backed up $count SMS to Google Drive"
                    )
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    backupState = _uiState.value.backupState.copy(
                        isBusy = false,
                        statusText = "Backup failed: ${result.exceptionOrNull()?.localizedMessage ?: "Unknown error"}"
                    )
                )
            }
        }
    }

    fun restoreFromGoogleDrive() {
        val account = driveManager.getLastSignedInAccount()
        if (account == null) {
            _uiState.value = _uiState.value.copy(
                backupState = _uiState.value.backupState.copy(statusText = "Connect a Google account first")
            )
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(
                backupState = _uiState.value.backupState.copy(isBusy = true, statusText = "Downloading backup from Drive...")
            )
            val result = driveManager.downloadBackupFromDrive(account)
            if (result.isSuccess) {
                val root = result.getOrThrow()
                val msgArray = root.optJSONArray("messages")
                val restoredCount = if (msgArray != null) repo.restoreMessagesFromJson(msgArray) else 0

                val retention = root.optInt("otpRetentionHours", repo.getOtpRetentionHours())
                repo.setOtpRetentionHours(retention)

                val modeName = root.optString("themeMode", _uiState.value.themeConfig.mode.name)
                val presetName = root.optString("themePreset", _uiState.value.themeConfig.preset.name)
                val customAccent = root.optInt("themeCustomAccent", _uiState.value.themeConfig.customAccentArgb)
                val restoredTheme = ThemeConfig(
                    mode = runCatching { AppThemeMode.valueOf(modeName) }.getOrDefault(_uiState.value.themeConfig.mode),
                    preset = runCatching { PalettePreset.valueOf(presetName) }.getOrDefault(_uiState.value.themeConfig.preset),
                    customAccentArgb = customAccent
                )
                themePrefs.save(restoredTheme)

                _uiState.value = _uiState.value.copy(
                    themeConfig = restoredTheme,
                    otpRetentionHours = retention,
                    backupState = _uiState.value.backupState.copy(
                        isBusy = false,
                        statusText = if (restoredCount > 0) {
                            "Restored $restoredCount new SMS from Drive"
                        } else {
                            "Backup restored (no missing SMS; ensure InboxSort is default SMS app)"
                        }
                    )
                )
                refresh()
            } else {
                _uiState.value = _uiState.value.copy(
                    backupState = _uiState.value.backupState.copy(
                        isBusy = false,
                        statusText = "Restore failed: ${result.exceptionOrNull()?.localizedMessage ?: "Unknown error"}"
                    )
                )
            }
        }
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val sims = repo.getActiveSims()
            val msgs = repo.loadAllMessages(activeSims = sims)
            val threads = repo.groupThreads(msgs)
            val finance = repo.computeMonthlyFinanceSummary(msgs)
            val retention = repo.getOtpRetentionHours()
            val expired = repo.countExpiredOtps(msgs, retention)
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                activeSims = sims,
                allMessages = msgs,
                threads = threads,
                financeSummary = finance,
                otpRetentionHours = retention,
                expiredOtpCount = expired
            )
        }
    }

    fun selectCategory(category: SmsCategory) {
        _uiState.value = _uiState.value.copy(selectedCategory = category, selectedThreadId = null)
    }

    fun updateSearch(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
    }

    fun openThread(threadId: Long) {
        _uiState.value = _uiState.value.copy(selectedThreadId = threadId)
        viewModelScope.launch(Dispatchers.IO) {
            repo.markThreadAsRead(threadId)
            refresh()
        }
    }

    fun closeThread() {
        _uiState.value = _uiState.value.copy(selectedThreadId = null)
    }

    fun sendReply(address: String, text: String, subscriptionId: Int) {
        if (text.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val result = repo.sendSms(address, text.trim(), subscriptionId)
            val simTag = repo.getSimLabel(subscriptionId, _uiState.value.activeSims)
            val sentMsg = if (simTag != null) "Sent via $simTag" else "Message sent"
            _uiState.value = _uiState.value.copy(
                statusMessage = if (result.isSuccess) sentMsg else "Failed to send SMS"
            )
            refresh()
        }
    }

    fun toggleStar(messageId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.toggleStar(messageId)
            refresh()
        }
    }

    fun deleteMessage(messageId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = repo.deleteMessage(messageId)
            _uiState.value = _uiState.value.copy(
                statusMessage = if (ok) "Deleted" else "Set InboxSort as default SMS app to delete"
            )
            refresh()
        }
    }

    fun cleanExpiredOtps() {
        viewModelScope.launch(Dispatchers.IO) {
            val count = repo.deleteExpiredOtps()
            _uiState.value = _uiState.value.copy(
                statusMessage = if (count > 0) "Deleted $count expired OTP(s)" else "No OTPs deleted (check default SMS role)"
            )
            refresh()
        }
    }

    fun updateOtpRetentionHours(hours: Int) {
        repo.setOtpRetentionHours(hours)
        _uiState.value = _uiState.value.copy(
            otpRetentionHours = hours,
            expiredOtpCount = repo.countExpiredOtps(_uiState.value.allMessages, hours),
            statusMessage = "OTP auto-clean window set to ${hours}h"
        )
    }

    fun updateThemeMode(mode: AppThemeMode) {
        val next = _uiState.value.themeConfig.copy(mode = mode)
        themePrefs.save(next)
        _uiState.value = _uiState.value.copy(themeConfig = next)
    }

    fun updatePalettePreset(preset: PalettePreset) {
        val next = _uiState.value.themeConfig.copy(preset = preset)
        themePrefs.save(next)
        _uiState.value = _uiState.value.copy(themeConfig = next)
    }

    fun updateCustomAccent(argb: Int) {
        val next = _uiState.value.themeConfig.copy(
            preset = PalettePreset.CUSTOM,
            customAccentArgb = argb
        )
        themePrefs.save(next)
        _uiState.value = _uiState.value.copy(themeConfig = next)
    }

    fun clearStatus() {
        _uiState.value = _uiState.value.copy(statusMessage = null)
    }
}
