package com.giftvault.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.navigation.compose.rememberNavController
import com.giftvault.app.core.haptics.CardHapticProfile
import com.giftvault.app.core.haptics.CardHapticsManager
import com.giftvault.app.core.ingestion.SmartIngestionManager
import com.giftvault.app.core.security.AntiTheftSensorManager
import com.giftvault.app.core.security.BiometricAuthManager
import com.giftvault.app.core.security.SteganographyManager
import com.giftvault.app.core.sharing.BurnerCardManager
import com.giftvault.app.core.sharing.BurnerCardPayload
import com.giftvault.app.core.shortcuts.ShortcutHelper
import com.giftvault.app.core.theme.ThemeManager
import com.giftvault.app.ui.components.BurnerViewerDialog
import com.giftvault.app.ui.navigation.GiftVaultBottomNavBar
import com.giftvault.app.ui.navigation.GiftVaultNavGraph
import com.giftvault.app.ui.navigation.Screen
import com.giftvault.app.ui.onboarding.OnboardingScreen
import com.giftvault.app.ui.security.AppLockScreen
import com.giftvault.app.ui.theme.GiftVaultTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject
    lateinit var themeManager: ThemeManager

    @Inject
    lateinit var biometricAuthManager: BiometricAuthManager

    @Inject
    lateinit var smartIngestionManager: SmartIngestionManager

    @Inject
    lateinit var antiTheftSensorManager: AntiTheftSensorManager

    @Inject
    lateinit var steganographyManager: SteganographyManager

    @Inject
    lateinit var hapticsManager: CardHapticsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val themeMode by themeManager.themeMode.collectAsState()
            val isOnboardingCompleted by themeManager.isOnboardingCompleted.collectAsState()
            val isAppLockEnabled by themeManager.isAppLockEnabled.collectAsState()
            val isPrivacyMode by themeManager.isPrivacyModeEnabled.collectAsState()
            val userName by themeManager.userName.collectAsState()
            val appPin by themeManager.appPin.collectAsState()
            val decoyPin by themeManager.decoyPin.collectAsState()

            var isAppLocked by remember { mutableStateOf(isAppLockEnabled || appPin != null) }
            var incomingBurnerPayload by remember { mutableStateOf<BurnerCardPayload?>(null) }

            // Bind Paranoid Anti-Theft Sensors (Snatch-and-Run & USB/ADB Forensics Lockout)
            antiTheftSensorManager.BindAntiTheftGuards(
                isAppUnlocked = isOnboardingCompleted && !isAppLocked,
                onEmergencyLock = {
                    hapticsManager.performCardHaptic(CardHapticProfile.METAL_THUD)
                    isAppLocked = true
                    Toast.makeText(this@MainActivity, "Snatch Shield Triggered — Vault Locked & RAM Wiped", Toast.LENGTH_SHORT).show()
                }
            )

            // Strict Data Security & Sandboxing: Prevent screen capture/recent apps preview in Privacy Mode or when Locked
            LaunchedEffect(isPrivacyMode, isAppLocked) {
                if (isPrivacyMode || isAppLocked) {
                    window.setFlags(
                        android.view.WindowManager.LayoutParams.FLAG_SECURE,
                        android.view.WindowManager.LayoutParams.FLAG_SECURE
                    )
                } else {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            GiftVaultTheme(themeMode = themeMode) {
                when {
                    !isOnboardingCompleted -> {
                        OnboardingScreen(
                            themeManager = themeManager,
                            onCompleted = { isAppLocked = false }
                        )
                    }
                    isAppLocked -> {
                        AppLockScreen(
                            userName = userName,
                            savedPin = appPin,
                            decoyPin = decoyPin,
                            biometricAuthManager = biometricAuthManager,
                            onUnlocked = {
                                themeManager.setDecoyMode(false)
                                isAppLocked = false
                            },
                            onDecoyUnlocked = {
                                themeManager.setDecoyMode(true)
                                isAppLocked = false
                            }
                        )
                    }
                    else -> {
                        val navController = rememberNavController()

                        LaunchedEffect(intent) {
                            when (intent?.action) {
                                "com.giftvault.ACTION_INGEST_VOUCHER" -> {
                                    navController.navigate(Screen.ADD_CARD.route)
                                }
                                Intent.ACTION_SEND -> {
                                    val mime = intent?.type ?: ""
                                    if (mime.startsWith("image/")) {
                                        @Suppress("DEPRECATION")
                                        val imgUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                                        } else {
                                            intent.getParcelableExtra(Intent.EXTRA_STREAM)
                                        }
                                        val isStego = imgUri?.let { uri ->
                                            withContext(Dispatchers.IO) { steganographyManager.containsStegoHeader(uri) }
                                        } ?: false
                                        if (isStego && imgUri != null) {
                                            navController.navigate(Screen.backupRoute(imgUri.toString()))
                                        } else {
                                            navController.navigate(Screen.ADD_CARD.route)
                                        }
                                    } else {
                                        val sharedText = intent?.getStringExtra(Intent.EXTRA_TEXT)
                                        val burner = sharedText?.let { BurnerCardManager.decodeBurnerToken(it) }
                                        if (burner != null) {
                                            incomingBurnerPayload = burner
                                        } else {
                                            if (!sharedText.isNullOrBlank()) {
                                                smartIngestionManager.inspectAndDetect(sharedText)
                                            }
                                            navController.navigate(Screen.ADD_CARD.route)
                                        }
                                    }
                                }
                                ShortcutHelper.ACTION_OPEN_CARD -> {
                                    val cardId = intent?.getStringExtra(ShortcutHelper.EXTRA_CARD_ID)
                                    if (!cardId.isNullOrBlank()) {
                                        navController.navigate("card_details/$cardId")
                                    }
                                }
                            }
                        }

                        Scaffold(
                            modifier = Modifier.fillMaxSize(),
                            bottomBar = { GiftVaultBottomNavBar(navController) }
                        ) { innerPadding ->
                            GiftVaultNavGraph(
                                navController = navController,
                                modifier = Modifier.padding(innerPadding)
                            )
                        }

                        incomingBurnerPayload?.let { burner ->
                            BurnerViewerDialog(
                                payload = burner,
                                themeManager = themeManager,
                                onDismiss = { incomingBurnerPayload = null }
                            )
                        }
                    }
                }
            }
        }
    }
}
