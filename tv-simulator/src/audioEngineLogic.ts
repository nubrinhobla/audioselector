export type PassthroughPolicyId = 'auto' | 'force_all' | 'manual' | 'never';
export type CodecStackId = 'passthrough_first' | 'ffmpeg_lpcm_71' | 'hybrid_auto';
export type BitDepthProp = 0 | 1; // 0 = S16_LE, 1 = S32_LE no audio_hw.c do LineageOS 21 x86_64

export interface SurroundFormatSpec {
  id: string;
  displayName: string;
  channelBadge: string;
  androidEncodingConstant: string;
  androidEncodingValue: number;
  channelCount: number;
  requiresEarc: boolean;
  decodedByFfmpegC2: boolean;
  descriptionPtBr: string;
}

export interface AlsaGpuNodePreset {
  pcmNodeName: string; // ex: pcmC0D3p, pcmC1D7p
  cardNumber: number;
  deviceNumber: number;
  cardId: string;
  gpuModel: string;
  deviceTitle: string;
  monitorName: string;
  eldConnected: boolean;
  eldMaxChannels: number;
  isIgnoredIntelHdmiBug: boolean;
  edidSupportedFormatIds: string[];
}

export interface SpeakerChannelSpec {
  id: string;
  shortCode: string;
  labelPtBr: string;
  layoutGroup: '2.0' | '2.1' | '5.1' | '7.1' | 'Atmos';
  frequencyHz: number;
  pan: number;
  roomX: number;
  roomY: number;
}

export const SURROUND_FORMATS: SurroundFormatSpec[] = [
  {
    id: 'pcm_2_0',
    displayName: 'PCM Linear Estéreo',
    channelBadge: '2.0',
    androidEncodingConstant: 'ENCODING_PCM_16BIT',
    androidEncodingValue: 2,
    channelCount: 2,
    requiresEarc: false,
    decodedByFfmpegC2: true,
    descriptionPtBr: 'Áudio digital descomprimido em 2 canais (FL, FR) via ALSA HDMI da placa de vídeo.',
  },
  {
    id: 'pcm_2_1',
    displayName: 'PCM Estéreo + Subwoofer (LFE)',
    channelBadge: '2.1',
    androidEncodingConstant: 'ENCODING_PCM_16BIT (2.1)',
    androidEncodingValue: 2,
    channelCount: 3,
    requiresEarc: false,
    decodedByFfmpegC2: true,
    descriptionPtBr: 'Canais frontais esquerdo/direito com canal LFE isolado para subwoofer ativo.',
  },
  {
    id: 'pcm_5_1',
    displayName: 'LPCM Multicanal 5.1 (FFmpeg C2 / GPU)',
    channelBadge: '5.1',
    androidEncodingConstant: 'ENCODING_PCM_16BIT (5.1)',
    androidEncodingValue: 2,
    channelCount: 6,
    requiresEarc: true,
    decodedByFfmpegC2: true,
    descriptionPtBr: '6 canais PCM sem perdas (FL, FR, C, LFE, SL, SR) entregues direto pelo HDMI da GPU.',
  },
  {
    id: 'pcm_7_1',
    displayName: 'LPCM Multicanal 7.1 (FFmpeg 7.1 8ch)',
    channelBadge: '7.1',
    androidEncodingConstant: 'ENCODING_PCM_16BIT (7.1)',
    androidEncodingValue: 2,
    channelCount: 8,
    requiresEarc: true,
    decodedByFfmpegC2: true,
    descriptionPtBr: '8 canais PCM 48-192kHz decodificados pelo c2.ffmpeg (MAX_CHANNEL_COUNT=8) via HDMI.',
  },
  {
    id: 'ac3_5_1',
    displayName: 'Dolby Digital (AC-3)',
    channelBadge: '5.1',
    androidEncodingConstant: 'ENCODING_AC3',
    androidEncodingValue: 5,
    channelCount: 6,
    requiresEarc: false,
    decodedByFfmpegC2: true,
    descriptionPtBr: 'Bitstream AC-3 via IEC958 HDMI ou decodificação c2.ffmpeg.ac3.decoder.',
  },
  {
    id: 'eac3_7_1',
    displayName: 'Dolby Digital Plus (E-AC-3)',
    channelBadge: '5.1 / 7.1',
    androidEncodingConstant: 'ENCODING_E_AC3',
    androidEncodingValue: 6,
    channelCount: 8,
    requiresEarc: false,
    decodedByFfmpegC2: true,
    descriptionPtBr: 'Padrão de streaming (Netflix, Prime, Disney+, Max, Stremio) via HDMI ARC/eARC.',
  },
  {
    id: 'eac3_joc_atmos',
    displayName: 'Dolby Atmos (E-AC-3 JOC)',
    channelBadge: 'Atmos',
    androidEncodingConstant: 'ENCODING_E_AC3_JOC',
    androidEncodingValue: 18,
    channelCount: 10,
    requiresEarc: false,
    decodedByFfmpegC2: false,
    descriptionPtBr: 'Metadados espaciais Dolby Atmos sobre E-AC-3 enviados via Bitstream HDMI IEC958.',
  },
  {
    id: 'dolby_truehd_atmos',
    displayName: 'Dolby TrueHD + Atmos Lossless',
    channelBadge: '7.1.4 Atmos',
    androidEncodingConstant: 'ENCODING_DOLBY_TRUEHD',
    androidEncodingValue: 14,
    channelCount: 12,
    requiresEarc: true,
    decodedByFfmpegC2: true,
    descriptionPtBr: 'Áudio espacial Blu-ray Remux (Kodi / Nova Player / Plex / JustPlayer) via HDMI Direto da GPU ou eARC.',
  },
  {
    id: 'dolby_mat',
    displayName: 'Dolby MAT 2.1 (Atmos PCM)',
    channelBadge: 'MAT Atmos',
    androidEncodingConstant: 'ENCODING_DOLBY_MAT',
    androidEncodingValue: 24,
    channelCount: 12,
    requiresEarc: true,
    decodedByFfmpegC2: false,
    descriptionPtBr: 'Encapsulamento Atmos de baixa latência em LPCM HDMI (Android 14 API 34).',
  },
  {
    id: 'dts_5_1',
    displayName: 'DTS Digital Surround',
    channelBadge: '5.1',
    androidEncodingConstant: 'ENCODING_DTS',
    androidEncodingValue: 7,
    channelCount: 6,
    requiresEarc: false,
    decodedByFfmpegC2: true,
    descriptionPtBr: 'Bitstream DTS 1.5 Mbps ou decodificação c2.ffmpeg.dts.decoder (8ch) no NP14.',
  },
  {
    id: 'dts_hd_7_1',
    displayName: 'DTS-HD Master Audio / DTS:X',
    channelBadge: '7.1 / DTS:X',
    androidEncodingConstant: 'ENCODING_DTS_HD',
    androidEncodingValue: 8,
    channelCount: 8,
    requiresEarc: true,
    decodedByFfmpegC2: true,
    descriptionPtBr: 'Bitstream HBR DTS-HD MA / DTS:X pela porta HDMI da placa de vídeo.',
  },
  {
    id: 'aac_lc_5_1',
    displayName: 'AAC / FLAC / ALAC Multicanal (FFmpeg 7.1)',
    channelBadge: '2.0 / 5.1 / 7.1',
    androidEncodingConstant: 'ENCODING_AAC_LC',
    androidEncodingValue: 10,
    channelCount: 8,
    requiresEarc: false,
    decodedByFfmpegC2: true,
    descriptionPtBr: 'Suporte nativo c2.ffmpeg.aac / flac / alac até 8 canais 192kHz no Nexus Player 14.',
  },
];

export const ALSA_GPU_NODE_PRESETS: AlsaGpuNodePreset[] = [
  {
    pcmNodeName: 'pcmC0D3p',
    cardNumber: 0,
    deviceNumber: 3,
    cardId: 'IntelHDMI',
    gpuModel: 'Intel UHD / Iris Xe / Arc (i915 / xe — MESA 26.0.3)',
    deviceTitle: 'HDMI 0 (Porta Principal)',
    monitorName: 'Smart TV / Soundbar eARC',
    eldConnected: true,
    eldMaxChannels: 8,
    isIgnoredIntelHdmiBug: true, // Ignorado por padrão no audio_hw.c do LineageOS 21 x86_64!
    edidSupportedFormatIds: [
      'pcm_2_0',
      'pcm_2_1',
      'pcm_5_1',
      'pcm_7_1',
      'ac3_5_1',
      'eac3_7_1',
      'eac3_joc_atmos',
      'dolby_truehd_atmos',
      'dts_5_1',
      'dts_hd_7_1',
      'aac_lc_5_1',
    ],
  },
  {
    pcmNodeName: 'pcmC1D7p',
    cardNumber: 1,
    deviceNumber: 7,
    cardId: 'HDMI',
    gpuModel: 'AMD Radeon RX / Vega APU (amdgpu — Kernel 6.12.30)',
    deviceTitle: 'HDMI 1 (Porta secundária conectada na TV/AVR)',
    monitorName: 'AVR Receiver 7.1.4 Atmos',
    eldConnected: true,
    eldMaxChannels: 8,
    isIgnoredIntelHdmiBug: false,
    edidSupportedFormatIds: SURROUND_FORMATS.map((f) => f.id),
  },
  {
    pcmNodeName: 'pcmC1D3p',
    cardNumber: 1,
    deviceNumber: 3,
    cardId: 'NVidia',
    gpuModel: 'NVIDIA GeForce HDA HDMI (Porta HDMI 0)',
    deviceTitle: 'HDMI 0 (TV com EDID ARC restrito)',
    monitorName: 'TV Sala HDMI ARC',
    eldConnected: true,
    eldMaxChannels: 6,
    isIgnoredIntelHdmiBug: false,
    edidSupportedFormatIds: [
      'pcm_2_0',
      'pcm_2_1',
      'ac3_5_1',
      'eac3_7_1',
      'eac3_joc_atmos',
      'aac_lc_5_1',
    ],
  },
  {
    pcmNodeName: 'pcmC0D0p',
    cardNumber: 0,
    deviceNumber: 0,
    cardId: 'PCH',
    gpuModel: 'Realtek ALC897 Onboard (Padrão errado sem o App)',
    deviceTitle: 'Saída Analógica P2 Placa-Mãe (2ch)',
    monitorName: 'Sem ELD HDMI (Estéreo Fixo)',
    eldConnected: false,
    eldMaxChannels: 2,
    isIgnoredIntelHdmiBug: false,
    edidSupportedFormatIds: ['pcm_2_0'],
  },
];

export const SPEAKER_CHANNELS: SpeakerChannelSpec[] = [
  { id: 'fl', shortCode: 'FL', labelPtBr: 'Frontal Esquerdo', layoutGroup: '2.0', frequencyHz: 440, pan: -0.85, roomX: 22, roomY: 20 },
  { id: 'fc', shortCode: 'C', labelPtBr: 'Central (Diálogos)', layoutGroup: '5.1', frequencyHz: 493.88, pan: 0, roomX: 50, roomY: 14 },
  { id: 'fr', shortCode: 'FR', labelPtBr: 'Frontal Direito', layoutGroup: '2.0', frequencyHz: 523.25, pan: 0.85, roomX: 78, roomY: 20 },
  { id: 'lfe', shortCode: 'SUB', labelPtBr: 'Subwoofer (LFE .1)', layoutGroup: '2.1', frequencyHz: 68, pan: 0, roomX: 35, roomY: 16 },
  { id: 'sl', shortCode: 'SL', labelPtBr: 'Surround Esquerdo', layoutGroup: '5.1', frequencyHz: 392, pan: -1, roomX: 14, roomY: 54 },
  { id: 'sr', shortCode: 'SR', labelPtBr: 'Surround Direito', layoutGroup: '5.1', frequencyHz: 392, pan: 1, roomX: 86, roomY: 54 },
  { id: 'bl', shortCode: 'BL', labelPtBr: 'Traseiro Esquerdo', layoutGroup: '7.1', frequencyHz: 349.23, pan: -0.65, roomX: 28, roomY: 86 },
  { id: 'br', shortCode: 'BR', labelPtBr: 'Traseiro Direito', layoutGroup: '7.1', frequencyHz: 349.23, pan: 0.65, roomX: 72, roomY: 86 },
  { id: 'tfl', shortCode: 'TFL', labelPtBr: 'Atmos Altura Frontal Esq.', layoutGroup: 'Atmos', frequencyHz: 659.25, pan: -0.5, roomX: 32, roomY: 36 },
  { id: 'tfr', shortCode: 'TFR', labelPtBr: 'Atmos Altura Frontal Dir.', layoutGroup: 'Atmos', frequencyHz: 698.46, pan: 0.5, roomX: 68, roomY: 36 },
  { id: 'tbl', shortCode: 'TBL', labelPtBr: 'Atmos Altura Traseiro Esq.', layoutGroup: 'Atmos', frequencyHz: 587.33, pan: -0.5, roomX: 32, roomY: 68 },
  { id: 'tbr', shortCode: 'TBR', labelPtBr: 'Atmos Altura Traseiro Dir.', layoutGroup: 'Atmos', frequencyHz: 622.25, pan: 0.5, roomX: 68, roomY: 68 },
];

export interface EvaluatedFormatStatus {
  spec: SurroundFormatSpec;
  reportedByHdmiEdid: boolean;
  enabledInSystem: boolean;
  forcedOverride: boolean;
}

export function evaluateFormatStatuses(
  policy: PassthroughPolicyId,
  alsaNode: AlsaGpuNodePreset,
  manualEnabledIds: Set<string>,
): EvaluatedFormatStatus[] {
  return SURROUND_FORMATS.map((spec) => {
    const reportedByHdmiEdid = alsaNode.edidSupportedFormatIds.includes(spec.id);

    let enabledInSystem = false;
    if (policy === 'force_all') {
      enabledInSystem = true;
    } else if (policy === 'auto') {
      enabledInSystem = reportedByHdmiEdid;
    } else if (policy === 'never') {
      enabledInSystem = spec.id === 'pcm_2_0';
    } else {
      enabledInSystem = spec.id === 'pcm_2_0' || manualEnabledIds.has(spec.id);
    }

    return {
      spec,
      reportedByHdmiEdid,
      enabledInSystem,
      forcedOverride: enabledInSystem && !reportedByHdmiEdid,
    };
  });
}

export function buildNexusPlayer14RootScript(
  policy: PassthroughPolicyId,
  alsaNode: AlsaGpuNodePreset,
  bitDepthProp: BitDepthProp,
  statuses: EvaluatedFormatStatus[],
): { modeValue: number; encodingsCsv: string; rootScript: string } {
  const modeMap: Record<PassthroughPolicyId, number> = {
    auto: 0,
    never: 1,
    force_all: 2,
    manual: 3,
  };
  const modeValue = modeMap[policy];
  const encodingsCsv = Array.from(
    new Set(statuses.filter((s) => s.enabledInSystem).map((s) => s.spec.androidEncodingValue)),
  ).join(',');

  const c = alsaNode.cardNumber;
  const d = alsaNode.deviceNumber;
  const cardId = alsaNode.cardId;
  const pcm = alsaNode.pcmNodeName;

  const rootScript = [
    `# Executado pelo AudioSelector TV v3.0/v4.0 (via su OU Ponte ADB Local 127.0.0.1:5555) no Nexus Player 14`,
    `# 1) HAL Multicanal HDMI (audio.hdmi.x86 / tinyaudio_hw.c — Persistente no disco!)`,
    `setprop persist.audio.hdmi.card ${cardId}`,
    `setprop persist.audio.hdmi.card_num ${c}`,
    `setprop persist.audio.hdmi.device ${d}`,
    `setprop persist.audio.hdmi.multichannel true`,
    `# 2) HAL Primário (audio.primary.x86 / audio_hw.c)`,
    `setprop hal.audio.primary.hdmi 1`,
    `setprop hal.audio.out.hdmi ${pcm}`,
    `setprop hal.audio.out ${pcm}`,
    `setprop hal.audio.out.hdmi.format ${bitDepthProp}`,
    `# 3) Destravamento Bitstream IEC958 na placa AMD Radeon + Formatos Android 14`,
    `for idx in 0 1 2 3 4 5; do alsa_amixer -c ${c} set 'IEC958',$idx on; done && alsa_ctl store`,
    `settings put global encoded_surround_output ${modeValue}`,
    `settings put global encoded_surround_output_enabled_formats "${encodingsCsv}"`,
    `stop vendor.audio-hal && start vendor.audio-hal && killall audioserver`,
  ].join('\n');

  return { modeValue, encodingsCsv, rootScript };
}

// ---------------------------------------------------------------------------
// v4.0 — HAL próprio (libaudio_hal_np14.so) instalado por bind-mount
// ---------------------------------------------------------------------------

export interface HalOverlayTarget {
  stageFile: string;
  vendorPath: string;
  selinuxContext: string;
  label: string;
}

export const HAL_OVERLAY_TARGETS: HalOverlayTarget[] = [
  {
    stageFile: '/data/vendor/audio/libaudio_hal_np14.so',
    vendorPath: '/vendor/lib/hw/audio.primary.x86.so',
    selinuxContext: 'u:object_r:vendor_hal_file:s0',
    label: 'HAL 32-bit (serviço vendor.audio-hal é prefer32)',
  },
  {
    stageFile: '/data/vendor/audio/libaudio_hal_np14_64.so',
    vendorPath: '/vendor/lib64/hw/audio.primary.x86.so',
    selinuxContext: 'u:object_r:vendor_hal_file:s0',
    label: 'HAL 64-bit (fallback de builds x86_64-only)',
  },
  {
    stageFile: '/data/vendor/audio/audio_policy_configuration_np14.xml',
    vendorPath: '/vendor/etc/audio_policy_configuration.xml',
    selinuxContext: 'u:object_r:vendor_configs_file:s0',
    label: 'Política 7.0 (HDMI Out anexado + direct_pcm + hdmi_bitstream)',
  },
];

export const HAL_SURROUND_CHANNEL_MAP: Record<string, number[]> = {
  // ALSA slot -> índice do canal Android (sound/hda/hdmi_chmap.c)
  '5POINT1': [0, 1, 4, 5, 2, 3],
  '7POINT1': [0, 1, 4, 5, 2, 3, 6, 7],
  'QUAD': [0, 1, 2, 3],
  '2POINT1_AS_51': [0, 1, -1, -1, -1, 2],
};

export interface HalOverlayPlan {
  targets: HalOverlayTarget[];
  bindMountedPaths: string[];
  requiresNsenter: boolean;
  rollbackCommand: string;
  pcmNode: string;
}

/**
 * Monta o plano de instalação do HAL v4 (o mesmo que o app executa via su/ADB).
 * O `/vendor` é EROFS, então nada é escrito nele: apenas `mount -o bind`.
 */
export function buildHalOverlayPlan(pcmNode: string): HalOverlayPlan {
  const bindMountedPaths = HAL_OVERLAY_TARGETS.map((t) => t.vendorPath);
  return {
    targets: HAL_OVERLAY_TARGETS,
    bindMountedPaths,
    requiresNsenter: true,
    rollbackCommand: bindMountedPaths.map((p) => `umount ${p}`).join(' && '),
    pcmNode,
  };
}

export function buildHalOverlayScript(pcmNode: string, restartAudioServer = true): string {
  const plan = buildHalOverlayPlan(pcmNode);
  return [
    '# AudioSelector TV v4.0 — HAL próprio de 8 canais (bind-mount sobre /vendor EROFS)',
    'STAGE=/data/vendor/audio',
    'mkdir -p $STAGE',
    ...plan.targets.map((t) => `chcon ${t.selinuxContext} ${t.stageFile}`),
    ...plan.targets.map(
      (t) => `mountpoint -q ${t.vendorPath} || mount -o bind ${t.stageFile} ${t.vendorPath}`,
    ),
    `setprop persist.audioselector.hdmi.pcm ${pcmNode}`,
    `setprop persist.audio.hdmi.multichannel true`,
    ...(restartAudioServer ? ['setprop ctl.restart vendor.audio-hal'] : []),
    'dumpsys media.audio_flinger | grep -c "AudioSelector NP14"',
  ].join('\n');
}

export type HalOverlayStageId = 'NOT_INSTALLED' | 'STAGED' | 'BIND_MOUNTED' | 'HAL_LOADED' | 'FAILED';

export interface HalOverlayStageSpec {
  id: HalOverlayStageId;
  labelPtBr: string;
  summaryPtBr: string;
}

export const HAL_OVERLAY_STAGES: HalOverlayStageSpec[] = [
  {
    id: 'NOT_INSTALLED',
    labelPtBr: 'Não instalado',
    summaryPtBr: 'HDMI limitado a 2.0 PCM pelo HAL estéreo original do vendor.',
  },
  {
    id: 'STAGED',
    labelPtBr: 'Bibliotecas copiadas',
    summaryPtBr: 'HAL x86/x86_64 + política 7.0 prontos em /data/vendor/audio.',
  },
  {
    id: 'BIND_MOUNTED',
    labelPtBr: 'Bind-mount aplicado',
    summaryPtBr: 'Arquivos montados sobre /vendor (EROFS) — aguardando o audioserver.',
  },
  {
    id: 'HAL_LOADED',
    labelPtBr: 'HAL v4 carregado',
    summaryPtBr: '8 canais LPCM + IEC61937 ativos: 5.1/7.1 e bitstream liberados.',
  },
  {
    id: 'FAILED',
    labelPtBr: 'Falhou / revertido',
    summaryPtBr: 'O HAL v4 não carregou; o HAL original foi restaurado automaticamente.',
  },
];

export function halOverlayStage(id: HalOverlayStageId): HalOverlayStageSpec {
  return HAL_OVERLAY_STAGES.find((s) => s.id === id) ?? HAL_OVERLAY_STAGES[0];
}

export interface HalOverlayStep {
  stage: HalOverlayStageId;
  line: string;
  delayMs: number;
}

/**
 * Passo a passo do que o app executa via `su` (mesma ordem do
 * `HalOverlayInstaller.kt`). Usado pelo simulador para narrar a instalação.
 */
export function planHalOverlaySteps(pcmNode: string, abis: ('x86' | 'x86_64')[] = ['x86', 'x86_64']): HalOverlayStep[] {
  const steps: HalOverlayStep[] = [
    { stage: 'NOT_INSTALLED', line: `# HAL v4 — Nexus Player 14 (${pcmNode})`, delayMs: 150 },
  ];

  for (const abi of abis) {
    const dest = abi === 'x86' ? 'libaudio_hal_np14.so' : 'libaudio_hal_np14_64.so';
    steps.push({
      stage: 'STAGED',
      line: `cp -f /data/app/.../lib/${abi}/libaudio_hal_np14.so /data/vendor/audio/${dest}`,
      delayMs: 350,
    });
  }

  steps.push(
    { stage: 'STAGED', line: 'cp -f .../cache/audio_policy_configuration_np14.xml /data/vendor/audio/', delayMs: 220 },
    { stage: 'STAGED', line: 'chcon u:object_r:vendor_hal_file:s0 /data/vendor/audio/libaudio_hal_np14.so', delayMs: 200 },
    { stage: 'STAGED', line: 'chmod 0644 + chown root:root (HAL 32/64-bit + política)', delayMs: 200 },
  );

  for (const target of HAL_OVERLAY_TARGETS) {
    steps.push({
      stage: 'BIND_MOUNTED',
      line: `mount -o bind ${target.stageFile} ${target.vendorPath}`,
      delayMs: 260,
    });
  }

  steps.push(
    { stage: 'BIND_MOUNTED', line: `nsenter -t 1 -m -- mountpoint -q /vendor/etc/audio_policy_configuration.xml`, delayMs: 220 },
    { stage: 'BIND_MOUNTED', line: `setprop persist.audioselector.hdmi.pcm ${pcmNode}`, delayMs: 160 },
    { stage: 'BIND_MOUNTED', line: 'setprop ctl.restart vendor.audio-hal', delayMs: 300 },
    { stage: 'HAL_LOADED', line: 'dumpsys media.audio_flinger | grep -c "AudioSelector NP14" → 1', delayMs: 500 },
    { stage: 'HAL_LOADED', line: 'NP14_MOUNTED_OK / NP14_HAL_LOADED_OK / NP14_POLICY_LOADED_OK', delayMs: 200 },
    {
      stage: 'HAL_LOADED',
      line: '8ch LPCM 5.1/7.1 + AC-3/E-AC-3/Atmos JOC/DTS/DTS-HD liberados no AudioFlinger',
      delayMs: 0,
    },
  );

  return steps;
}
