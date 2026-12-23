package com.jossephus.chuchu.ui.screens.Settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.jossephus.chuchu.ui.components.KohiBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.jossephus.chuchu.BuildConfig
import com.jossephus.chuchu.model.HostProfile
import com.jossephus.chuchu.service.agents.AgentNotifier
import com.jossephus.chuchu.service.hostwire.HostLinkState
import com.jossephus.chuchu.service.push.KohiFcm
import com.jossephus.chuchu.service.update.AppUpdater
import com.jossephus.chuchu.service.update.UpdateInfo
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuSwitch
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.ChuTextField
import com.jossephus.chuchu.ui.screens.Terminal.TerminalTabMode
import com.jossephus.chuchu.ui.components.KohiTab
import com.jossephus.chuchu.ui.terminal.TerminalCustomKeyGroup
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuShapes
import com.jossephus.chuchu.ui.theme.ChuTypography
import com.jossephus.chuchu.ui.theme.ThemeMode

@Composable
internal fun SettingsSectionHeader(label: String) {
    val typography = ChuTypography.current
    val colors = ChuColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChuText("── ", style = typography.labelSmall, color = colors.textMuted)
        ChuText(label, style = typography.labelSmall, color = colors.textMuted)
        ChuText(" ", style = typography.labelSmall, color = colors.textMuted)
        Box(modifier = Modifier.height(1.dp).background(colors.textMuted).fillMaxWidth())
    }
}

enum class SettingsCategory(val label: String) {
    General("general"),
    Terminal("terminal"),
}

@Composable
fun SettingsScreen(
    currentTheme: String,
    currentFont: String,
    appLockEnabled: Boolean,
    requireAuthOnConnect: Boolean,
    localShellEnabled: Boolean,
    keepScreenAwake: Boolean,
    hideStatusBar: Boolean = false,
    hideScreenContents: Boolean,
    remoteClipboardWriteEnabled: Boolean = false,
    agentAlertsEnabled: Boolean = true,
    bubbleWindowEnabled: Boolean = true,
    onBubbleWindowEnabledChanged: (Boolean) -> Unit = {},
    currentAccessoryLayoutIds: List<String>,
    accessoryBarSingleRow: Boolean,
    accessoryBarOnlyWithKeyboard: Boolean = false,
    currentTerminalCustomKeyGroups: List<TerminalCustomKeyGroup>,
    showCustomActionsFab: Boolean,
    onShowCustomActionsFabChanged: (Boolean) -> Unit,
    builtinShortcuts: Map<String, String> = emptyMap(),
    onBuiltinShortcutsChanged: (Map<String, String>) -> Unit = {},
    currentTabMode: TerminalTabMode = TerminalTabMode.Classic,
    onTabModeChanged: (TerminalTabMode) -> Unit = {},
    /** Tab mở khi khởi động app (user 4/10) — áp dụng từ lần mở kế tiếp. */
    startTab: KohiTab = KohiTab.HOSTS,
    onStartTabChanged: (KohiTab) -> Unit = {},
    themeMode: ThemeMode,
    lightThemeName: String,
    onThemeSelected: (String) -> Unit,
    onThemeModeChanged: (ThemeMode) -> Unit,
    onLightThemeSelected: (String) -> Unit,
    onFontSelected: (String) -> Unit,
    onAppLockEnabledChanged: (Boolean) -> Unit,
    onRequireAuthOnConnectChanged: (Boolean) -> Unit,
    onLocalShellEnabledChanged: (Boolean) -> Unit,
    onKeepScreenAwakeChanged: (Boolean) -> Unit,
    onHideStatusBarChanged: (Boolean) -> Unit = {},
    onHideScreenContentsChanged: (Boolean) -> Unit,
    onRemoteClipboardWriteEnabledChanged: (Boolean) -> Unit = {},
    onAgentAlertsEnabledChanged: (Boolean) -> Unit = {},
    onAccessoryLayoutChanged: (List<String>) -> Unit,
    onAccessoryBarSingleRowChanged: (Boolean) -> Unit,
    onAccessoryBarOnlyWithKeyboardChanged: (Boolean) -> Unit = {},
    currentTerminalFontSize: Float = 14f,
    onTerminalFontSizeChanged: (Float) -> Unit = {},
    onTerminalCustomActionsChanged: (List<TerminalCustomKeyGroup>) -> Unit,
    hostLinkEnabled: Boolean = true,
    onHostLinkEnabledChanged: (Boolean) -> Unit = {},
    hostLinkHostId: Long = -1L,
    onHostLinkHostIdChanged: (Long) -> Unit = {},
    hostLinkState: HostLinkState = HostLinkState.Disconnected,
    availableHosts: List<HostProfile> = emptyList(),
    onReconnectHostLink: () -> Unit = {},
    webPortalUrl: String = "",
    onWebPortalUrlChanged: (String) -> Unit = {},
    backupViewModel: SettingsBackupViewModel? = null,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    var selectedCategory by remember { mutableStateOf(SettingsCategory.General) }
    var showAccessoryEditor by remember { mutableStateOf(false) }
    var showCustomActionEditor by remember { mutableStateOf(false) }
    var showChuchuCommandsEditor by remember { mutableStateOf(false) }
    var showBackupSheet by remember { mutableStateOf(false) }

    KohiBackHandler(
        enabled = !showBackupSheet && !showCustomActionEditor && !showChuchuCommandsEditor && !showAccessoryEditor,
        onBack = onBack,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp)
                .imePadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ChuText("$ ", style = typography.headline, color = colors.textMuted)
                        ChuText("settings", style = typography.headline)
                    }
                    ChuButton(
                        onClick = onBack,
                        variant = ChuButtonVariant.Ghost,
                        bracketed = true,
                        borderColor = colors.textMuted,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        ChuText("x", style = typography.label, color = colors.textMuted)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingsCategory.entries.forEach { category ->
                        val isSelected = category == selectedCategory
                        ChuButton(
                            onClick = { selectedCategory = category },
                            variant = ChuButtonVariant.Outlined,
                            borderColor = if (isSelected) colors.accent else colors.border,
                            backgroundColor = if (isSelected) colors.accent.copy(alpha = 0.12f) else null,
                            modifier = Modifier.weight(1f),
                        ) {
                            ChuText(
                                category.label,
                                style = typography.label,
                                color = if (isSelected) colors.accent else colors.textSecondary,
                            )
                        }
                    }
                }
            }

            key(selectedCategory) {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item {
                        when (selectedCategory) {
                            SettingsCategory.General -> GeneralSettings(
                                currentTheme = currentTheme,
                                currentFont = currentFont,
                                onThemeSelected = onThemeSelected,
                                onThemeModeChanged = onThemeModeChanged,
                                themeMode = themeMode,
                                lightThemeName = lightThemeName,
                                onLightThemeSelected = onLightThemeSelected,
                                onFontSelected = onFontSelected,
                                startTab = startTab,
                                onStartTabChanged = onStartTabChanged,
                                appLockEnabled = appLockEnabled,
                                requireAuthOnConnect = requireAuthOnConnect,
                                onAppLockEnabledChanged = onAppLockEnabledChanged,
                                onRequireAuthOnConnectChanged = onRequireAuthOnConnectChanged,
                                agentAlertsEnabled = agentAlertsEnabled,
                                onAgentAlertsEnabledChanged = onAgentAlertsEnabledChanged,
                                bubbleWindowEnabled = bubbleWindowEnabled,
                                onBubbleWindowEnabledChanged = onBubbleWindowEnabledChanged,
                                hostLinkEnabled = hostLinkEnabled,
                                onHostLinkEnabledChanged = onHostLinkEnabledChanged,
                                hostLinkHostId = hostLinkHostId,
                                onHostLinkHostIdChanged = onHostLinkHostIdChanged,
                                hostLinkState = hostLinkState,
                                availableHosts = availableHosts,
                                onReconnectHostLink = onReconnectHostLink,
                                webPortalUrl = webPortalUrl,
                                onWebPortalUrlChanged = onWebPortalUrlChanged,
                                onOpenBackup = { showBackupSheet = true },
                            )
                            SettingsCategory.Terminal -> TerminalSettings(
                                currentAccessoryLayoutIds = currentAccessoryLayoutIds,
                                onEditAccessoryLayout = { showAccessoryEditor = true },
                                accessoryBarSingleRow = accessoryBarSingleRow,
                                onAccessoryBarSingleRowChanged = onAccessoryBarSingleRowChanged,
                                accessoryBarOnlyWithKeyboard = accessoryBarOnlyWithKeyboard,
                                onAccessoryBarOnlyWithKeyboardChanged = onAccessoryBarOnlyWithKeyboardChanged,
                                currentTerminalFontSize = currentTerminalFontSize,
                                onTerminalFontSizeChanged = onTerminalFontSizeChanged,
                                currentTerminalCustomKeyGroups = currentTerminalCustomKeyGroups,
                                onEditCustomActions = { showCustomActionEditor = true },
                                showCustomActionsFab = showCustomActionsFab,
                                onShowCustomActionsFabChanged = onShowCustomActionsFabChanged,
                                builtinShortcuts = builtinShortcuts,
                                onEditChuchuCommands = { showChuchuCommandsEditor = true },
                                currentTabMode = currentTabMode,
                                onTabModeChanged = onTabModeChanged,
                                localShellEnabled = localShellEnabled,
                                onLocalShellEnabledChanged = onLocalShellEnabledChanged,
                                keepScreenAwake = keepScreenAwake,
                                onKeepScreenAwakeChanged = onKeepScreenAwakeChanged,
                                hideStatusBar = hideStatusBar,
                                onHideStatusBarChanged = onHideStatusBarChanged,
                                hideScreenContents = hideScreenContents,
                                onHideScreenContentsChanged = onHideScreenContentsChanged,
                                remoteClipboardWriteEnabled = remoteClipboardWriteEnabled,
                                onRemoteClipboardWriteEnabledChanged = onRemoteClipboardWriteEnabledChanged,
                            )
                        }
                    }
                }
            }
        }

        AccessoryLayoutEditorSheet(
            visible = showAccessoryEditor,
            selectedIds = currentAccessoryLayoutIds,
            onSave = {
                onAccessoryLayoutChanged(it)
                showAccessoryEditor = false
            },
            onDismiss = { showAccessoryEditor = false },
        )

        TerminalCustomActionsEditorSheet(
            visible = showCustomActionEditor,
            initialGroups = currentTerminalCustomKeyGroups,
            onSave = onTerminalCustomActionsChanged,
            onDismiss = { showCustomActionEditor = false },
        )

        ChuchuCommandsEditorSheet(
            visible = showChuchuCommandsEditor,
            builtinShortcuts = builtinShortcuts,
            onSave = {
                onBuiltinShortcutsChanged(it)
                showChuchuCommandsEditor = false
            },
            onDismiss = { showChuchuCommandsEditor = false },
        )

        if (backupViewModel != null) {
            SshBackupSheet(
                visible = showBackupSheet,
                viewModel = backupViewModel,
                onDismiss = { showBackupSheet = false },
            )
        }
    }
}

@Composable
private fun GeneralSettings(
    currentTheme: String,
    currentFont: String,
    onThemeSelected: (String) -> Unit,
    onThemeModeChanged: (ThemeMode) -> Unit,
    themeMode: ThemeMode,
    lightThemeName: String,
    onLightThemeSelected: (String) -> Unit,
    onFontSelected: (String) -> Unit,
    startTab: KohiTab,
    onStartTabChanged: (KohiTab) -> Unit,
    appLockEnabled: Boolean,
    requireAuthOnConnect: Boolean,
    onAppLockEnabledChanged: (Boolean) -> Unit,
    onRequireAuthOnConnectChanged: (Boolean) -> Unit,
    agentAlertsEnabled: Boolean = true,
    onAgentAlertsEnabledChanged: (Boolean) -> Unit = {},
    bubbleWindowEnabled: Boolean = true,
    onBubbleWindowEnabledChanged: (Boolean) -> Unit = {},
    hostLinkEnabled: Boolean = true,
    onHostLinkEnabledChanged: (Boolean) -> Unit = {},
    hostLinkHostId: Long = -1L,
    onHostLinkHostIdChanged: (Long) -> Unit = {},
    hostLinkState: HostLinkState = HostLinkState.Disconnected,
    availableHosts: List<HostProfile> = emptyList(),
    onReconnectHostLink: () -> Unit = {},
    webPortalUrl: String = "",
    onWebPortalUrlChanged: (String) -> Unit = {},
    onOpenBackup: () -> Unit = {},
) {
    val typography = ChuTypography.current
    val colors = ChuColors.current
    val context = LocalContext.current
    var batteryExempt by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    var alarmsOk by remember { mutableStateOf(canScheduleExactAlarms(context)) }
    var bubblesOn by remember { mutableStateOf(AgentNotifier.bubblesAllowed(context)) }
    var pushToken by remember { mutableStateOf(KohiFcm.token(context)) }
    var portalDraft by remember(webPortalUrl) { mutableStateOf(webPortalUrl) }
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> onAgentAlertsEnabledChanged(granted) }
    val toggleAlerts: (Boolean) -> Unit = { enabled ->
        val needsPermission = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (enabled && needsPermission) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onAgentAlertsEnabledChanged(enabled)
        }
    }
    LifecycleResumeEffect(Unit) {
        batteryExempt = isIgnoringBatteryOptimizations(context)
        alarmsOk = canScheduleExactAlarms(context)
        bubblesOn = AgentNotifier.bubblesAllowed(context)
        pushToken = KohiFcm.token(context)
        onPauseOrDispose {}
    }

    // 1. CONNECTION
    SettingsSectionHeader("CONNECTION")
    Spacer(modifier = Modifier.height(12.dp))
    ChuTextField(
        value = portalDraft,
        onValueChange = { portalDraft = it },
        label = "File & dashboard portal URL",
        placeholder = "https://host.tailnet.ts.net/home/",
        singleLine = true,
        autoFocus = false,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(modifier = Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
    ) {
        ChuButton(
            onClick = { onWebPortalUrlChanged(portalDraft) },
            enabled = portalDraft.trim() != webPortalUrl.trim(),
            variant = ChuButtonVariant.Outlined,
            bracketed = true,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        ) {
            ChuText("save url", style = typography.label)
        }
    }
    Spacer(modifier = Modifier.height(12.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            ChuText("Host Link · file/log bridge", style = typography.label)
            val statusLabel = when (hostLinkState) {
                is HostLinkState.Connected -> "connected · ${hostLinkState.hostLabel}"
                is HostLinkState.Connecting -> "connecting · ${hostLinkState.hostLabel}"
                is HostLinkState.Error -> "error · ${hostLinkState.message}"
                HostLinkState.Disconnected -> "disconnected"
            }
            val statusColor = when (hostLinkState) {
                is HostLinkState.Connected -> colors.success
                is HostLinkState.Connecting -> colors.accent
                is HostLinkState.Error -> colors.error
                HostLinkState.Disconnected -> colors.textMuted
            }
            ChuText(statusLabel, style = typography.bodySmall, color = statusColor)
        }
        ChuSwitch(checked = hostLinkEnabled, onCheckedChange = onHostLinkEnabledChanged)
    }
    if (hostLinkEnabled) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val autoSelected = hostLinkHostId <= 0L
            ChuButton(
                onClick = { onHostLinkHostIdChanged(-1L) },
                variant = ChuButtonVariant.Outlined,
                borderColor = if (autoSelected) colors.accent else colors.border,
                backgroundColor = if (autoSelected) colors.accent.copy(alpha = 0.12f) else null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                ChuText("auto", style = typography.labelSmall, color = if (autoSelected) colors.accent else colors.textSecondary)
            }
            availableHosts.forEach { host ->
                val selected = host.id == hostLinkHostId
                ChuButton(
                    onClick = { onHostLinkHostIdChanged(host.id) },
                    variant = ChuButtonVariant.Outlined,
                    borderColor = if (selected) colors.accent else colors.border,
                    backgroundColor = if (selected) colors.accent.copy(alpha = 0.12f) else null,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    ChuText(host.name, style = typography.labelSmall, color = if (selected) colors.accent else colors.textSecondary)
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        ChuButton(
            onClick = onReconnectHostLink,
            variant = ChuButtonVariant.Outlined,
            bracketed = true,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        ) {
            ChuText("reconnect", style = typography.label)
        }
    }
    Spacer(modifier = Modifier.height(16.dp))
    TailnetSettingsSection()

    // 2. ALERTS & BUBBLES
    Spacer(modifier = Modifier.height(16.dp))
    SettingsSectionHeader("ALERTS & BUBBLES")
    Spacer(modifier = Modifier.height(12.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText("watch in background", style = typography.label)
        ChuSwitch(checked = agentAlertsEnabled, onCheckedChange = toggleAlerts)
    }
    Spacer(modifier = Modifier.height(4.dp))
    ChuText(
        "needs-you & finished bubbles while kohi is not on screen.",
        style = typography.bodySmall,
        color = colors.textMuted,
    )
    if (agentAlertsEnabled && !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
        Spacer(modifier = Modifier.height(6.dp))
        ChuText(
            "notifications are blocked",
            style = typography.bodySmall,
            color = colors.warning,
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
    ChuButton(
        onClick = { openNotificationSettings(context) },
        variant = ChuButtonVariant.Outlined,
        bracketed = true,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        ChuText("open system settings", style = typography.label)
    }
    if (agentAlertsEnabled) {
        Spacer(modifier = Modifier.height(8.dp))
        ChuText("push · FCM", style = typography.label)
        ChuText(
            if (pushToken != null) "registered via Google Play Services"
            else "waiting for FCM token",
            style = typography.bodySmall,
            color = if (pushToken != null) colors.success else colors.textMuted,
        )
    }
    if (agentAlertsEnabled && !batteryExempt) {
        Spacer(modifier = Modifier.height(8.dp))
        ChuButton(
            onClick = { requestIgnoreBatteryOptimizations(context) },
            variant = ChuButtonVariant.Outlined,
            bracketed = true,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        ) {
            ChuText("allow background", style = typography.label)
        }
        Spacer(modifier = Modifier.height(4.dp))
        ChuText(
            "without this, battery optimization can hold alerts back until you open kohi.",
            style = typography.bodySmall,
            color = colors.textMuted,
        )
    }
    if (agentAlertsEnabled && !alarmsOk) {
        Spacer(modifier = Modifier.height(8.dp))
        ChuButton(
            onClick = { requestExactAlarms(context) },
            variant = ChuButtonVariant.Outlined,
            bracketed = true,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        ) {
            ChuText("allow alarms", style = typography.label)
        }
        Spacer(modifier = Modifier.height(4.dp))
        ChuText(
            "keeps the background check on time while the phone sleeps.",
            style = typography.bodySmall,
            color = colors.textMuted,
        )
    }
    if (agentAlertsEnabled) {
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                ChuText("bubbles", style = typography.label)
                ChuText(
                    if (bubblesOn) "on — alerts pop as bubbles"
                    else "off — opens Android's bubble settings for kohi",
                    style = typography.bodySmall,
                    color = colors.textMuted,
                )
            }
            ChuSwitch(checked = bubblesOn, onCheckedChange = { openBubbleSettings(context) })
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                ChuText("bubble window", style = typography.label)
                ChuText(
                    if (bubbleWindowEnabled) "on — alerts attach a bubble window"
                    else "off — notifications only (use when the ROM will not open bubbles)",
                    style = typography.bodySmall,
                    color = colors.textMuted,
                )
            }
            ChuSwitch(checked = bubbleWindowEnabled, onCheckedChange = onBubbleWindowEnabledChanged)
        }
        Spacer(modifier = Modifier.height(6.dp))
        ChuButton(
            onClick = { AgentNotifier.postTestAlert(context) },
            variant = ChuButtonVariant.Ghost,
            bracketed = true,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        ) {
            ChuText("send test bubble", style = typography.label, color = colors.textMuted)
        }
    }

    // 3. SECURITY & BACKUP
    Spacer(modifier = Modifier.height(16.dp))
    SettingsSectionHeader("SECURITY & BACKUP")
    Spacer(modifier = Modifier.height(12.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText("lock app on open", style = typography.label)
        ChuSwitch(checked = appLockEnabled, onCheckedChange = onAppLockEnabledChanged)
    }
    Spacer(modifier = Modifier.height(16.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText("verify before server connect", style = typography.label)
        ChuSwitch(checked = requireAuthOnConnect, onCheckedChange = onRequireAuthOnConnectChanged)
    }
    Spacer(modifier = Modifier.height(4.dp))
    ChuText("use biometrics or device PIN/pattern.", style = typography.bodySmall, color = colors.textMuted)
    Spacer(modifier = Modifier.height(16.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChuText("ssh hosts & keys backup", style = typography.label)
        ChuButton(
            onClick = onOpenBackup,
            variant = ChuButtonVariant.Outlined,
            bracketed = true,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        ) {
            ChuText("manage", style = typography.label)
        }
    }
    Spacer(modifier = Modifier.height(4.dp))
    ChuText("encrypted export/import.", style = typography.bodySmall, color = colors.textMuted)

    // 4. APPEARANCE
    Spacer(modifier = Modifier.height(16.dp))
    SettingsSectionHeader("APPEARANCE")
    Spacer(modifier = Modifier.height(12.dp))
    ThemeSelectorSection(
        darkThemeName = currentTheme,
        onDarkThemeSelected = onThemeSelected,
        lightThemeName = lightThemeName,
        onLightThemeSelected = onLightThemeSelected,
        themeMode = themeMode,
        onThemeModeChanged = onThemeModeChanged,
    )
    Spacer(modifier = Modifier.height(16.dp))
    FontSelectorSection(
        currentFont = currentFont,
        onFontSelected = onFontSelected,
    )
    Spacer(modifier = Modifier.height(16.dp))
    ChuText("tab on launch", style = typography.label)
    Spacer(modifier = Modifier.height(6.dp))
    StartTabPills(startTab = startTab, onStartTabChanged = onStartTabChanged)
    Spacer(modifier = Modifier.height(4.dp))
    ChuText("applies next time kohi opens.", style = typography.bodySmall, color = colors.textMuted)

    // 5. UPDATES
    Spacer(modifier = Modifier.height(16.dp))
    AppUpdateSection()
}

@Composable
private fun AppUpdateSection() {
    val typography = ChuTypography.current
    val colors = ChuColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updater = remember(context) { AppUpdater(context.applicationContext) }
    val currentVersion = BuildConfig.VERSION_NAME

    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progressPct by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }

    SettingsSectionHeader("UPDATES")
    Spacer(modifier = Modifier.height(12.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            ChuText("v$currentVersion", style = typography.label)
            val sub = statusText ?: "github releases · sha-256 verified"
            ChuText(
                sub,
                style = typography.bodySmall,
                color = when {
                    statusIsError -> colors.error
                    downloadedApk != null -> colors.success
                    availableUpdate != null -> colors.accent
                    else -> colors.textMuted
                },
            )
        }
        ChuButton(
            onClick = {
                if (checking || downloading) return@ChuButton
                checking = true
                statusText = "checking…"
                statusIsError = false
                availableUpdate = null
                downloadedApk = null
                progressPct = 0
                scope.launch {
                    try {
                        val latest = updater.checkLatest()
                        if (latest == null) {
                            statusText = "no release published"
                        } else if (updater.isNewer(latest.versionName, currentVersion)) {
                            availableUpdate = latest
                            statusText = "update available: v${latest.versionName}"
                        } else {
                            statusText = "up to date (v$currentVersion)"
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        statusIsError = true
                        statusText = t.message ?: "check failed"
                    } finally {
                        checking = false
                    }
                }
            },
            enabled = !checking && !downloading,
            variant = ChuButtonVariant.Outlined,
            bracketed = true,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        ) {
            ChuText(if (checking) "…" else "check", style = typography.label)
        }
    }

    availableUpdate?.let { info ->
        Spacer(modifier = Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surfaceVariant, ChuShapes.Tag)
                .border(1.dp, colors.border, ChuShapes.Tag)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChuText(info.tagName.ifBlank { "v${info.versionName}" }, style = typography.label, color = colors.accent)
                ChuText(
                    if (info.expectedSha256 != null) "sha-256 present" else "no checksum",
                    style = typography.labelSmall,
                    color = if (info.expectedSha256 != null) colors.success else colors.textMuted,
                )
            }
            if (info.notes.isNotBlank()) {
                ChuText(
                    info.notes.trim(),
                    style = typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (downloading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(ChuShapes.Tag)
                        .background(colors.background),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction = (progressPct / 100f).coerceIn(0f, 1f))
                            .height(6.dp)
                            .background(colors.accent),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                val apkFile = downloadedApk
                if (apkFile != null) {
                    ChuButton(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                                !context.packageManager.canRequestPackageInstalls()
                            ) {
                                val permIntent = Intent(
                                    AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:${context.packageName}"),
                                )
                                runCatching { context.startActivity(permIntent) }
                                statusIsError = false
                                statusText = "enable 'Install unknown apps', then tap install again"
                                return@ChuButton
                            }
                            runCatching {
                                context.startActivity(updater.buildInstallIntent(apkFile))
                            }.onFailure { t ->
                                statusIsError = true
                                statusText = t.message ?: "install failed"
                            }
                        },
                        variant = ChuButtonVariant.Outlined,
                        borderColor = colors.success,
                        bracketed = true,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        ChuText("install", style = typography.label, color = colors.success)
                    }
                } else {
                    ChuButton(
                        onClick = {
                            if (downloading) return@ChuButton
                            downloading = true
                            progressPct = 0
                            statusIsError = false
                            statusText = "downloading v${info.versionName}…"
                            scope.launch {
                                try {
                                    val file = updater.downloadAndVerify(info) { pct ->
                                        progressPct = pct
                                    }
                                    downloadedApk = file
                                    statusText = if (info.expectedSha256 != null) {
                                        "verified sha-256 · ready to install"
                                    } else {
                                        "downloaded · ready to install"
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (t: Throwable) {
                                    statusIsError = true
                                    statusText = t.message ?: "download failed"
                                } finally {
                                    downloading = false
                                }
                            }
                        },
                        enabled = !downloading,
                        variant = ChuButtonVariant.Outlined,
                        bracketed = true,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        ChuText(if (downloading) "downloading $progressPct%" else "download", style = typography.label)
                    }
                }
            }
        }
    }
}

/**
 * Chọn tab mở khi khởi động (user 4/10: xài QUEUE nhiều hơn HOSTS) — cùng grammar
 * pill với ThemeModePills; đổi có hiệu lực từ lần mở app kế tiếp.
 */
@Composable
private fun StartTabPills(
    startTab: KohiTab,
    onStartTabChanged: (KohiTab) -> Unit,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ChuShapes.Input)
            .background(colors.surface),
    ) {
        KohiTab.entries.forEach { tab ->
            val isSelected = tab == startTab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(color = if (isSelected) colors.accent else Color.Transparent)
                    .clickable { onStartTabChanged(tab) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                ChuText(
                    tab.contentDescription.lowercase(),
                    style = typography.label,
                    color = if (isSelected) colors.onAccentFill else colors.textSecondary,
                )
            }
        }
    }
}

/**
 * Miễn tối ưu pin (battery optimization exemption): điều kiện để app còn được dùng mạng
 * khi máy ngủ sâu (doze) — không có nó, vòng trực nền bị treo và alert nổ trễ lúc mở app.
 */
private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val pm = context.getSystemService(PowerManager::class.java) ?: return true
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

/** Mở màn notification settings của app khi user chặn quyền/thông báo. */
private fun openNotificationSettings(context: Context) {
    val intent = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(intent) }
}

/** Mở dialog hệ thống xin miễn tối ưu pin cho kohi (app sideload, không qua Play). */
private fun requestIgnoreBatteryOptimizations(context: Context) {
    val intent = Intent(
        AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}"),
    )
    runCatching { context.startActivity(intent) }
}

/** Exact-alarm (API 31+): nhịp trực nền đúng giờ khi máy idle; <31 luôn sẵn. */
private fun canScheduleExactAlarms(context: Context): Boolean {
    if (android.os.Build.VERSION.SDK_INT < 31) return true
    val am = context.getSystemService(android.app.AlarmManager::class.java) ?: return true
    return am.canScheduleExactAlarms()
}

/** Mở màn "Alarms & reminders" của hệ thống để cấp quyền exact-alarm cho kohi. */
private fun requestExactAlarms(context: Context) {
    if (android.os.Build.VERSION.SDK_INT < 31) return
    val intent = Intent(
        AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
        Uri.parse("package:${context.packageName}"),
    )
    runCatching { context.startActivity(intent) }
}

/**
 * Mở màn "Bubbles" của kohi trong cài đặt HỆ THỐNG (cùng cách Messenger làm — app không
 * tự bật được bubble, chỉ mở được màn cài đặt). ROM không có màn riêng thì lùi về màn
 * notification settings của app.
 */
private fun openBubbleSettings(context: Context) {
    if (android.os.Build.VERSION.SDK_INT >= 29) {
        val bubble = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS)
            .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
        if (runCatching { context.startActivity(bubble) }.isSuccess) return
    }
    val fallback = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(fallback) }
}
