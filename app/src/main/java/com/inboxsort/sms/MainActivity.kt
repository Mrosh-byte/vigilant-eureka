package com.inboxsort.sms

import android.Manifest
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Telephony
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.inboxsort.sms.data.AppThemeMode
import com.inboxsort.sms.data.BackupState
import com.inboxsort.sms.data.PalettePreset
import com.inboxsort.sms.data.SimCardInfo
import com.inboxsort.sms.data.SmsCategory
import com.inboxsort.sms.data.SmsMessage
import com.inboxsort.sms.data.SmsThread
import com.inboxsort.sms.data.ThemeConfig
import com.inboxsort.sms.data.TxnType
import com.inboxsort.sms.ui.AdaptiveCard
import com.inboxsort.sms.ui.InboxSortTheme
import com.inboxsort.sms.ui.InboxViewModel
import com.inboxsort.sms.ui.LocalIsLiquidGlass
import com.inboxsort.sms.ui.ThemeBackdrop
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val vm: InboxViewModel = viewModel()
            val state by vm.uiState.collectAsState()
            InboxSortTheme(config = state.themeConfig) {
                ThemeBackdrop {
                    InboxSortApp(vm = vm, state = state)
                }
            }
        }
    }
}

private fun isDefaultSmsApp(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val roleManager = context.getSystemService(RoleManager::class.java)
        roleManager?.isRoleHeld(RoleManager.ROLE_SMS) == true
    } else {
        Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
    }
}

private fun formatTime(timestamp: Long): String {
    val now = Calendar.getInstance()
    val cal = Calendar.getInstance().apply { timeInMillis = timestamp }
    return if (now.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)
    ) {
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(timestamp))
    } else {
        SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(timestamp))
    }
}

private fun formatDateTime(timestamp: Long): String {
    return SimpleDateFormat("dd MMM yyyy, h:mm a", Locale.getDefault()).format(Date(timestamp))
}

private fun formatRupees(amount: Double): String {
    val nf = NumberFormat.getCurrencyInstance(Locale("en", "IN"))
    return nf.format(amount)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxSortApp(vm: InboxViewModel, state: com.inboxsort.sms.ui.InboxUiState) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val isGlass = LocalIsLiquidGlass.current

    var hasSmsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var isDefault by remember { mutableStateOf(isDefaultSmsApp(context)) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }

    val requiredPerms = remember {
        mutableListOf(
            Manifest.permission.READ_SMS,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_PHONE_STATE
        ).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasSmsPermission = results[Manifest.permission.READ_SMS] == true
        if (hasSmsPermission) vm.refresh()
    }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        isDefault = isDefaultSmsApp(context)
        vm.refresh()
    }

    val googleSignInLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        val account = runCatching { task.result }.getOrNull()
        vm.onGoogleAccountConnected(account)
    }

    LaunchedEffect(hasSmsPermission) {
        if (hasSmsPermission) {
            vm.refresh()
        } else {
            permissionLauncher.launch(requiredPerms)
        }
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearStatus()
        }
    }

    val openThread = state.selectedThreadId?.let { tid ->
        state.threads.find { it.threadId == tid }
    }

    if (openThread != null) {
        ThreadDetailScreen(
            thread = openThread,
            messages = state.allMessages.filter { it.threadId == openThread.threadId }
                .sortedBy { it.timestamp },
            activeSims = state.activeSims,
            onBack = { vm.closeThread() },
            onSend = { text, subId -> vm.sendReply(openThread.address, text, subId) },
            onToggleStar = { id -> vm.toggleStar(id) },
            onDelete = { id -> vm.deleteMessage(id) }
        )
        return
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface
                ),
                title = {
                    Column {
                        Text("InboxSort", fontWeight = FontWeight.Bold)
                        if (state.activeSims.size >= 2) {
                            Text(
                                state.activeSims.joinToString("  •  ") { it.label },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showBackupDialog = true }) {
                        Icon(Icons.Default.CloudUpload, contentDescription = "Google Drive Backup")
                    }
                    IconButton(onClick = { showThemeDialog = true }) {
                        Icon(Icons.Default.Palette, contentDescription = "Themes")
                    }
                    IconButton(onClick = { vm.refresh() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = if (isGlass) {
                    MaterialTheme.colorScheme.surface
                } else {
                    NavigationBarDefaults.containerColor
                }
            ) {
                SmsCategory.entries.forEach { category ->
                    val icon = when (category) {
                        SmsCategory.PERSONAL -> Icons.Default.Person
                        SmsCategory.TRANSACTIONS -> Icons.Default.AccountBalanceWallet
                        SmsCategory.OTP -> Icons.Default.Key
                        SmsCategory.PROMOTIONS -> Icons.Default.LocalOffer
                    }
                    val unreadCount = state.threads
                        .filter { it.category == category }
                        .sumOf { it.unreadCount }

                    NavigationBarItem(
                        selected = state.selectedCategory == category,
                        onClick = { vm.selectCategory(category) },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (unreadCount > 0) {
                                        Badge { Text(if (unreadCount > 99) "99+" else "$unreadCount") }
                                    }
                                }
                            ) {
                                Icon(icon, contentDescription = category.label)
                            }
                        },
                        label = { Text(category.label) }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!isDefault) {
                DefaultSmsBanner(
                    onSetDefault = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val roleManager = context.getSystemService(RoleManager::class.java)
                            if (roleManager?.isRoleAvailable(RoleManager.ROLE_SMS) == true) {
                                roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS))
                            }
                        } else {
                            val intent = Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).apply {
                                putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
                            }
                            roleLauncher.launch(intent)
                        }
                    }
                )
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { vm.updateSearch(it) },
                placeholder = { Text("Search sender or message...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { vm.updateSearch("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedContainerColor = MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            when (state.selectedCategory) {
                SmsCategory.TRANSACTIONS -> {
                    AdaptiveCard(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(
                            alpha = if (isGlass) 0.72f else 1f
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text("This Month Spent", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    formatRupees(state.financeSummary.totalDebit),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Credited", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    formatRupees(state.financeSummary.totalCredit),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
                SmsCategory.OTP -> {
                    if (state.expiredOtpCount > 0) {
                        AdaptiveCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${state.expiredOtpCount} OTP(s) older than ${state.otpRetentionHours}h",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                TextButton(onClick = { vm.cleanExpiredOtps() }) {
                                    Text("Clean Now")
                                }
                            }
                        }
                    }
                }
                else -> Unit
            }

            if (!hasSmsPermission) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("SMS & Phone permissions are needed to sort messages and detect SIM slots.")
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { permissionLauncher.launch(requiredPerms) }) {
                            Text("Grant Permissions")
                        }
                    }
                }
            } else {
                val q = state.searchQuery.trim()
                val filteredThreads = state.threads.filter { thread ->
                    val matchesCategory = q.isNotEmpty() || thread.category == state.selectedCategory
                    val matchesQuery = q.isEmpty() ||
                        thread.displayName.contains(q, ignoreCase = true) ||
                        thread.lastMessage.body.contains(q, ignoreCase = true)
                    matchesCategory && matchesQuery
                }

                if (state.isLoading && filteredThreads.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (filteredThreads.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "No ${state.selectedCategory.label.lowercase()} messages found",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredThreads, key = { it.threadId }) { thread ->
                            ThreadRowCard(
                                thread = thread,
                                onClick = { vm.openThread(thread.threadId) },
                                onCopyOtp = { otp ->
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("OTP", otp))
                                    Toast.makeText(context, "OTP $otp copied", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBackupDialog) {
        GoogleDriveBackupDialog(
            backupState = state.backupState,
            onConnect = { googleSignInLauncher.launch(vm.getGoogleSignInIntent()) },
            onDisconnect = { vm.disconnectGoogleDrive() },
            onBackupNow = { vm.backupToGoogleDrive() },
            onRestoreNow = { vm.restoreFromGoogleDrive() },
            onDismiss = { showBackupDialog = false }
        )
    }

    if (showThemeDialog) {
        ThemeCustomizationDialog(
            config = state.themeConfig,
            onModeChange = { vm.updateThemeMode(it) },
            onPresetChange = { vm.updatePalettePreset(it) },
            onCustomAccentChange = { vm.updateCustomAccent(it) },
            onDismiss = { showThemeDialog = false }
        )
    }

    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("OTP Auto-Clean Window") },
            text = {
                Column {
                    Text(
                        "Choose how old an OTP message should be before 'Clean Now' removes it:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(12.dp))
                    listOf(24 to "24 hours", 72 to "3 days", 168 to "7 days").forEach { (hours, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.updateOtpRetentionHours(hours) }
                                .padding(vertical = 4.dp)
                        ) {
                            RadioButton(
                                selected = state.otpRetentionHours == hours,
                                onClick = { vm.updateOtpRetentionHours(hours) }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSettingsDialog = false }) { Text("Done") }
            }
        )
    }
}

@Composable
private fun GoogleDriveBackupDialog(
    backupState: BackupState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onBackupNow: () -> Unit,
    onRestoreNow: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.CloudDone, contentDescription = null) },
        title = { Text("Google Drive Backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Backups are saved privately to your Google Drive appDataFolder (hidden from regular Drive files).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (backupState.connectedEmail == null) {
                    Button(
                        onClick = onConnect,
                        enabled = !backupState.isBusy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AccountCircle, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Connect Google Account")
                    }
                } else {
                    AdaptiveCard(
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                "Connected",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                backupState.connectedEmail,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (backupState.lastBackupTime > 0L) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Last backup: ${formatDateTime(backupState.lastBackupTime)} (${backupState.lastBackupCount} SMS)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "No backup uploaded yet",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = onBackupNow,
                            enabled = !backupState.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Backup")
                        }
                        OutlinedButton(
                            onClick = onRestoreNow,
                            enabled = !backupState.isBusy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Restore")
                        }
                    }

                    TextButton(
                        onClick = onDisconnect,
                        enabled = !backupState.isBusy,
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Disconnect Account")
                    }
                }

                if (backupState.isBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (!backupState.statusText.isNullOrBlank()) {
                    Text(
                        backupState.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun ThemeCustomizationDialog(
    config: ThemeConfig,
    onModeChange: (AppThemeMode) -> Unit,
    onPresetChange: (PalettePreset) -> Unit,
    onCustomAccentChange: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val activeColor = Color(config.activeAccentArgb)
    var red by remember(config.activeAccentArgb) { mutableFloatStateOf(activeColor.red) }
    var green by remember(config.activeAccentArgb) { mutableFloatStateOf(activeColor.green) }
    var blue by remember(config.activeAccentArgb) { mutableFloatStateOf(activeColor.blue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Themes & Palette") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Appearance", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                AppThemeMode.entries.chunked(2).forEach { rowModes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowModes.forEach { mode ->
                            FilterChip(
                                selected = config.mode == mode,
                                onClick = { onModeChange(mode) },
                                label = { Text(mode.label, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }

                Spacer(Modifier.height(14.dp))
                Text("Color Palette", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(PalettePreset.entries) { preset ->
                        val swatchColor = if (preset == PalettePreset.CUSTOM) {
                            Color(red, green, blue)
                        } else {
                            Color(preset.accentHex)
                        }
                        val selected = config.preset == preset
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface
                                        else Color.Gray.copy(alpha = 0.4f),
                                        shape = CircleShape
                                    )
                                    .clickable { onPresetChange(preset) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (preset == PalettePreset.CUSTOM) {
                                    Icon(
                                        Icons.Default.Tune,
                                        contentDescription = "Custom",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else if (selected) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = "Selected",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(preset.label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("Custom Accent Mixer (RGB)", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(4.dp))
                val preview = Color(red, green, blue)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(preview)
                    )
                    Text(
                        String.format("#%06X", preview.toArgb() and 0xFFFFFF),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text("R", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = red,
                    onValueChange = { red = it },
                    onValueChangeFinished = { onCustomAccentChange(Color(red, green, blue).toArgb()) }
                )
                Text("G", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = green,
                    onValueChange = { green = it },
                    onValueChangeFinished = { onCustomAccentChange(Color(red, green, blue).toArgb()) }
                )
                Text("B", style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = blue,
                    onValueChange = { blue = it },
                    onValueChangeFinished = { onCustomAccentChange(Color(red, green, blue).toArgb()) }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun DefaultSmsBanner(onSetDefault: () -> Unit) {
    AdaptiveCard(
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Set as default SMS app to auto-delete OTPs, restore backups & receive SIM-tagged alerts",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onSetDefault) { Text("Set") }
        }
    }
}

@Composable
private fun SimBadge(label: String) {
    val isSim2 = label.contains("2")
    val tint = if (isSim2) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(0.5.dp, tint.copy(alpha = 0.45f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun ThreadRowCard(
    thread: SmsThread,
    onClick: () -> Unit,
    onCopyOtp: (String) -> Unit
) {
    val msg = thread.lastMessage
    val initials = thread.displayName.take(2).uppercase()

    AdaptiveCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    initials,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        thread.displayName,
                        fontWeight = if (thread.unreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        formatTime(msg.timestamp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    msg.body,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val simLabel = msg.simSlotLabel ?: thread.preferredSimLabel
                    if (!simLabel.isNullOrBlank()) {
                        SimBadge(simLabel)
                    }
                    if (msg.otpCode != null) {
                        AssistChip(
                            onClick = { onCopyOtp(msg.otpCode) },
                            label = { Text("Copy ${msg.otpCode}") },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                    if (msg.transaction != null) {
                        val txn = msg.transaction
                        val sign = if (txn.type == TxnType.CREDIT) "+" else "-"
                        val color = if (txn.type == TxnType.CREDIT) Color(0xFF1B8A5A) else Color(0xFFC62828)
                        Text(
                            "$sign${formatRupees(txn.amount)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = color
                        )
                    }
                    if (thread.isStarred) {
                        Icon(
                            Icons.Default.Star,
                            contentDescription = "Starred",
                            tint = Color(0xFFD99B00),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThreadDetailScreen(
    thread: SmsThread,
    messages: List<SmsMessage>,
    activeSims: List<SimCardInfo>,
    onBack: () -> Unit,
    onSend: (String, Int) -> Unit,
    onToggleStar: (Long) -> Unit,
    onDelete: (Long) -> Unit
) {
    val context = LocalContext.current
    val isGlass = LocalIsLiquidGlass.current
    var draft by remember { mutableStateOf("") }

    var selectedSubId by remember(thread.threadId, activeSims) {
        val preferred = thread.preferredSubId
        mutableIntStateOf(
            when {
                preferred >= 0 && (activeSims.isEmpty() || activeSims.any { it.subscriptionId == preferred }) -> preferred
                activeSims.isNotEmpty() -> activeSims.first().subscriptionId
                else -> -1
            }
        )
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.surface
                ),
                title = {
                    Column {
                        Text(thread.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!thread.preferredSimLabel.isNullOrBlank()) {
                            Text(
                                "Last received on ${thread.preferredSimLabel}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = if (isGlass) 0.dp else 3.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    if (activeSims.size >= 2) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(bottom = 6.dp)
                        ) {
                            Text(
                                "Reply with:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            activeSims.forEach { sim ->
                                FilterChip(
                                    selected = selectedSubId == sim.subscriptionId,
                                    onClick = { selectedSubId = sim.subscriptionId },
                                    label = { Text(sim.label, style = MaterialTheme.typography.labelSmall) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.SimCard,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            placeholder = { Text("Type a message") },
                            modifier = Modifier.weight(1f),
                            maxLines = 4,
                            shape = RoundedCornerShape(24.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        FilledIconButton(
                            onClick = {
                                if (draft.isNotBlank()) {
                                    onSend(draft, selectedSubId)
                                    draft = ""
                                }
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (msg.isSentByMe) Alignment.End else Alignment.Start
                ) {
                    AdaptiveCard(
                        containerColor = if (msg.isSentByMe) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.widthIn(max = 310.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                msg.body,
                                color = if (msg.isSentByMe) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    formatTime(msg.timestamp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (msg.isSentByMe)
                                        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!msg.simSlotLabel.isNullOrBlank()) {
                                    Text(
                                        msg.simSlotLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (msg.isSentByMe)
                                            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f)
                                        else MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = { onToggleStar(msg.id) },
                                    modifier = Modifier.size(20.dp)
                                ) {
                                    Icon(
                                        if (msg.isStarred) Icons.Default.Star else Icons.Default.StarBorder,
                                        contentDescription = "Star",
                                        modifier = Modifier.size(16.dp),
                                        tint = if (msg.isStarred) Color(0xFFD99B00)
                                        else if (msg.isSentByMe) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { onDelete(msg.id) },
                                    modifier = Modifier.size(20.dp)
                                ) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = "Delete",
                                        modifier = Modifier.size(16.dp),
                                        tint = if (msg.isSentByMe) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (msg.otpCode != null) {
                                Spacer(Modifier.height(4.dp))
                                AssistChip(
                                    onClick = {
                                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cb.setPrimaryClip(ClipData.newPlainText("OTP", msg.otpCode))
                                        Toast.makeText(context, "OTP ${msg.otpCode} copied", Toast.LENGTH_SHORT).show()
                                    },
                                    label = { Text("Copy OTP ${msg.otpCode}") }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
