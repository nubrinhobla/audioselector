package br.com.audioselector.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.audioselector.tv.domain.model.AlsaHdmiNode
import br.com.audioselector.tv.domain.model.AudioFormatStatus
import br.com.audioselector.tv.domain.model.CodecStackMode
import br.com.audioselector.tv.domain.model.HalOverlayStage
import br.com.audioselector.tv.domain.model.HalPcmBitDepth
import br.com.audioselector.tv.domain.model.PassthroughPolicy
import br.com.audioselector.tv.domain.model.SpeakerChannel
import br.com.audioselector.tv.domain.model.SurroundFormatSpec

private val TvBgDark = Color(0xFF070B19)
private val TvCardBg = Color(0xFF111936)
private val TvAccentCyan = Color(0xFF00E5FF)
private val TvAccentGreen = Color(0xFF10B981)
private val TvAccentAmber = Color(0xFFF59E0B)
private val TvAccentPurple = Color(0xFF818CF8)
private val TvTextPrimary = Color(0xFFF8FAFC)
private val TvTextSecondary = Color(0xFF94A3B8)

@Composable
fun TvAudioDashboardScreen(
    uiState: AudioDashboardUiState,
    onActivateAllFormats: () -> Unit,
    onSelectAlsaNode: (AlsaHdmiNode) -> Unit,
    onSelectBitDepth: (HalPcmBitDepth) -> Unit,
    onSelectCodecStackMode: (CodecStackMode) -> Unit,
    onTogglePersistBoot: () -> Unit,
    onSelectPolicy: (PassthroughPolicy) -> Unit,
    onToggleFormat: (SurroundFormatSpec) -> Unit,
    onTestChannel: (SpeakerChannel) -> Unit,
    onInstallHalOverlay: () -> Unit,
    onUninstallHalOverlay: () -> Unit,
    onOpenDeveloperSettings: () -> Unit,
    onOpenSystemSoundSettings: () -> Unit,
    onRefresh: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(TvBgDark, Color(0xFF0B132B), Color(0xFF060913))
                )
            ),
        contentPadding = PaddingValues(horizontal = 36.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Cabeçalho v3.0 — Nexus Player 14 (AMD Radeon + Dual HAL + Root/ADB Bridge)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "AudioSelector TV v4.0 • NP14 AMD/x86_64",
                                color = TvAccentCyan,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (uiState.diagnostics?.hasRootAccess == true)
                                            TvAccentGreen.copy(alpha = 0.22f)
                                        else TvAccentAmber.copy(alpha = 0.22f)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = uiState.diagnostics?.rootBackend?.labelPtBr ?: "Verificando...",
                                    color = if (uiState.diagnostics?.hasRootAccess == true) TvAccentGreen else TvAccentAmber,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "LineageOS 21.0 x86_64 (@hmtheboy154 / BRTDTV) • HAL v4 próprio (8ch LPCM + IEC61937) por bind-mount em /vendor (EROFS)",
                            color = TvTextSecondary,
                            fontSize = 13.sp,
                        )
                    }
                }

                // Barra de ações principais (100% navegável por D-Pad)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TvFocusableActionButton(
                        label = if (uiState.isApplyingRootFix) "ATIVANDO..." else "⚡ ATIVAR TUDO (AMD HDMI + 12 FORMATOS)",
                        accentColor = TvAccentCyan,
                        onClick = onActivateAllFormats,
                    )

                    TvFocusableActionButton(
                        label = "Opções Desenvolvedor (Root / ADB)",
                        accentColor = TvAccentAmber,
                        onClick = onOpenDeveloperSettings,
                    )

                    TvFocusableActionButton(
                        label = if (uiState.diagnostics?.persistOnBootEnabled == true) "Boot Auto: ON" else "Boot Auto: OFF",
                        accentColor = TvAccentGreen,
                        onClick = onTogglePersistBoot,
                    )

                    TvFocusableActionButton(
                        label = "Som Android",
                        accentColor = TvAccentPurple,
                        onClick = onOpenSystemSoundSettings,
                    )

                    TvFocusableActionButton(
                        label = "Re-escanear",
                        accentColor = Color(0xFF475569),
                        onClick = onRefresh,
                    )
                }
            }
        }

        // Banner de Status + Instrução Clara caso Root/ADB esteja desligado nas Opções do Desenvolvedor
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uiState.statusBannerMessage?.let { msg ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0F2942))
                            .border(1.dp, TvAccentCyan.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .padding(14.dp)
                    ) {
                        Text(text = msg, color = TvTextPrimary, fontSize = 13.sp)
                    }
                }

                if (uiState.diagnostics != null && !uiState.diagnostics.hasRootAccess) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF3B1D0A))
                            .border(1.dp, TvAccentAmber, RoundedCornerShape(12.dp))
                            .padding(14.dp)
                    ) {
                        Text(
                            text = "COMO LIBERAR GRAVAÇÃO DE SISTEMA NO NEXUS PLAYER 14 (SEM USAR OUTRO PC):\n" +
                                "1) Clique no botão amarelo 'Opções Desenvolvedor (Root / ADB)' acima;\n" +
                                "2) Ative 'Depuração USB' + 'Depuração por rede / ADB sobre Rede (porta 5555)' (ou 'Depuração enraizada / Acesso Root -> Apps');\n" +
                                "3) Volte aqui e clique em 'Re-escanear' — o app vai se auto-conectar em 127.0.0.1:5555 como ROOT automaticamente!",
                            color = Color(0xFFFDE68A),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // 0. HAL v4 (bind-mount em /vendor EROFS) — o que realmente libera 5.1/7.1 na HDMI
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("0. HAL v4 Próprio (8 canais LPCM + IEC61937) — bind-mount sobre /vendor EROFS")
                Spacer(modifier = Modifier.height(2.dp))

                val hal = uiState.halOverlayStatus
                val accent = when (hal.stage) {
                    HalOverlayStage.HAL_LOADED -> TvAccentGreen
                    HalOverlayStage.BIND_MOUNTED -> TvAccentCyan
                    HalOverlayStage.STAGED -> TvAccentAmber
                    HalOverlayStage.FAILED -> Color(0xFFEF4444)
                    HalOverlayStage.NOT_INSTALLED -> TvTextSecondary
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0C142C))
                        .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .padding(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(accent.copy(alpha = 0.2f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = hal.stage.labelPtBr,
                                    color = accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = hal.summaryPtBr,
                                color = TvTextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        Text(text = hal.detail, color = TvTextSecondary, fontSize = 12.sp)

                        // Sem root/ADB o app não consegue montar nem ler o namespace do init:
                        // o estado acima é "desconhecido", não "sem overlay".
                        if (!hal.rootAvailable) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF3B1D0A))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = "SEM ROOT/ADB ATIVO: o bind-mount em /vendor não pode ser feito " +
                                        "e o estado real não pode ser lido (o card fica em 'desconhecido'). " +
                                        "Abra 'Opções Desenvolvedor' e ligue a Depuração por Rede (5555) ou o Acesso Root.",
                                    color = Color(0xFFFDE68A),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }

                        if (hal.libraryBindMounts.isNotEmpty()) {
                            Text(
                                text = "Bind-mounts: " + hal.libraryBindMounts.joinToString("  •  "),
                                color = TvAccentCyan,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        hal.policyBindMount?.let { mount ->
                            Text(
                                text = "Política 7.0: $mount",
                                color = TvAccentCyan,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        hal.halDumpSignature?.let { signature ->
                            Text(
                                text = "AudioFlinger: $signature",
                                color = TvAccentGreen,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        if (hal.surroundFormatsReported.isNotEmpty()) {
                            Text(
                                text = "Formatos no sistema: " + hal.surroundFormatsReported.joinToString(", "),
                                color = TvTextSecondary,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        if (hal.selinuxContexts.isNotBlank()) {
                            Text(
                                text = hal.selinuxContexts,
                                color = TvTextSecondary,
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvFocusableActionButton(
                        label = if (uiState.isInstallingHal) "INSTALANDO HAL..." else "🔧 INSTALAR HAL v4 (5.1/7.1 + Bitstream)",
                        accentColor = TvAccentCyan,
                        onClick = onInstallHalOverlay,
                    )
                    TvFocusableActionButton(
                        label = "↩ Restaurar HAL Original",
                        accentColor = Color(0xFF64748B),
                        onClick = onUninstallHalOverlay,
                    )
                }

                uiState.halOverlayLog?.takeIf { it.isNotBlank() }?.let { log ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF060B18))
                            .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = log,
                            color = Color(0xFF93C5FD),
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }

        // 1. Portas ALSA HDMI reais lidas direto de /proc/asound (mesmo sem Root!)
        item {
            uiState.diagnostics?.let { diag ->
                SectionTitle("1. Portas HDMI / DisplayPort da Placa AMD Radeon Lidas de /proc/asound (${diag.alsaHdmiNodes.size} encontradas)")
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0C142C))
                        .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Kernel: ${diag.kernelVersion}  •  GPU: ${diag.gpuDriver}  •  IEC958=${if (diag.iec958Unmuted) "ON" else "OFF/Pendente"}",
                            color = TvTextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "HAL Multicanal (audio.hdmi.x86): persist.audio.hdmi.card=${diag.propPersistHdmiCard} | device=${diag.propPersistHdmiDevice} | multichannel=${diag.propPersistHdmiMultichannel}  •  HAL Primário: hal.audio.out.hdmi=${diag.propHalAudioOutHdmi}",
                            color = TvAccentCyan,
                            fontSize = 11.sp,
                        )
                        Text(
                            text = "/proc/asound/cards: ${diag.rawAsoundCardsSummary}",
                            color = TvTextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (diag.alsaHdmiNodes.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(diag.alsaHdmiNodes) { node ->
                            TvAlsaNodeCard(
                                node = node,
                                onClick = { onSelectAlsaNode(node) }
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Nenhum nó PCM encontrado em /proc/asound/pcm ou /dev/snd.",
                        color = TvAccentAmber,
                        fontSize = 13.sp,
                    )
                }
            }
        }

        // 2. Modo Dual-HAL + Bit-Depth
        item {
            SectionTitle("2. Modo de Decodificação (Bitstream vs FFmpeg 7.1 LPCM) & Formato PCM")
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(CodecStackMode.entries) { mode ->
                    TvCodecModeCard(
                        title = mode.titlePtBr,
                        subtitle = mode.descriptionPtBr,
                        selected = uiState.codecStackMode == mode,
                        onClick = { onSelectCodecStackMode(mode) }
                    )
                }
                items(HalPcmBitDepth.entries) { depth ->
                    TvCodecModeCard(
                        title = "HAL ${depth.labelPtBr}",
                        subtitle = depth.descriptionPtBr,
                        selected = uiState.selectedBitDepth == depth,
                        onClick = { onSelectBitDepth(depth) }
                    )
                }
            }
        }

        // 3. Política Global Android 14
        item {
            SectionTitle("3. Política Global Android 14 (encoded_surround_output)")
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(PassthroughPolicy.entries) { policy ->
                    TvPolicyCard(
                        policy = policy,
                        selected = uiState.policy == policy,
                        onClick = { onSelectPolicy(policy) }
                    )
                }
            }
        }

        // 4. Matriz Completa de Formatos 2.0, 2.1, 5.1, 7.1, Dolby Atmos, TrueHD, DTS-HD
        item {
            SectionTitle("4. Formatos Ativados na Fonte (${uiState.formatStatuses.count { it.enabledInSystem }}/${uiState.formatStatuses.size} Liberados)")
            Spacer(modifier = Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                uiState.formatStatuses.chunked(2).forEach { rowPair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        rowPair.forEach { status ->
                            Box(modifier = Modifier.weight(1f)) {
                                TvFormatToggleCard(
                                    status = status,
                                    onToggle = { onToggleFormat(status.spec) }
                                )
                            }
                        }
                        if (rowPair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // 5. Gerador de Teste de Canais
        item {
            SectionTitle("5. Teste Acústico de Caixas via HDMI da Placa AMD (2.0 • 2.1 • 5.1 • 7.1 • Atmos)")
            Spacer(modifier = Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(SpeakerChannel.entries) { channel ->
                    TvSpeakerTestButton(
                        channel = channel,
                        isPlaying = uiState.activeTestingChannel == channel,
                        onClick = { onTestChannel(channel) }
                    )
                }
            }
        }

        // 6. Log Técnico Real de Execução
        item {
            uiState.diagnostics?.let { diag ->
                SectionTitle("6. Log Técnico de Diagnóstico Root / ALSA")
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF050811))
                        .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(10.dp))
                        .padding(12.dp)
                ) {
                    Text(
                        text = "Privilégio: ${diag.suDiagnosticDetail}\nÚltimo comando: ${diag.lastExecutionLog}",
                        color = Color(0xFF7DD3FC),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        color = TvTextPrimary,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun TvAlsaNodeCard(
    node: AlsaHdmiNode,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .width(340.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .clip(RoundedCornerShape(14.dp))
            .background(if (node.isCurrentlyRoutedInHal) Color(0xFF0E2A2F) else TvCardBg)
            .border(
                width = if (isFocused) 3.dp else if (node.isCurrentlyRoutedInHal) 2.dp else 1.dp,
                color = when {
                    isFocused -> Color.White
                    node.isCurrentlyRoutedInHal -> TvAccentGreen
                    node.eldConnected -> TvAccentCyan
                    node.isAmdGpuHdmi -> TvAccentPurple
                    else -> Color(0xFF1E293B)
                },
                shape = RoundedCornerShape(14.dp)
            )
            .focusable()
            .clickable { onClick() }
            .padding(15.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "/dev/snd/${node.pcmNodeName}",
                    color = TvAccentCyan,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                )
                Text(
                    text = when {
                        node.isCurrentlyRoutedInHal -> "● ATIVO NO HAL"
                        node.eldConnected -> "TV CONECTADA (ELD)"
                        node.isAmdGpuHdmi -> "PINO AMD HDMI"
                        else -> "SAÍDA ALSA"
                    },
                    color = when {
                        node.isCurrentlyRoutedInHal || node.eldConnected -> TvAccentGreen
                        node.isAmdGpuHdmi -> TvAccentCyan
                        else -> TvTextSecondary
                    },
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "[${node.cardId}] ${node.deviceTitle}${node.monitorName?.let { " → $it" } ?: ""}",
                color = TvTextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = node.cardDriverDescription,
                color = TvAccentPurple,
                fontSize = 11.sp,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Card=${node.cardNumber}, Dev=${node.deviceNumber} • Máx ${node.eldMaxChannels}ch • ${node.eldSupportedCodecs.ifEmpty { listOf("LPCM / Bitstream") }.joinToString(", ")}",
                color = TvTextSecondary,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun TvCodecModeCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .width(310.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Color(0xFF172554) else TvCardBg)
            .border(
                width = if (isFocused) 3.dp else if (selected) 2.dp else 1.dp,
                color = when {
                    isFocused -> Color.White
                    selected -> TvAccentCyan
                    else -> Color(0xFF1E293B)
                },
                shape = RoundedCornerShape(14.dp)
            )
            .focusable()
            .clickable { onClick() }
            .padding(15.dp)
    ) {
        Column {
            Text(
                text = if (selected) "● $title" else title,
                color = if (selected) TvAccentCyan else TvTextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                color = TvTextSecondary,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun TvFocusableActionButton(
    label: String,
    accentColor: Color,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .onFocusChanged { isFocused = it.isFocused }
            .clip(RoundedCornerShape(10.dp))
            .background(if (isFocused) accentColor else accentColor.copy(alpha = 0.22f))
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) Color.White else accentColor,
                shape = RoundedCornerShape(10.dp)
            )
            .focusable()
            .clickable { onClick() }
            .padding(horizontal = 15.dp, vertical = 11.dp)
    ) {
        Text(
            text = label,
            color = if (isFocused && (accentColor == TvAccentCyan || accentColor == TvAccentGreen || accentColor == TvAccentAmber)) Color.Black else TvTextPrimary,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun TvPolicyCard(
    policy: PassthroughPolicy,
    selected: Boolean,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .width(290.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Color(0xFF172554) else TvCardBg)
            .border(
                width = if (isFocused) 3.dp else if (selected) 2.dp else 1.dp,
                color = when {
                    isFocused -> Color.White
                    selected -> TvAccentCyan
                    else -> Color(0xFF1E293B)
                },
                shape = RoundedCornerShape(14.dp)
            )
            .focusable()
            .clickable { onClick() }
            .padding(16.dp)
    ) {
        Column {
            Text(
                text = if (selected) "● ATIVO — ${policy.titlePtBr}" else policy.titlePtBr,
                color = if (selected) TvAccentCyan else TvTextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = policy.subtitlePtBr,
                color = TvTextSecondary,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun TvFormatToggleCard(
    status: AudioFormatStatus,
    onToggle: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { isFocused = it.isFocused }
            .clip(RoundedCornerShape(14.dp))
            .background(TvCardBg)
            .border(
                width = if (isFocused) 3.dp else 1.dp,
                color = when {
                    isFocused -> TvAccentCyan
                    status.enabledInSystem -> TvAccentGreen.copy(alpha = 0.7f)
                    else -> Color(0xFF1E293B)
                },
                shape = RoundedCornerShape(14.dp)
            )
            .focusable()
            .clickable { onToggle() }
            .padding(16.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF1E293B))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = status.spec.channelBadge,
                            color = TvAccentCyan,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.sp,
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = status.spec.displayName,
                        color = TvTextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                }

                Text(
                    text = if (status.enabledInSystem) "ATIVADO" else "BLOQUEADO",
                    color = if (status.enabledInSystem) TvAccentGreen else TvAccentAmber,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.sp,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = status.spec.descriptionPtBr,
                color = TvTextSecondary,
                fontSize = 12.sp,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = buildString {
                    append(if (status.reportedByHdmiSink) "ELD GPU AMD: Suportado" else "ELD GPU AMD: Passthrough Forçado")
                    append("  •  ")
                    append(if (status.spec.requiresEarCOrHdmi21) "HDMI Direto GPU AMD / eARC" else "HDMI / ARC / IEC958")
                },
                color = if (status.reportedByHdmiSink) TvAccentGreen else TvAccentCyan,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun TvSpeakerTestButton(
    channel: SpeakerChannel,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .width(155.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .clip(RoundedCornerShape(12.dp))
            .background(if (isPlaying) TvAccentCyan.copy(alpha = 0.28f) else TvCardBg)
            .border(
                width = if (isFocused || isPlaying) 2.dp else 1.dp,
                color = when {
                    isPlaying -> TvAccentCyan
                    isFocused -> Color.White
                    else -> Color(0xFF1E293B)
                },
                shape = RoundedCornerShape(12.dp)
            )
            .focusable()
            .clickable { onClick() }
            .padding(14.dp)
    ) {
        Column {
            Text(
                text = "${channel.shortCode} • ${channel.layoutGroup}",
                color = TvAccentCyan,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = channel.labelPtBr,
                color = TvTextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (isPlaying) "Tocando..." else "${channel.testFrequencyHz.toInt()} Hz",
                color = if (isPlaying) TvAccentGreen else TvTextSecondary,
                fontSize = 11.sp,
            )
        }
    }
}
