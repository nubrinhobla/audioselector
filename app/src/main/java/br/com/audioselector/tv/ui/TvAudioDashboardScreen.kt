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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.audioselector.tv.domain.model.AlsaHdmiNode
import br.com.audioselector.tv.domain.model.AudioFormatStatus
import br.com.audioselector.tv.domain.model.CodecStackMode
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
        contentPadding = PaddingValues(horizontal = 40.dp, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        // Cabeçalho customizado Nexus Player 14 (LineageOS 21.0 x86_64)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "AudioSelector TV • Nexus Player 14",
                            color = TvAccentCyan,
                            fontSize = 28.sp,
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
                                text = if (uiState.diagnostics?.hasRootAccess == true) "ROOT (su) ATIVO • x86_64" else "MODO SEM ROOT",
                                color = if (uiState.diagnostics?.hasRootAccess == true) TvAccentGreen else TvAccentAmber,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "LineageOS 21.0 x86_64 (@hmtheboy154 / BRTDTV) • GPU HDMI ALSA + IEC958 + FFmpeg C2/OMX (2.0 a Dolby Atmos)",
                        color = TvTextSecondary,
                        fontSize = 13.sp,
                    )
                }

                Spacer(modifier = Modifier.width(14.dp))

                TvFocusableActionButton(
                    label = if (uiState.isApplyingRootFix) "APLICANDO..." else "ATIVAR TUDO (ROOT + HDMI)",
                    accentColor = TvAccentCyan,
                    onClick = onActivateAllFormats,
                )

                Spacer(modifier = Modifier.width(10.dp))

                TvFocusableActionButton(
                    label = if (uiState.diagnostics?.persistOnBootEnabled == true) "Boot Auto: ON" else "Boot Auto: OFF",
                    accentColor = TvAccentGreen,
                    onClick = onTogglePersistBoot,
                )

                Spacer(modifier = Modifier.width(10.dp))

                TvFocusableActionButton(
                    label = "Som Android",
                    accentColor = TvAccentPurple,
                    onClick = onOpenSystemSoundSettings,
                )

                Spacer(modifier = Modifier.width(10.dp))

                TvFocusableActionButton(
                    label = "Re-escanear",
                    accentColor = Color(0xFF334155),
                    onClick = onRefresh,
                )
            }
        }

        // Mensagem de Feedback
        item {
            uiState.statusBannerMessage?.let { msg ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0F2942))
                        .border(1.dp, TvAccentCyan.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(14.dp)
                ) {
                    Text(text = msg, color = TvTextPrimary, fontSize = 14.sp)
                }
            }
        }

        // Diagnóstico Kernel 6.x + HAL x86 + Portas HDMI ALSA da Placa de Vídeo
        item {
            uiState.diagnostics?.let { diag ->
                SectionTitle("1. Hardware PC x86_64 & Portas ALSA HDMI da Placa de Vídeo (/proc/asound)")
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0C142C))
                        .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(12.dp))
                        .padding(14.dp)
                ) {
                    Text(
                        text = "Kernel: ${diag.kernelVersion}  •  GPU: ${diag.gpuDriver}  •  HAL: ${diag.audioHalPrimary}  •  " +
                            "hal.audio.out.hdmi=${diag.propHalAudioOutHdmi}  •  IEC958=${if (diag.iec958Unmuted) "ON (Bitstream Pronto)" else "MUTADO"}  •  " +
                            "Codecs: ${if (diag.ffmpegC2Detected) "FFmpeg 7.1 C2 " else ""}${if (diag.brtdtvOmxDetected) "+ OMX BRTDTV" else ""}",
                        color = TvTextSecondary,
                        fontSize = 12.sp,
                    )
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
                }
            }
        }

        // Alinhamento PCM (16-bit vs 32-bit) & Pilha de Codecs C2 FFmpeg / OMX BRTDTV
        item {
            SectionTitle("2. Pilha de Codecs Nexus Player 14 (FFmpeg C2 / OMX BRTDTV) & Bit-Depth HAL")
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

        // Modos de Política Global Passthrough Android 14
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

        // Matriz Completa de Formatos 2.0, 2.1, 5.1, 7.1, Dolby Atmos, TrueHD, DTS-HD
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

        // Gerador de Teste de Canais (2.0 -> 7.1.4 Atmos)
        item {
            SectionTitle("5. Teste Acústico de Caixas via HDMI da GPU (2.0 • 2.1 • 5.1 • 7.1 • Atmos)")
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
            .width(330.dp)
            .onFocusChanged { isFocused = it.isFocused }
            .clip(RoundedCornerShape(14.dp))
            .background(if (node.isCurrentlyRoutedInHal) Color(0xFF0E2A2F) else TvCardBg)
            .border(
                width = if (isFocused) 3.dp else if (node.isCurrentlyRoutedInHal) 2.dp else 1.dp,
                color = when {
                    isFocused -> Color.White
                    node.isCurrentlyRoutedInHal -> TvAccentGreen
                    node.eldConnected -> TvAccentCyan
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
                        node.isCurrentlyRoutedInHal -> "● ROTEADO NO HAL"
                        node.eldConnected -> "TV CONECTADA"
                        else -> "DESCONECTADO"
                    },
                    color = if (node.isCurrentlyRoutedInHal || node.eldConnected) TvAccentGreen else TvTextSecondary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${node.cardId}: ${node.deviceTitle}${node.monitorName?.let { " → $it" } ?: ""}",
                color = TvTextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "ELD: até ${node.eldMaxChannels} canais • Codecs: ${node.eldSupportedCodecs.ifEmpty { listOf("LPCM") }.joinToString(", ")}",
                color = TvTextSecondary,
                fontSize = 11.sp,
            )
            if (node.isIgnoredIntelHdmiBug) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "⚠ Bug IntelHDMI detectado no audio_hw.c — clique para forçar bypass!",
                    color = TvAccentAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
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
            .padding(horizontal = 16.dp, vertical = 11.dp)
    ) {
        Text(
            text = label,
            color = if (isFocused && (accentColor == TvAccentCyan || accentColor == TvAccentGreen)) Color.Black else TvTextPrimary,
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
                    append(if (status.reportedByHdmiSink) "ELD GPU: Suportado" else "ELD GPU: Passthrough Forçado")
                    append("  •  ")
                    append(if (status.spec.requiresEarCOrHdmi21) "HDMI Direto GPU / eARC" else "HDMI / ARC / IEC958")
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
