package com.jossephus.chuchu.ui.screens.AddServer

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jossephus.chuchu.model.AuthMethod
import com.jossephus.chuchu.model.MultiplexerType
import com.jossephus.chuchu.model.Transport
import com.jossephus.chuchu.service.tailnet.looksLikeTailnetHost
import com.jossephus.chuchu.ui.components.ChuButton
import com.jossephus.chuchu.ui.components.ChuButtonVariant
import com.jossephus.chuchu.ui.components.ChuSegmentedControl
import com.jossephus.chuchu.ui.components.ChuSwitch
import com.jossephus.chuchu.ui.components.ChuText
import com.jossephus.chuchu.ui.components.ChuTextField
import com.jossephus.chuchu.ui.components.KohiCommandBand
import com.jossephus.chuchu.ui.components.rememberTallSafeInsets
import com.jossephus.chuchu.ui.screens.Settings.TailnetSignInPrompt
import com.jossephus.chuchu.ui.theme.ChuColors
import com.jossephus.chuchu.ui.theme.ChuTypography

@Composable
fun AddServerScreen(
    vm: AddServerViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val form by vm.form.collectAsStateWithLifecycle()
    val testState by vm.testState.collectAsStateWithLifecycle()
    val keys by vm.keys.collectAsStateWithLifecycle()
    val colors = ChuColors.current
    val typography = ChuTypography.current

    val scrollState = rememberScrollState()
    val context = LocalContext.current
    val tallInsets = rememberTallSafeInsets()
    val extraConfiguredCount = remember(form.requireAuthOnConnect, form.multiplexer, form.postConnectCommand) {
        (if (form.requireAuthOnConnect) 1 else 0) +
            (if (form.multiplexer != null) 1 else 0) +
            (if (form.postConnectCommand.isNotBlank()) 1 else 0)
    }
    var showAdditionalSettings by remember { mutableStateOf(false) }
    var initializedAdditional by remember(form.id) { mutableStateOf(false) }
    LaunchedEffect(form.id, extraConfiguredCount) {
        if (!initializedAdditional && form.id != null) {
            if (extraConfiguredCount > 0) showAdditionalSettings = true
            initializedAdditional = true
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(tallInsets),
    ) {
        KohiCommandBand(
            title = if (form.id != null) "EDIT SERVER" else "ADD SERVER",
            onBack = onBack,
            containerColor = colors.background,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {

        SectionHeader("CONNECTION")
        ChuTextField(
            value = form.name,
            onValueChange = vm::updateName,
            label = "Name",
            placeholder = "My server",
            singleLine = true,
            autoFocus = false,
            modifier = Modifier.fillMaxWidth(),
        )
        ChuTextField(
            value = form.host,
            onValueChange = vm::updateHost,
            label = "Host",
            placeholder = "192.168.1.10",
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
            ),
            autoFocus = false,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChuTextField(
                value = form.port,
                onValueChange = vm::updatePort,
                label = "Port",
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                ),
                autoFocus = false,
                modifier = Modifier.weight(0.3f),
            )
            ChuTextField(
                value = form.username,
                onValueChange = vm::updateUsername,
                label = "Username",
                placeholder = "root",
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                ),
                autoFocus = false,
                modifier = Modifier.weight(0.7f),
            )
        }

        SectionHeader("TRANSPORT")
        ChuSegmentedControl(
            options = listOf(Transport.SSH, Transport.TailscaleSSH, Transport.Mosh),
            labels = mapOf(
                Transport.SSH to "ssh",
                Transport.TailscaleSSH to "tailscale",
                Transport.Mosh to "mosh",
            ),
            selected = form.transport,
            onSelect = vm::updateTransport,
        )
        if (form.transport == Transport.TailscaleSSH) {
            ChuText(
                "Connects through the Tailscale network. Use the host's Tailscale IP (100.x.x.x) or MagicDNS name.",
                style = typography.bodySmall,
                color = colors.textMuted,
            )
        }
        TailnetSignInPrompt(enabled = form.transport == Transport.TailscaleSSH || looksLikeTailnetHost(form.host))

        SectionHeader("AUTHENTICATION")
        val authOptions = when (form.transport) {
            Transport.TailscaleSSH -> listOf(AuthMethod.Password, AuthMethod.Key, AuthMethod.None)
            else -> listOf(AuthMethod.Password, AuthMethod.Key)
        }
        val segmentSelected = if (form.authMethod == AuthMethod.KeyWithPassphrase) AuthMethod.Key else form.authMethod
        ChuSegmentedControl(
            options = authOptions,
            labels = mapOf(
                AuthMethod.Password to "password",
                AuthMethod.Key to "ssh key",
                AuthMethod.None to "none",
            ),
            selected = segmentSelected,
            onSelect = vm::updateAuthMethod,
        )

        when (form.authMethod) {
            AuthMethod.Password -> {
                ChuTextField(
                    value = form.password,
                    onValueChange = vm::updatePassword,
                    label = "Password",
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    autoFocus = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            AuthMethod.Key, AuthMethod.KeyWithPassphrase -> {
                KeyAuthSection(
                    form = form,
                    keys = keys,
                    onSelectKey = vm::selectKey,
                    onGenerate = { vm.generateKey(form.name) },
                    onCopyPublicKey = {
                        if (form.publicKeyOpenSsh.isBlank()) {
                            Toast.makeText(context, "No public key available", Toast.LENGTH_SHORT).show()
                        } else {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("SSH Public Key", form.publicKeyOpenSsh))
                            Toast.makeText(context, "Public key copied", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChuSwitch(
                        checked = form.authMethod == AuthMethod.KeyWithPassphrase,
                        onCheckedChange = { checked ->
                            if (checked) {
                                vm.updateAuthMethod(AuthMethod.KeyWithPassphrase)
                            } else {
                                vm.updateAuthMethod(AuthMethod.Key)
                                vm.updateKeyPassphrase("")
                            }
                        },
                    )
                    ChuText("set passphrase", style = typography.label)
                }
                if (form.authMethod == AuthMethod.KeyWithPassphrase) {
                    ChuTextField(
                        value = form.keyPassphrase,
                        onValueChange = vm::updateKeyPassphrase,
                        label = "Passphrase",
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        autoFocus = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            AuthMethod.None -> {
                ChuText(
                    "no SSH auth uses Tailscale SSH policy (`tailscale up --ssh`) on the server. connect through Tailscale SSH instead of regular sshd credentials.",
                    style = typography.bodySmall,
                    color = colors.textMuted,
                )
            }
        }

        ChuButton(
            onClick = { showAdditionalSettings = !showAdditionalSettings },
            variant = ChuButtonVariant.Outlined,
            bracketed = true,
            modifier = Modifier.fillMaxWidth(),
        ) {
            val countTag = if (extraConfiguredCount > 0) " ($extraConfiguredCount)" else ""
            val arrow = if (showAdditionalSettings) "▴" else "▾"
            ChuText("additional settings$countTag $arrow", style = typography.label)
        }
        if (showAdditionalSettings) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ChuText("require biometric auth", style = typography.label)
                ChuSwitch(
                    checked = form.requireAuthOnConnect,
                    onCheckedChange = vm::updateRequireAuthOnConnect,
                )
            }
            MultiplexerSection(
                transport = form.transport,
                selected = form.multiplexer,
                onSelect = vm::updateMultiplexer,
            )
            PostConnectActionSection(
                command = form.postConnectCommand,
                onCommandChange = vm::updatePostConnectCommand,
            )
        }

        val canTest = form.host.isNotBlank() && form.username.isNotBlank()
        ChuButton(
            onClick = vm::testConnection,
            enabled = canTest,
            variant = ChuButtonVariant.Outlined,
            bracketed = true,
            modifier = Modifier.fillMaxWidth(),
        ) {
            val label = when (testState.status) {
                ConnectionTestStatus.Idle -> "test connection"
                ConnectionTestStatus.Running -> "testing…"
                ConnectionTestStatus.Success -> "connected"
                ConnectionTestStatus.Error -> "test failed"
            }
            ChuText(label, style = typography.label)
        }
        if (testState.status == ConnectionTestStatus.Error && testState.message != null) {
            ChuText(
                testState.message ?: "",
                style = typography.bodySmall,
                color = colors.error,
            )
        }
        val missingHint = when {
            form.name.isBlank() -> "Enter a name to save."
            form.host.isBlank() -> "Enter a host address to save."
            form.username.isBlank() -> "Enter a username to save."
            (form.authMethod == AuthMethod.Key || form.authMethod == AuthMethod.KeyWithPassphrase) &&
                (form.keyId == null || form.privateKeyPem.isBlank()) -> "Select or generate an SSH key to save."
            else -> null
        }
        if (missingHint != null) {
            ChuText(missingHint, style = typography.bodySmall, color = colors.textMuted)
        }
        ChuButton(
            onClick = { vm.save(onBack) },
            enabled = form.canSave(),
            variant = ChuButtonVariant.Filled,
            bracketed = true,
            modifier = Modifier.fillMaxWidth(),
        ) {
            ChuText(
                "save",
                style = typography.label,
                color = if (form.canSave()) colors.onAccentFill else colors.disabledText,
            )
        }
        }
    }
}

@Composable
private fun SectionHeader(label: String) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChuText("── ", style = typography.labelSmall, color = colors.textMuted)
        ChuText(label, style = typography.labelSmall, color = colors.textMuted)
        ChuText(" ", style = typography.labelSmall, color = colors.textMuted)
        Box(
            modifier = Modifier
                .height(1.dp)
                .background(colors.textMuted)
                .fillMaxWidth(),
        )
    }
}

@Composable
private fun KeyAuthSection(
    form: AddServerForm,
    keys: List<com.jossephus.chuchu.model.SshKey>,
    onSelectKey: (com.jossephus.chuchu.model.SshKey) -> Unit,
    onGenerate: () -> Unit,
    onCopyPublicKey: () -> Unit,
) {
    val typography = ChuTypography.current
    val colors = ChuColors.current
    val selectedKey = keys.firstOrNull { it.id == form.keyId }

    if (keys.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ChuText("saved keys", style = typography.labelSmall, color = colors.textMuted)
            keys.forEach { key ->
                val isSelected = key.id == form.keyId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isSelected) colors.accent.copy(alpha = 0.12f) else colors.surface)
                        .clickable { onSelectKey(key) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChuText(
                        "${if (isSelected) "●" else "○"} ${key.name}",
                        style = typography.label,
                        color = if (isSelected) colors.accent else colors.textPrimary,
                    )
                    ChuText(key.algorithm, style = typography.labelSmall, color = colors.textMuted)
                }
            }
        }
    }

    if (selectedKey != null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChuButton(
                onClick = onCopyPublicKey,
                variant = ChuButtonVariant.Outlined,
                bracketed = true,
                borderColor = colors.accent,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f),
            ) {
                ChuText("copy public key", style = typography.labelSmall, color = colors.accent)
            }
            ChuButton(
                onClick = onGenerate,
                variant = ChuButtonVariant.Outlined,
                bracketed = true,
                modifier = Modifier.weight(1f),
            ) {
                ChuText("new key", style = typography.label)
            }
        }
    } else {
        ChuText(
            "select an existing key above or generate an Ed25519 key, then copy its public key to ~/.ssh/authorized_keys on the remote host.",
            style = typography.bodySmall,
            color = colors.textMuted,
        )
        ChuButton(
            onClick = onGenerate,
            variant = ChuButtonVariant.Outlined,
            bracketed = true,
            modifier = Modifier.fillMaxWidth(),
        ) {
            ChuText("generate key", style = typography.label)
        }
    }
}

// The segmented control requires a non-null selection, but "no persistence" is
// modeled as a null MultiplexerType, so wrap the choices in a UI-only enum.
private enum class MultiplexerOption(val type: MultiplexerType?) {
    Off(null),
    Tmux(MultiplexerType.Tmux),
    Zmx(MultiplexerType.Zmx),
}

@Composable
private fun MultiplexerSection(
    transport: Transport,
    selected: MultiplexerType?,
    onSelect: (MultiplexerType?) -> Unit,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    SectionHeader("SESSION PERSISTENCE")
    if (transport == Transport.Mosh) {
        ChuText(
            "Session persistence is unavailable over Mosh.",
            style = typography.bodySmall,
            color = colors.textMuted,
        )
        return
    }
    val options = MultiplexerOption.entries.toList()
    val selectedOption = options.firstOrNull { it.type == selected } ?: MultiplexerOption.Off
    ChuSegmentedControl(
        options = options,
        labels = mapOf(
            MultiplexerOption.Off to "off",
            MultiplexerOption.Tmux to "tmux",
            MultiplexerOption.Zmx to "zmx",
        ),
        selected = selectedOption,
        onSelect = { onSelect(it.type) },
    )
}

@Composable
private fun PostConnectActionSection(
    command: String,
    onCommandChange: (String) -> Unit,
) {
    val colors = ChuColors.current
    val typography = ChuTypography.current
    ChuText("auto-run on connect", style = typography.label)
    ChuTextField(
        value = command,
        onValueChange = onCommandChange,
        label = "",
        placeholder = "e.g. tmux attach -t main",
        showLabel = false,
        singleLine = true,
        autoFocus = false,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        ChuButton(
            onClick = { onCommandChange("") },
            enabled = command.isNotBlank(),
            variant = ChuButtonVariant.Ghost,
            bracketed = true,
            borderColor = colors.textMuted,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        ) {
            ChuText("clear", style = typography.labelSmall, color = colors.textMuted)
        }
    }
}
