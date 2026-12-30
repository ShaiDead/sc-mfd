package com.scmfd.app

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.scmfd.app.data.HealthAlertLevel
import com.scmfd.app.data.SecurePrefs
import com.scmfd.app.ui.*
import kotlinx.coroutines.delay

class MainActivity : FragmentActivity() {
    private var unlocked by mutableStateOf(true)

    override fun onStop() {
        super.onStop()
        androidx.lifecycle.ViewModelProvider(this)[MfdViewModel::class.java].saveOnBackground()
    }

    override fun onResume() {
        super.onResume()
        androidx.lifecycle.ViewModelProvider(this)[MfdViewModel::class.java].onAppForeground()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveFullscreen()
        requestMaxRefreshRate()

        val requireBio = SecurePrefs(this).loadSettings().biometricLock
        if (requireBio) {
            unlocked = false
            promptBiometric()
        }

        setContent {
            ScMfdTheme {
                val vm: MfdViewModel = viewModel()
                val state by vm.state.collectAsState()
                ProvideAppTextScale(state.settings.textSizePct) {

                LaunchedEffect(state.settings.keepScreenOn) {
                    if (state.settings.keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                if (!unlocked) {
                    LockScreen(onUnlock = { promptBiometric() })
                } else {
                    MfdRootShell(state = state, vm = vm)
                }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullscreen()
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun requestMaxRefreshRate() {
        try {
            val disp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
            val maxMode = disp?.supportedModes?.maxByOrNull { it.refreshRate }
            if (maxMode != null) {
                val lp = window.attributes
                lp.preferredDisplayModeId = maxMode.modeId
                window.attributes = lp
            }
        } catch (_: Exception) { }
    }

    private fun promptBiometric() {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val canAuth = BiometricManager.from(this).canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            unlocked = true
            return
        }
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    unlocked = true
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock SC MFD")
            .setSubtitle("Authenticate to access Star Citizen controls")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize().background(HudColors.Bg),
        contentAlignment = Alignment.Center
    ) {
        HudPanel(title = "SC MFD Locked") {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Biometric or PIN authentication required.", color = HudColors.Dim, fontSize = 13.sp)
                Button(onClick = onUnlock) { Text("Unlock") }
            }
        }
    }
}

@Composable
private fun MfdRootShell(state: MfdUiState, vm: MfdViewModel) {
    var showQr by remember { mutableStateOf(false) }

    LaunchedEffect(state.toastMessage) {
        if (state.toastMessage != null) {
            delay(2400)
            vm.clearToast()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(HudColors.Bg)) {
        Row(modifier = Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Left slim HUD navigation rail (ideal for 2448x1080 landscape)
            Column(
                modifier = Modifier
                    .width((108f * (TEXT_SIZE_BASE_SCALE * (state.settings.textSizePct / 100f).coerceIn(0.9f, 1.5f)) / 1.18f * 1.22f).coerceIn(118f, 168f).dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(6.dp))
                    .background(HudColors.Panel)
                    .border(1.dp, HudColors.Line, RoundedCornerShape(6.dp))
                    .padding(5.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    "SC MFD",
                    color = HudColors.Accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 2.dp)
                )
                HorizontalDivider(color = HudColors.Line)

                val navItems = listOf(
                    Triple(MfdTab.ON_FOOT, "ON FOOT", Icons.Filled.Person),
                    Triple(MfdTab.SHIP, "SHIP", Icons.Filled.RocketLaunch),
                    Triple(MfdTab.OVERVIEW, "SHIP INFO", Icons.Filled.Dashboard),
                    Triple(MfdTab.CONTROLS, "CONTROLS", Icons.Filled.Tune),
                    Triple(MfdTab.EMOTES, "EMOTES", Icons.Filled.EmojiEmotions),
                    Triple(MfdTab.STATS, "STATS", Icons.Filled.BarChart),
                    Triple(MfdTab.MINING, "MINING", Icons.Filled.Hardware),
                    Triple(MfdTab.LOG, "LOG", Icons.Filled.Terminal),
                    Triple(MfdTab.SETTINGS, "SETTINGS", Icons.Filled.Settings)
                )
                navItems.forEach { (tab, label, icon) ->
                    RailButton(
                        label = label,
                        icon = icon,
                        selected = state.activeTab == tab,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onClick = { vm.selectTab(tab) }
                    )
                }
            }

            // Main content area: compact status bar + active screen
            Column(modifier = Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 32.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(HudColors.Panel)
                        .border(1.dp, HudColors.Line, RoundedCornerShape(5.dp))
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(4.dp)).padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (state.connected) HudColors.Green else HudColors.Amber)
                        )
                        Text(
                            state.connectionStatus,
                            color = HudColors.Text,
                            fontSize = 11.1.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (state.healthAlert != HealthAlertLevel.NONE) {
                        Spacer(Modifier.width(8.dp))
                        HealthAlertBanner(
                            level = state.healthAlert,
                            healthPct = state.telemetry.actor?.healthPct ?: 100f
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        state.telemetry.actor?.playerName?.takeIf { it.isNotBlank() }?.let {
                            Text(it, color = HudColors.Accent, fontSize = 11.1.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        }
                        state.telemetry.fps?.let {
                            Text(it.toInt().toString() + " FPS", color = HudColors.Dim, fontSize = 11.1.sp, fontFamily = FontFamily.Monospace)
                        }
                        Text("UNOFFICIAL", color = HudColors.Dim, fontSize = 11.1.sp, fontFamily = FontFamily.Monospace)
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (state.activeTab) {
                        MfdTab.ON_FOOT -> OnFootScreen(state) { a, h -> vm.triggerAction(a, h) }
                        MfdTab.SHIP -> ShipScreen(state) { a, h -> vm.triggerAction(a, h) }
                        MfdTab.OVERVIEW -> ShipOverviewScreen(state) { a, h -> vm.triggerAction(a, h) }
                        MfdTab.CONTROLS -> CustomControlsScreen(state, vm)
                        MfdTab.STATS -> StatsScreen(state, vm)
                        MfdTab.MINING -> MiningScreen(state, vm)
                        MfdTab.EMOTES -> EmotesScreen(state, { a, h -> vm.triggerAction(a, h) }, { vm.toggleFavoriteEmote(it) })
                        MfdTab.LOG -> LogScreen(state)
                        MfdTab.SETTINGS -> SettingsScreen(state, vm) { showQr = true }
                    }
                }
            }
        }

        // Global HP alert pulsing border (banner is shown inline below the status bar)
        HealthAlertOverlay(
            level = state.healthAlert,
            healthPct = state.telemetry.actor?.healthPct ?: 100f,
            showBanner = false
        )

        ScreenFlashOverlay(state.screenFlash) { vm.clearScreenFlash(it) }

        // Toast pill
        state.toastMessage?.let { msg ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(HudColors.Panel2)
                    .border(1.dp, HudColors.Accent, RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(msg, color = HudColors.Text, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            }
        }

        if (showQr) {
            QrScannerDialog(
                onQrScanned = { scanned ->
                    showQr = false
                    vm.pairFromQrJson(scanned)
                },
                onDismiss = { showQr = false }
            )
        }
    }
}

@Composable
private fun RailButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg = if (selected) HudColors.AccentSoft else HudColors.Panel2
    val border = if (selected) HudColors.Accent else HudColors.Line
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(5.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Icon(icon, contentDescription = label, tint = if (selected) HudColors.Accent else HudColors.Dim, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        FitLine(
            text = label,
            color = if (selected) HudColors.Text else HudColors.Dim,
            fontSize = 11.1.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f)
        )
    }
}
