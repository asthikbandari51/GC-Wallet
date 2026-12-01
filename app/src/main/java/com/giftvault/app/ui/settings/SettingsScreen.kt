package com.giftvault.app.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.giftvault.app.core.rupay.RuPayRedeemManager
import com.giftvault.app.domain.model.CardCategory
import com.giftvault.app.domain.model.GiftCard
import com.giftvault.app.ui.components.glass.*
import com.giftvault.app.ui.theme.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateToBackup: () -> Unit,
    onNavigateToReminders: () -> Unit,
    onNavigateToManageCards: () -> Unit = {},
    onNavigateToRuPayRedeem: () -> Unit = {},
    onNavigateToClaims: () -> Unit = {},
    onNavigateToArXRay: () -> Unit = {},
    onNavigateToAirGap: () -> Unit = {},
    onNavigateBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val tokens = currentGlassTokens()
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val ruPayRedeemManager = remember { RuPayRedeemManager(context) }

    var showRecycleBinDialog by remember { mutableStateOf(false) }
    var showCategoryExclusionDialog by remember { mutableStateOf(false) }
    var showExpiryWindowDialog by remember { mutableStateOf(false) }
    var showBalanceCheckDialog by remember { mutableStateOf(false) }
    var showEditNameDialog by remember { mutableStateOf(false) }
    var editNameText by remember(uiState.userName) { mutableStateOf(uiState.userName ?: "") }
    var showDecoyPinDialog by remember { mutableStateOf(false) }
    var decoyPinInput by remember { mutableStateOf("") }
    var showQuietHoursDialog by remember { mutableStateOf(false) }
    var showCustomSsidDialog by remember { mutableStateOf(false) }
    var showAdvancedShield by remember { mutableStateOf(false) }
    var showRulesAndAlerts by remember { mutableStateOf(false) }

    val nearbyWifiPermLauncher = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    } else null

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Settings",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        color = tokens.textPrimary
                    )
                },
                navigationIcon = {
                    LiquidGlassIconButton(
                        onClick = onNavigateBack,
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Navigate back",
                        size = 38.dp,
                        iconSize = 20.dp,
                        tokens = tokens,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // 1. Account & Cards
            SettingsGlassCard(title = "Account & Cards", icon = Icons.Rounded.CreditCard) {
                SettingsClickableRow(
                    title = "Display Name",
                    subtitle = if (!uiState.userName.isNullOrBlank()) uiState.userName!! else "Set name for greetings & card sharing",
                    icon = Icons.Rounded.Badge,
                    onClick = {
                        editNameText = uiState.userName ?: ""
                        showEditNameDialog = true
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.4f))
                SettingsClickableRow(
                    title = "Manage Bank Cards & Billing",
                    subtitle = "Card vault, billing due dates, NFC tap & camera OCR",
                    icon = Icons.Rounded.AccountBalanceWallet,
                    onClick = onNavigateToManageCards
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.4f))
                SettingsClickableRow(
                    title = "RuPay Rewards & Claims",
                    subtitle = "Concierge benefits browser & Truztee escalation claims",
                    icon = Icons.Rounded.WorkspacePremium,
                    onClick = onNavigateToRuPayRedeem
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.4f))
                SettingsClickableRow(
                    title = "Check Card Balance Portals",
                    subtitle = "Official portals (Myntra, Reliance, Apollo, Lakme, Decathlon, Kalyan)",
                    icon = Icons.Rounded.TravelExplore,
                    onClick = { showBalanceCheckDialog = true }
                )
            }

            // 2. Appearance & Experience
            SettingsGlassCard(title = "Appearance & Experience", icon = Icons.Rounded.Palette) {
                ThemeSelection(
                    selectedTheme = uiState.themeMode,
                    onThemeSelected = { viewModel.setThemeMode(it) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.4f))
                SettingsSwitchRow(
                    title = "Outdoor High-Contrast",
                    subtitle = "Boosted borders & crisp contrast under sunlight",
                    checked = uiState.isHighContrastOutdoor,
                    onCheckedChange = { viewModel.setHighContrastOutdoor(it) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.4f))
                SettingsSwitchRow(
                    title = "Tactile Material Haptics",
                    subtitle = "Subtle iOS-style tactile feedback on card interactions",
                    checked = uiState.isCardHapticsEnabled,
                    onCheckedChange = { viewModel.setCardHapticsEnabled(it) }
                )
            }

            // 3. Privacy & Security
            SettingsGlassCard(title = "Privacy & Security", icon = Icons.Rounded.Security) {
                SettingsSwitchRow(
                    title = "Biometric / PIN App Lock",
                    subtitle = "Lock vault access on launch",
                    checked = uiState.isAppLockEnabled,
                    onCheckedChange = { viewModel.toggleAppLock(it) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.4f))
                SettingsSwitchRow(
                    title = "Privacy Mode (Mask Balances)",
                    subtitle = "Hide amounts as ₹ •••• on Home & Cards",
                    checked = uiState.isPrivacyModeEnabled,
                    onCheckedChange = { viewModel.togglePrivacyMode(it) }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.4f))
                SettingsClickableRow(
                    title = "Duress / Decoy Vault PIN",
                    subtitle = if (uiState.hasDecoyPin) "Secondary duress PIN active" else "Configure secondary PIN opening an isolated decoy wallet",
                    icon = Icons.Rounded.Shield,
                    onClick = { showDecoyPinDialog = true }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.4f))
                SettingsClickableRow(
                    title = if (showAdvancedShield) "Hide Advanced Shield & Sensor Controls" else "Advanced Shield & Hardware Sensors",
                    subtitle = "CVV locks, per-field biometrics, Snatch-and-Run, USB/ADB & Store Wi-Fi triggers",
                    icon = if (showAdvancedShield) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    onClick = { showAdvancedShield = !showAdvancedShield }
                )

                AnimatedVisibility(visible = showAdvancedShield) {
                    Column(modifier = Modifier.padding(top = 10.dp)) {
                        SettingsSwitchRow(
                            title = "Mask Bank Card CVV by Default",
                            subtitle = "Hide CVV until explicitly tapped",
                            checked = uiState.hideBankCardCvv,
                            onCheckedChange = { viewModel.toggleHideBankCardCvv(it) }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.35f))
                        SettingsSwitchRow(
                            title = "Biometric Step-Up for CVV & PAN",
                            subtitle = "Verify credential before revealing CVV or copying sensitive digits",
                            checked = uiState.requireAuthForCvv || uiState.requireBiometricForSensitive,
                            onCheckedChange = {
                                viewModel.toggleRequireAuthForCvv(it)
                                viewModel.setRequireBiometricForSensitive(it)
                            }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.35f))
                        SettingsSwitchRow(
                            title = "Snatch-and-Run Dead-Man Switch",
                            subtitle = "Auto-locks vault & clears clipboard on violent snatch motion",
                            checked = uiState.isSnatchProtectionEnabled,
                            onCheckedChange = { viewModel.setSnatchProtectionEnabled(it) }
                        )
                        if (uiState.isSnatchProtectionEnabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LiquidGlassChip(
                                    selected = uiState.snatchSensitivity == "NORMAL",
                                    onClick = { viewModel.setSnatchSensitivity("NORMAL") },
                                    label = "Normal",
                                    tokens = tokens
                                )
                                LiquidGlassChip(
                                    selected = uiState.snatchSensitivity == "HIGH",
                                    onClick = { viewModel.setSnatchSensitivity("HIGH") },
                                    label = "High Sensitivity",
                                    tokens = tokens
                                )
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.35f))
                        SettingsSwitchRow(
                            title = "USB / ADB Forensics Shield",
                            subtitle = "Masks sensitive data while USB debugging or data host is active",
                            checked = uiState.isUsbForensicsLockoutEnabled,
                            onCheckedChange = { viewModel.setUsbForensicsLockoutEnabled(it) }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.35f))
                        SettingsSwitchRow(
                            title = "Store Wi-Fi Proximity Trigger (Zero-GPS)",
                            subtitle = "Matches store Wi-Fi names offline to surface matching vouchers",
                            checked = uiState.isStoreProximityEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    nearbyWifiPermLauncher?.launch(
                                        arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.BLUETOOTH_SCAN)
                                    )
                                }
                                viewModel.setStoreProximityEnabled(enabled)
                            }
                        )
                        if (uiState.isStoreProximityEnabled) {
                            Spacer(Modifier.height(6.dp))
                            SettingsClickableRow(
                                title = "Custom Store Wi-Fi Trigger",
                                subtitle = "Map a local store Wi-Fi SSID keyword to a brand",
                                icon = Icons.Rounded.Wifi,
                                onClick = { showCustomSsidDialog = true }
                            )
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.35f))
                        SettingsClickableRow(
                            title = "Claim History & Escalations",
                            subtitle = "Open offline Truztee order & support escalation log",
                            icon = Icons.Rounded.ReceiptLong,
                            onClick = onNavigateToClaims
                        )
                    }
                }
            }

            // 4. Backups, Transfers & Alerts
            val notifPermLauncher = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
            } else null

            SettingsGlassCard(title = "Backups, Transfers & Alerts", icon = Icons.Rounded.Storage) {
                SettingsClickableRow(
                    title = "Offline Encrypted Backup & Restore",
                    subtitle = if (uiState.changesSinceLastBackup > 0)
                        "${uiState.changesSinceLastBackup} unsaved changes • Export .giftvault file"
                    else
                        "Up to date • Export or restore password-protected vault",
                    icon = if (uiState.changesSinceLastBackup > 0) Icons.Rounded.WarningAmber else Icons.Rounded.FolderZip,
                    onClick = onNavigateToBackup
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.4f))
                SettingsClickableRow(
                    title = "Air-Gapped Hub & AR X-Ray",
                    subtitle = "QR Fountain Stream, Audio Chirp, 3-of-5 Key Shards",
                    icon = Icons.Rounded.QrCode2,
                    onClick = onNavigateToAirGap
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.4f))
                SettingsClickableRow(
                    title = "Expiry & Billing Reminders",
                    subtitle = "Highlight cards expiring within ${uiState.expiryAlertDays} days",
                    icon = Icons.Rounded.Alarm,
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermLauncher?.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        onNavigateToReminders()
                    }
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.4f))
                SettingsClickableRow(
                    title = if (showRulesAndAlerts) "Hide Balance Rules & Recycle Bin" else "Balance Rules, Quiet Hours & Recycle Bin",
                    subtitle = "${uiState.archivedCards.size} archived vouchers • Categories & alert window",
                    icon = if (showRulesAndAlerts) Icons.Rounded.ExpandLess else Icons.Rounded.Tune,
                    onClick = { showRulesAndAlerts = !showRulesAndAlerts }
                )

                AnimatedVisibility(visible = showRulesAndAlerts) {
                    Column(modifier = Modifier.padding(top = 10.dp)) {
                        val activeExcludedCount = CardCategory.entries.count { cat ->
                            uiState.excludedCategories.any { it.equals(cat.name, true) || it.equals(cat.displayName, true) }
                        }
                        SettingsClickableRow(
                            title = "Excluded Balance Categories",
                            subtitle = "$activeExcludedCount excluded from total balance",
                            icon = Icons.Rounded.FilterAlt,
                            onClick = { showCategoryExclusionDialog = true }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.35f))
                        SettingsClickableRow(
                            title = "Expiry Alert Window (${uiState.expiryAlertDays}d)",
                            subtitle = "Adjust how early cards show Expiring Soon badges",
                            icon = Icons.Rounded.DateRange,
                            onClick = { showExpiryWindowDialog = true }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.35f))
                        SettingsClickableRow(
                            title = "Notification Quiet Hours",
                            subtitle = if (uiState.quietHoursEnabled)
                                "Muted ${uiState.quietHoursStart}:00 – ${uiState.quietHoursEnd}:00"
                            else "Disabled",
                            icon = Icons.Rounded.Bedtime,
                            onClick = { showQuietHoursDialog = true }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.35f))
                        SettingsClickableRow(
                            title = "Recycle Bin / Archived Vouchers",
                            subtitle = "${uiState.archivedCards.size} vouchers archived",
                            icon = Icons.Rounded.DeleteSweep,
                            onClick = { showRecycleBinDialog = true }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = tokens.border.copy(alpha = 0.35f))
                        SettingsClickableRow(
                            title = "AR Card X-Ray Scanner",
                            subtitle = "Live camera card overlay",
                            icon = Icons.Rounded.ViewInAr,
                            onClick = onNavigateToArXRay
                        )
                    }
                }
            }

            // ℹ️ About Section
            SettingsGlassCard(title = "About", icon = Icons.Rounded.Info) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF584BF6), Color(0xFF7928CA))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.AccountBalanceWallet,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "GiftVault Pro V${uiState.appVersion}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        "Sovereign Offline Sanctuary for Bank Cards & Gift Vouchers",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "100% Offline • AES-256-GCM Hardware Encrypted",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF10B981),
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(Modifier.height(14.dp))

                    // Asthik Bandari's Digital Signature Seal
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xFF0F172A),
                        border = androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFF334155)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    Icons.Rounded.Verified,
                                    contentDescription = null,
                                    tint = Color(0xFF38BDF8),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "DIGITAL SIGNATURE",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 1.5.sp
                                )
                            }

                            Spacer(Modifier.height(8.dp))

                            // Stylized Signature Display with perfected alignment
                            Text(
                                text = "Asthik Bandari",
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Cursive,
                                    fontWeight = FontWeight.Normal,
                                    letterSpacing = 1.2.sp,
                                    lineHeight = 38.sp
                                ),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                color = Color(0xFFF8FAFC),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )

                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Architected & Designed with Precision by Asthik Bandari",
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                color = Color(0xFFA5B4FC),
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    // ── Edit Display Name Dialog ──
    if (showEditNameDialog) {
        LiquidGlassDialog(
            onDismissRequest = { showEditNameDialog = false },
            title = "Set Your Display Name",
            tokens = tokens,
            confirmButton = {
                LiquidGlassButton(
                    onClick = {
                        viewModel.setUserName(editNameText.trim())
                        showEditNameDialog = false
                    },
                    text = "Save",
                    style = GlassButtonStyle.PRIMARY,
                    tokens = tokens
                )
            },
            dismissButton = {
                LiquidGlassButton(
                    onClick = { showEditNameDialog = false },
                    text = "Cancel",
                    style = GlassButtonStyle.SECONDARY,
                    tokens = tokens
                )
            }
        ) {
            Text(
                "Your name is used for the app greeting and when sharing gift cards. The developer signature in About remains Asthik Bandari.",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = editNameText,
                onValueChange = { editNameText = it },
                label = { Text("Your Name") },
                placeholder = { Text("Enter your name", color = tokens.textTertiary) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    // ── Recycle Bin Dialog ──
    if (showRecycleBinDialog) {
        LiquidGlassDialog(
            onDismissRequest = { showRecycleBinDialog = false },
            title = "Recycle Bin (${uiState.archivedCards.size})",
            tokens = tokens,
            confirmButton = if (uiState.archivedCards.isNotEmpty()) {
                {
                    LiquidGlassButton(
                        onClick = {
                            viewModel.emptyRecycleBin()
                            showRecycleBinDialog = false
                        },
                        text = "Empty Bin",
                        style = GlassButtonStyle.PRIMARY,
                        tokens = tokens
                    )
                }
            } else null,
            dismissButton = {
                LiquidGlassButton(
                    onClick = { showRecycleBinDialog = false },
                    text = "Close",
                    style = GlassButtonStyle.SECONDARY,
                    tokens = tokens
                )
            }
        ) {
            if (uiState.archivedCards.isEmpty()) {
                Text(
                    "The recycle bin is empty. Archived vouchers will appear here for safe recovery or permanent deletion.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.textSecondary
                )
            } else {
                Text(
                    "Archived vouchers are excluded from your active vault but can be restored anytime.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
                Spacer(Modifier.height(12.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                ) {
                    items(uiState.archivedCards, key = { it.id }) { card ->
                        LiquidGlassSurface(
                            shape = RoundedCornerShape(14.dp),
                            surfaceBrush = tokens.surfaceGradient,
                            borderBrush = tokens.borderGradient,
                            borderWidth = 1.dp,
                            tokens = tokens,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        card.merchantName,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = tokens.textPrimary
                                    )
                                    Text(
                                        "INR ${card.balance.toInt()} • Code: •• ${card.cardNumber.takeLast(4)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.textSecondary
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    LiquidGlassIconButton(
                                        onClick = { viewModel.restoreArchivedCard(card.id) },
                                        icon = Icons.Rounded.Restore,
                                        contentDescription = "Restore",
                                        size = 32.dp,
                                        iconSize = 16.dp,
                                        tint = tokens.primaryAccent,
                                        tokens = tokens
                                    )
                                    LiquidGlassIconButton(
                                        onClick = { viewModel.deleteCardPermanently(card.id) },
                                        icon = Icons.Rounded.DeleteForever,
                                        contentDescription = "Delete Permanently",
                                        size = 32.dp,
                                        iconSize = 16.dp,
                                        tint = Color(0xFFEF4444),
                                        tokens = tokens
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Excluded Categories Dialog ──
    if (showCategoryExclusionDialog) {
        LiquidGlassDialog(
            onDismissRequest = { showCategoryExclusionDialog = false },
            title = "Exclude Categories from Balance",
            tokens = tokens,
            confirmButton = {
                LiquidGlassButton(
                    onClick = { showCategoryExclusionDialog = false },
                    text = "Done",
                    style = GlassButtonStyle.PRIMARY,
                    tokens = tokens
                )
            }
        ) {
            Text(
                "Selected categories will be excluded from the Total Vault Balance calculation on Home and Vault screens:",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
            ) {
                items(CardCategory.entries.toTypedArray()) { cat ->
                    val isExcluded = uiState.excludedCategories.any {
                        it.equals(cat.name, ignoreCase = true) || it.equals(cat.displayName, ignoreCase = true)
                    }
                    LiquidGlassSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.toggleExcludedCategory(cat.name) },
                        shape = RoundedCornerShape(12.dp),
                        surfaceBrush = if (isExcluded) tokens.elevatedGradient else tokens.surfaceGradient,
                        borderBrush = if (isExcluded) tokens.activeBorderGradient else tokens.borderGradient,
                        borderWidth = 1.dp,
                        tokens = tokens
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isExcluded,
                                onCheckedChange = { viewModel.toggleExcludedCategory(cat.name) }
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    cat.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isExcluded) FontWeight.Bold else FontWeight.Normal,
                                    color = tokens.textPrimary
                                )
                                if (cat == CardCategory.OTT_STREAMING) {
                                    Text(
                                        "Recommended (Subscription / Non-monetary)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.textTertiary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Expiry Alert Window Dialog ──
    if (showExpiryWindowDialog) {
        val windowOptions = listOf(7, 15, 30, 60)
        LiquidGlassDialog(
            onDismissRequest = { showExpiryWindowDialog = false },
            title = "Expiry Alert Window",
            tokens = tokens,
            dismissButton = {
                LiquidGlassButton(
                    onClick = { showExpiryWindowDialog = false },
                    text = "Close",
                    style = GlassButtonStyle.SECONDARY,
                    tokens = tokens
                )
            }
        ) {
            Text(
                "Vouchers expiring within this timeframe will appear in the Expiring Cards carousel on Home:",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(12.dp))
            windowOptions.forEach { days ->
                val isSelected = uiState.expiryAlertDays == days
                LiquidGlassSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable {
                            viewModel.setExpiryAlertDays(days)
                            showExpiryWindowDialog = false
                        },
                    shape = RoundedCornerShape(12.dp),
                    surfaceBrush = if (isSelected) tokens.elevatedGradient else tokens.surfaceGradient,
                    borderBrush = if (isSelected) tokens.activeBorderGradient else tokens.borderGradient,
                    borderWidth = 1.dp,
                    tokens = tokens
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isSelected) "✓ $days Days" else "$days Days",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) tokens.primaryAccent else tokens.textPrimary
                        )
                        if (isSelected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = tokens.primaryAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // ── Gift Card Balance Check Dialog ──
    if (showBalanceCheckDialog) {
        BrandBalanceCheckDialog(
            onDismissRequest = { showBalanceCheckDialog = false },
            tokens = tokens
        )
    }

    // ── Duress / Decoy PIN Dialog ──
    if (showDecoyPinDialog) {
        LiquidGlassDialog(
            onDismissRequest = { showDecoyPinDialog = false },
            title = "Decoy Vault Mode",
            tokens = tokens,
            confirmButton = {
                LiquidGlassButton(
                    onClick = {
                        val pin = decoyPinInput.trim()
                        if (pin.length >= 4) {
                            viewModel.setDecoyPin(pin)
                            showDecoyPinDialog = false
                            Toast.makeText(context, "Decoy PIN saved", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "PIN must be at least 4 digits", Toast.LENGTH_SHORT).show()
                        }
                    },
                    text = "Save PIN",
                    style = GlassButtonStyle.PRIMARY,
                    tokens = tokens
                )
            },
            dismissButton = {
                if (uiState.hasDecoyPin) {
                    LiquidGlassButton(
                        onClick = {
                            viewModel.setDecoyPin(null)
                            showDecoyPinDialog = false
                            Toast.makeText(context, "Decoy PIN disabled", Toast.LENGTH_SHORT).show()
                        },
                        text = "Disable Decoy",
                        style = GlassButtonStyle.SECONDARY,
                        tokens = tokens
                    )
                } else {
                    LiquidGlassButton(
                        onClick = { showDecoyPinDialog = false },
                        text = "Cancel",
                        style = GlassButtonStyle.SECONDARY,
                        tokens = tokens
                    )
                }
            }
        ) {
            Text(
                "Entering this secondary PIN on the unlock screen opens a completely isolated decoy profile with zero access to your real gift cards or bank cards.",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = decoyPinInput,
                onValueChange = { decoyPinInput = it.filter { c -> c.isDigit() }.take(6) },
                label = { Text("Secondary Decoy PIN (4-6 Digits)") },
                placeholder = { Text("e.g. 9999", color = tokens.textTertiary) },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword),
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    // ── Notification Quiet Hours Dialog ──
    if (showQuietHoursDialog) {
        var quietEnabled by remember { mutableStateOf(uiState.quietHoursEnabled) }
        var startHour by remember { mutableStateOf(uiState.quietHoursStart) }
        var endHour by remember { mutableStateOf(uiState.quietHoursEnd) }

        LiquidGlassDialog(
            onDismissRequest = { showQuietHoursDialog = false },
            title = "Notification Quiet Hours",
            tokens = tokens,
            confirmButton = {
                LiquidGlassButton(
                    onClick = {
                        viewModel.setQuietHours(quietEnabled, startHour, endHour)
                        showQuietHoursDialog = false
                        Toast.makeText(context, "Quiet hours updated", Toast.LENGTH_SHORT).show()
                    },
                    text = "Save",
                    style = GlassButtonStyle.PRIMARY,
                    tokens = tokens
                )
            },
            dismissButton = {
                LiquidGlassButton(
                    onClick = { showQuietHoursDialog = false },
                    text = "Cancel",
                    style = GlassButtonStyle.SECONDARY,
                    tokens = tokens
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsSwitchRow(
                    title = "Enable Quiet Hours",
                    subtitle = "Mute non-urgent notifications during scheduled hours",
                    checked = quietEnabled,
                    onCheckedChange = { quietEnabled = it }
                )
                if (quietEnabled) {
                    Text(
                        "Silent Window: $startHour:00 to $endHour:00",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = tokens.primaryAccent
                    )
                    Text(
                        "Expiry alerts scheduled during quiet hours will be suppressed until morning.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                }
            }
        }
    }

    // ── Custom Store Wi-Fi SSID Dialog ──
    if (showCustomSsidDialog) {
        var ssidKw by remember { mutableStateOf("") }
        var merchantName by remember { mutableStateOf("") }
        LiquidGlassDialog(
            onDismissRequest = { showCustomSsidDialog = false },
            title = "Add Store SSID Trigger",
            tokens = tokens,
            confirmButton = {
                LiquidGlassButton(
                    onClick = {
                        viewModel.addCustomMerchantSsid(ssidKw, merchantName)
                        showCustomSsidDialog = false
                        Toast.makeText(context, "Custom store trigger saved", Toast.LENGTH_SHORT).show()
                    },
                    text = "Save Rule",
                    style = GlassButtonStyle.PRIMARY,
                    enabled = ssidKw.isNotBlank() && merchantName.isNotBlank(),
                    tokens = tokens
                )
            },
            dismissButton = {
                LiquidGlassButton(
                    onClick = { showCustomSsidDialog = false },
                    text = "Cancel",
                    style = GlassButtonStyle.SUBTLE,
                    tokens = tokens
                )
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = ssidKw,
                    onValueChange = { ssidKw = it },
                    label = { Text("Wi-Fi SSID / Beacon Keyword") },
                    placeholder = { Text("e.g. Starbucks_Guest", color = tokens.textTertiary) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = merchantName,
                    onValueChange = { merchantName = it },
                    label = { Text("Matching Gift Card Brand") },
                    placeholder = { Text("e.g. Starbucks", color = tokens.textTertiary) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun SettingsGlassCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = currentGlassTokens()
    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = LiquidGlassTokens.ShapeLarge,
        tokens = tokens
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tokens.primaryAccent.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tokens.primaryAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = tokens.textPrimary
                )
            }
            content()
        }
    }
}

@Composable
fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val tokens = currentGlassTokens()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = tokens.primaryAccent
            )
        )
    }
}

@Composable
fun SettingsClickableRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val tokens = currentGlassTokens()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tokens.iconSecondary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = tokens.iconSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
fun ThemeSelection(
    selectedTheme: ThemeMode,
    onThemeSelected: (ThemeMode) -> Unit
) {
    val tokens = currentGlassTokens()
    val themes = listOf(
        Pair(ThemeMode.LIGHT, "Light (Clean Classic)"),
        Pair(ThemeMode.LIQUID_GLASS, "iOS Liquid Glass")
    )

    Column(modifier = Modifier.selectableGroup()) {
        themes.forEach { (mode, label) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .selectable(
                        selected = (mode == selectedTheme),
                        onClick = { onThemeSelected(mode) },
                        role = Role.RadioButton
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = (mode == selectedTheme),
                    onClick = null,
                    colors = RadioButtonDefaults.colors(selectedColor = tokens.primaryAccent)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (mode == selectedTheme) FontWeight.Bold else FontWeight.Normal,
                    color = tokens.textPrimary
                )
            }
        }
    }
}

data class BrandBalancePortal(
    val brandName: String,
    val category: String,
    val url: String,
    val note: String
)

private val balancePortals = listOf(
    BrandBalancePortal(
        brandName = "Myntra",
        category = "Shopping",
        url = "https://www.myntra.com/giftcard",
        note = "Official Myntra gift card balance & management portal"
    ),
    BrandBalancePortal(
        brandName = "Reliance Digital",
        category = "Electronics",
        url = "https://www.gyftr.com/",
        note = "Gyftr Reliance Digital voucher balance portal"
    ),
    BrandBalancePortal(
        brandName = "Apollo Pharmacy",
        category = "Pharmacy",
        url = "https://at.valuedesign.co.in/vdt/merchant/apollo/",
        note = "ValueDesign Apollo Pharmacy balance check portal"
    ),
    BrandBalancePortal(
        brandName = "Lakme Salon",
        category = "Spa & Salon",
        url = "https://www.woohoo.in/profile/check-balance",
        note = "Woohoo Lakme Salon card balance check portal"
    ),
    BrandBalancePortal(
        brandName = "Decathlon",
        category = "Sports",
        url = "https://www.decathlon.in/account/wallet?tab=wallet",
        note = "Decathlon wallet & gift card balance check"
    ),
    BrandBalancePortal(
        brandName = "Kalyan Jewellers",
        category = "Jewellery",
        url = "https://www.kalyanjewellers.net/gift-card/public/check-balance?utm_source=chatgpt.com",
        note = "Kalyan Jewellers official public balance check"
    )
)

@Composable
private fun BrandBalanceCheckDialog(
    onDismissRequest: () -> Unit,
    tokens: LiquidGlassTokens
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val clipboardManager = LocalClipboardManager.current

    val filtered = remember(query) {
        if (query.isBlank()) balancePortals
        else balancePortals.filter {
            it.brandName.contains(query.trim(), ignoreCase = true) ||
            it.category.contains(query.trim(), ignoreCase = true)
        }
    }

    LiquidGlassDialog(
        onDismissRequest = onDismissRequest,
        title = "Check Card Balance",
        tokens = tokens,
        dismissButton = {
            LiquidGlassButton(
                onClick = onDismissRequest,
                text = "Close",
                style = GlassButtonStyle.SECONDARY,
                tokens = tokens
            )
        }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "Access official merchant portals directly to verify card balance and validity:",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary
            )

            LiquidGlassSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = "Search brand or category...",
                tokens = tokens,
                modifier = Modifier.fillMaxWidth()
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.brandName }) { portal ->
                    LiquidGlassSurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        surfaceBrush = tokens.surfaceGradient,
                        borderBrush = tokens.borderGradient,
                        borderWidth = 1.dp,
                        tokens = tokens
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = portal.brandName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = tokens.textPrimary
                                )

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = tokens.primaryAccent.copy(alpha = 0.12f)
                                ) {
                                    Text(
                                        text = portal.category,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.primaryAccent,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            Spacer(Modifier.height(4.dp))

                            Text(
                                text = portal.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textSecondary,
                                fontSize = 11.sp
                            )

                            Spacer(Modifier.height(8.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LiquidGlassButton(
                                    onClick = {
                                        try {
                                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(portal.url)).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    text = "Open Portal",
                                    icon = Icons.Rounded.OpenInNew,
                                    style = GlassButtonStyle.PRIMARY,
                                    height = 36.dp,
                                    tokens = tokens
                                )

                                LiquidGlassIconButton(
                                    onClick = {
                                        clipboardManager.setText(AnnotatedString(portal.url))
                                        Toast.makeText(context, "${portal.brandName} link copied!", Toast.LENGTH_SHORT).show()
                                    },
                                    icon = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy Link",
                                    size = 36.dp,
                                    iconSize = 16.dp,
                                    tokens = tokens
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
