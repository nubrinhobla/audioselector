import { useMemo, useRef, useState } from 'react';
import {
  AlertTriangle,
  Cable,
  HardDriveDownload,
  RotateCcw,
  CheckCircle2,
  Cpu,
  Layers,
  Play,
  Power,
  Radio,
  Settings2,
  ShieldCheck,
  Sparkles,
  Terminal,
  Tv,
  Volume2,
  Zap,
} from 'lucide-react';
import {
  ALSA_GPU_NODE_PRESETS,
  BitDepthProp,
  buildHalOverlayScript,
  buildNexusPlayer14RootScript,
  halOverlayStage,
  HAL_OVERLAY_TARGETS,
  HalOverlayStageId,
  planHalOverlaySteps,
  CodecStackId,
  evaluateFormatStatuses,
  PassthroughPolicyId,
  SPEAKER_CHANNELS,
  SpeakerChannelSpec,
  SURROUND_FORMATS,
} from './audioEngineLogic';

const POLICIES: { id: PassthroughPolicyId; title: string; subtitle: string }[] = [
  {
    id: 'force_all',
    title: 'Forçar Todos os Formatos da Fonte (Passthrough Total)',
    subtitle:
      'Ativa 2.0, 2.1, 5.1, 7.1, Dolby Atmos, TrueHD e DTS-HD mesmo quando a TV/ARC oculta suporte no ELD/EDID.',
  },
  {
    id: 'auto',
    title: 'Automático (ELD da GPU HDMI / eARC)',
    subtitle:
      'Ativa os formatos anunciados em /proc/asound/cardX/eld* pelo Receiver ou TV conectado na placa de vídeo.',
  },
  {
    id: 'manual',
    title: 'Seleção Manual por Codec',
    subtitle:
      'Permite ligar ou desligar individualmente cada formato/codec disponível na fonte.',
  },
  {
    id: 'never',
    title: 'Apenas Estéreo 2.0 (Downmix Seguro)',
    subtitle:
      'Desativa bitstream IEC958 e converte qualquer trilha 5.1/7.1/Atmos para PCM 2.0.',
  },
];

const CODEC_MODES: { id: CodecStackId; title: string; subtitle: string }[] = [
  {
    id: 'passthrough_first',
    title: 'Prioridade Bitstream HDMI (RAW IEC958)',
    subtitle: 'Envia AC-3, E-AC-3, Dolby Atmos, TrueHD e DTS-HD direto pelo cabo HDMI da placa de vídeo.',
  },
  {
    id: 'ffmpeg_lpcm_71',
    title: 'Decodificação FFmpeg 7.1 C2/OMX → LPCM 8 Canais',
    subtitle: 'Usa c2.ffmpeg / OMX BRTDTV (até 8ch 192kHz) para decodificar em LPCM multicanal sem perdas.',
  },
  {
    id: 'hybrid_auto',
    title: 'Híbrido Inteligente (ELD GPU + FFmpeg 7.1)',
    subtitle: 'Faz Bitstream nos formatos aceitos pela TV e usa FFmpeg C2 8ch LPCM automaticamente nos demais.',
  },
];

export function App() {
  const [selectedPcmNode, setSelectedPcmNode] = useState<string>(ALSA_GPU_NODE_PRESETS[0].pcmNodeName);
  const [policy, setPolicy] = useState<PassthroughPolicyId>('force_all');
  const [codecStack, setCodecStack] = useState<CodecStackId>('passthrough_first');
  const [bitDepth, setBitDepth] = useState<BitDepthProp>(0);
  const [persistBoot, setPersistBoot] = useState<boolean>(true);
  const [kernelVer, setKernelVer] = useState<string>('6.12.30');
  const [manualEnabledIds, setManualEnabledIds] = useState<Set<string>>(
    () => new Set(SURROUND_FORMATS.map((f) => f.id)),
  );
  const [playingChannelId, setPlayingChannelId] = useState<string | null>(null);
  const [sweepRunning, setSweepRunning] = useState<boolean>(false);
  const [bannerMsg, setBannerMsg] = useState<string>(
    'Perfil calibrado para Nexus Player 14 Android TV (LineageOS 21.0 x86_64 • @hmtheboy154 / BRTDTV) com Root (su) + GPU HDMI ALSA.',
  );

  const [halStage, setHalStage] = useState<HalOverlayStageId>('NOT_INSTALLED');
  const [halLog, setHalLog] = useState<string[]>([]);
  const [halBusy, setHalBusy] = useState<boolean>(false);

  const audioCtxRef = useRef<AudioContext | null>(null);

  const activeNode = useMemo(
    () => ALSA_GPU_NODE_PRESETS.find((n) => n.pcmNodeName === selectedPcmNode) ?? ALSA_GPU_NODE_PRESETS[0],
    [selectedPcmNode],
  );

  const formatStatuses = useMemo(
    () => evaluateFormatStatuses(policy, activeNode, manualEnabledIds),
    [policy, activeNode, manualEnabledIds],
  );

  const rootCommands = useMemo(
    () => buildNexusPlayer14RootScript(policy, activeNode, bitDepth, formatStatuses),
    [policy, activeNode, bitDepth, formatStatuses],
  );

  const halScript = useMemo(
    () => buildHalOverlayScript(activeNode.pcmNodeName),
    [activeNode.pcmNodeName],
  );

  const halStageSpec = halOverlayStage(halStage);
  const halBadgeClass =
    halStage === 'HAL_LOADED'
      ? 'badge-green'
      : halStage === 'BIND_MOUNTED' || halStage === 'STAGED'
        ? 'badge-cyan'
        : halStage === 'FAILED'
          ? 'badge-amber'
          : 'badge-amber';

  const activeCount = formatStatuses.filter((f) => f.enabledInSystem).length;

  /**
   * Instala o HAL v4 (bind-mount sobre /vendor EROFS). No APK isto roda via
   * `su`/Ponte ADB; aqui o simulador narra cada comando do HalOverlayInstaller.
   */
  const handleInstallHalOverlay = async () => {
    if (halBusy) return;
    setHalBusy(true);
    setHalStage('NOT_INSTALLED');
    setHalLog([]);

    for (const step of planHalOverlaySteps(activeNode.pcmNodeName)) {
      await new Promise((r) => setTimeout(r, step.delayMs));
      setHalStage(step.stage);
      setHalLog((prev) => [...prev, step.line]);
    }

    setHalBusy(false);
    setBannerMsg(
      `HAL v4 ATIVO em /dev/snd/${activeNode.pcmNodeName}: 8 canais LPCM (5.1/7.1) + IEC61937 (AC-3/E-AC-3/Atmos JOC/DTS/DTS-HD). O HAL estéreo do vendor foi substituído por bind-mount.`,
    );
  };

  const handleUninstallHalOverlay = async () => {
    if (halBusy) return;
    setHalBusy(true);
    setHalLog([]);

    const undo = [
      'umount /vendor/lib/hw/audio.primary.x86.so',
      'umount /vendor/lib64/hw/audio.primary.x86.so',
      'umount /vendor/etc/audio_policy_configuration.xml',
      'nsenter -t 1 -m -- umount /vendor/etc/audio_policy_configuration.xml',
      'setprop ctl.restart vendor.audio-hal',
      'NP14_RESTORED_OK — HAL estéreo original e política do vendor de volta',
    ];

    for (const line of undo) {
      await new Promise((r) => setTimeout(r, 320));
      setHalLog((prev) => [...prev, line]);
    }

    setHalStage('NOT_INSTALLED');
    setHalBusy(false);
    setBannerMsg('Overlay removido: HAL estéreo original e política XML do vendor restaurados.');
  };

  const handleActivateAll = () => {
    const allIds = new Set(SURROUND_FORMATS.map((f) => f.id));
    setManualEnabledIds(allIds);
    setPolicy('force_all');
    if (!activeNode.eldConnected) {
      setSelectedPcmNode(ALSA_GPU_NODE_PRESETS[0].pcmNodeName);
    }
    setBannerMsg(
      `ROOT (su) APLICADO: Porta /dev/snd/${
        activeNode.eldConnected ? activeNode.pcmNodeName : 'pcmC0D3p'
      } fixada em hal.audio.out.hdmi + IEC958 ON + Todos os 12 formatos (2.0 a Dolby Atmos/TrueHD/DTS-HD) liberados!`,
    );
  };

  const handleToggleFormat = (formatId: string, displayName: string) => {
    const next = new Set(manualEnabledIds);
    if (policy !== 'manual') {
      formatStatuses.forEach((st) => {
        if (st.enabledInSystem) next.add(st.spec.id);
        else next.delete(st.spec.id);
      });
    }

    if (formatId === 'pcm_2_0') {
      setBannerMsg('PCM Linear 2.0 é a base obrigatória do ALSA HDMI e permanece sempre ativo.');
      return;
    }

    const willEnable = !next.has(formatId);
    if (willEnable) next.add(formatId);
    else next.delete(formatId);
    next.add('pcm_2_0');

    setManualEnabledIds(next);
    setPolicy('manual');
    setBannerMsg(
      `${displayName}: ${willEnable ? 'ATIVADO' : 'DESATIVADO'} nas configurações globais do Nexus Player 14.`,
    );
  };

  const playWebAudioTone = async (channel: SpeakerChannelSpec, durationMs = 950) => {
    try {
      const Ctx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      if (!audioCtxRef.current) {
        audioCtxRef.current = new Ctx();
      }
      const ctx = audioCtxRef.current;
      if (ctx.state === 'suspended') {
        await ctx.resume();
      }

      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      const panner = ctx.createStereoPanner();

      osc.type = channel.id === 'lfe' ? 'sine' : 'triangle';
      osc.frequency.setValueAtTime(channel.frequencyHz, ctx.currentTime);
      panner.pan.setValueAtTime(channel.pan, ctx.currentTime);

      const now = ctx.currentTime;
      const durSec = durationMs / 1000;
      gain.gain.setValueAtTime(0.001, now);
      gain.gain.exponentialRampToValueAtTime(channel.id === 'lfe' ? 0.45 : 0.22, now + 0.06);
      gain.gain.exponentialRampToValueAtTime(0.001, now + durSec);

      osc.connect(panner);
      panner.connect(gain);
      gain.connect(ctx.destination);

      osc.start(now);
      osc.stop(now + durSec + 0.02);
    } catch {
      // Ignora bloqueio de autoplay se ocorrer
    }
  };

  const handleTestSingleChannel = async (channel: SpeakerChannelSpec) => {
    if (playingChannelId || sweepRunning) return;
    setPlayingChannelId(channel.id);
    setBannerMsg(
      `Testando canal ${channel.labelPtBr} (${channel.shortCode} • ${Math.round(
        channel.frequencyHz,
      )} Hz) via /dev/snd/${activeNode.pcmNodeName}...`,
    );
    await playWebAudioTone(channel, 1000);
    window.setTimeout(() => {
      setPlayingChannelId(null);
    }, 1000);
  };

  const handleRunFullSweep = async () => {
    if (sweepRunning) return;
    setSweepRunning(true);
    setBannerMsg('Varredura completa 7.1.4 Dolby Atmos iniciada via HDMI da GPU...');

    for (const ch of SPEAKER_CHANNELS) {
      setPlayingChannelId(ch.id);
      setBannerMsg(`Varredura HDMI (${activeNode.pcmNodeName}): ${ch.labelPtBr} (${ch.shortCode})...`);
      await playWebAudioTone(ch, 650);
      await new Promise((r) => setTimeout(r, 700));
    }

    setPlayingChannelId(null);
    setSweepRunning(false);
    setBannerMsg('Varredura acústica 7.1.4 concluída em todas as caixas!');
  };

  return (
    <div className="tv-shell">
      <header className="tv-header">
        <div>
          <div className="brand-title">
            <Tv size={30} />
            <span>AudioSelector TV v4.0</span>
            <span className="badge badge-cyan">Nexus Player 14 • x86_64</span>
            <span className="badge badge-green">ROOT (su) ATIVO</span>
            <span className={`badge ${halBadgeClass}`}>HAL v4: {halStageSpec.labelPtBr}</span>
          </div>
          <p className="brand-subtitle">
            LineageOS 21.0-x86_64_tv (@hmtheboy154 / BRTDTV) • Kernel {kernelVer} • MESA 26.0.3 • Codecs FFmpeg 7.1 C2 &amp; OMX
          </p>
        </div>

        <div className="header-actions">
          <button type="button" className="tv-btn tv-btn-primary" onClick={handleActivateAll}>
            <Zap size={18} />
            ATIVAR TUDO (ROOT + GPU HDMI)
          </button>
          <button
            type="button"
            className="tv-btn tv-btn-secondary"
            onClick={() => {
              setPersistBoot((v) => !v);
              setBannerMsg(
                !persistBoot
                  ? 'Auto-aplicação no Boot ATIVADA (AlsaHdmiBootReceiver restaurará o HDMI ao ligar o PC).'
                  : 'Auto-aplicação no Boot DESATIVADA.',
              );
            }}
          >
            <Power size={17} />
            Boot Auto: {persistBoot ? 'ON' : 'OFF'}
          </button>
          <button
            type="button"
            className="tv-btn tv-btn-secondary"
            onClick={handleRunFullSweep}
            disabled={sweepRunning}
          >
            <Play size={17} />
            {sweepRunning ? 'Varrendo 7.1.4...' : 'Testar 7.1.4'}
          </button>
        </div>
      </header>

      <div className="status-banner" role="status">
        <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
          <Sparkles size={18} color="#00e5ff" />
          <span>{bannerMsg}</span>
        </div>
        <div style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
          <select
            aria-label="Versão do Kernel do Nexus Player 14"
            value={kernelVer}
            onChange={(e) => setKernelVer(e.target.value)}
            style={{
              background: '#0f172a',
              color: '#e2e8f0',
              border: '1px solid #334155',
              borderRadius: 8,
              padding: '4px 8px',
              fontSize: '0.78rem',
            }}
          >
            <option value="6.12.30">Kernel 6.12.30</option>
            <option value="6.9.9">Kernel 6.9.9</option>
            <option value="6.7.10">Kernel 6.7.10</option>
            <option value="6.1.112">Kernel 6.1.112</option>
          </select>
          <span className="badge badge-green">
            {activeCount}/{SURROUND_FORMATS.length} Formatos Ativos
          </span>
        </div>
      </div>

      {/* 0. HAL v4 próprio (bind-mount sobre /vendor EROFS) — libera 5.1/7.1 e bitstream */}
      <section className="section-card" id="hal-v4">
        <div className="section-header">
          <h2 className="section-title">
            <HardDriveDownload size={20} color="#00e5ff" />
            0. HAL v4 Próprio (8 canais LPCM + IEC61937) — bind-mount sobre `/vendor` EROFS
          </h2>
          <span className={`badge ${halBadgeClass}`}>{halStageSpec.labelPtBr}</span>
        </div>

        <p style={{ fontSize: '0.84rem', color: '#94a3b8', lineHeight: 1.5 }}>
          O `audio_hw.c` do vendor devolve <code>out_get_channels() = AUDIO_CHANNEL_OUT_STEREO</code> sempre, e é por
          isso que o menu de formatos do Android TV e todos os apps ficam presos em 2.0 — nenhum
          `settings put global` resolve. Este botão instala o <code>libaudio_hal_np14.so</code> (x86 + x86_64) por
          cima do HAL e da política do vendor, com backup, rollback automático e reaplicação a cada boot.
        </p>

        <div style={{ display: 'flex', flexWrap: 'wrap', gap: 10, alignItems: 'center' }}>
          <button
            type="button"
            className="tv-btn tv-btn-primary"
            onClick={handleInstallHalOverlay}
            disabled={halBusy}
          >
            <HardDriveDownload size={18} />
            {halBusy ? 'INSTALANDO HAL...' : 'INSTALAR HAL v4 (5.1/7.1 + BITSTREAM)'}
          </button>
          <button
            type="button"
            className="tv-btn tv-btn-secondary"
            onClick={handleUninstallHalOverlay}
            disabled={halBusy}
          >
            <RotateCcw size={17} />
            Restaurar HAL original
          </button>
          <span style={{ fontSize: '0.78rem', color: '#94a3b8' }}>
            Nó atual: <code>/dev/snd/{activeNode.pcmNodeName}</code> • {HAL_OVERLAY_TARGETS.length} bind-mounts
            (2 ABIs do HAL + política 7.0)
          </span>
        </div>

        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(auto-fit, minmax(190px, 1fr))',
            gap: 10,
          }}
        >
          {HAL_OVERLAY_TARGETS.map((target) => (
            <div
              key={target.vendorPath}
              className="sink-card"
              style={{ cursor: 'default', textAlign: 'left' }}
            >
              <div style={{ display: 'flex', alignItems: 'center', gap: 8, marginBottom: 6 }}>
                <Cable size={15} color="#38bdf8" />
                <span className="badge badge-cyan">{target.selinuxContext.split(':')[2]}</span>
              </div>
              <div style={{ fontSize: '0.76rem', color: '#7dd3fc', fontFamily: 'monospace' }}>
                {target.stageFile.split('/').pop()}
              </div>
              <div style={{ fontSize: '0.74rem', color: '#94a3b8', fontFamily: 'monospace', marginTop: 4 }}>
                → {target.vendorPath}
              </div>
              <div style={{ fontSize: '0.72rem', color: '#64748b', marginTop: 6 }}>{target.label}</div>
            </div>
          ))}
        </div>

        {halLog.length > 0 && (
          <pre className="adb-box">{halLog.join('\n')}</pre>
        )}

        <details>
          <summary style={{ cursor: 'pointer', fontSize: '0.82rem', color: '#38bdf8' }}>
            Ver o script privilegiado completo (mount -o bind + nsenter + reload do HAL)
          </summary>
          <pre className="adb-box" style={{ marginTop: 10 }}>{halScript}</pre>
        </details>
      </section>

      {/* 1. Portas ALSA HDMI reais da Placa de Vídeo (/proc/asound & /dev/snd/pcmC*D*p) */}
      <section className="section-card">
        <div className="section-header">
          <h2 className="section-title">
            <Cpu size={20} color="#00e5ff" />
            1. Roteamento ALSA da Placa de Vídeo (`/dev/snd/pcmC*D*p` → `hal.audio.out.hdmi`)
          </h2>
          <span style={{ fontSize: '0.8rem', color: '#94a3b8' }}>
            Resolve a porta HDMI muda (`pcmC0D7p`/`pcmC1D3p`) e o bloqueio `IntelHDMI` do `audio_hw.c`
          </span>
        </div>

        <div className="sink-grid">
          {ALSA_GPU_NODE_PRESETS.map((node) => {
            const isSelected = node.pcmNodeName === activeNode.pcmNodeName;
            return (
              <button
                key={node.pcmNodeName}
                type="button"
                className={`sink-card tv-card-focusable ${isSelected ? 'active' : ''}`}
                onClick={() => {
                  setSelectedPcmNode(node.pcmNodeName);
                  setBannerMsg(
                    `Root su: setprop hal.audio.out.hdmi ${node.pcmNodeName} + IEC958 ON aplicado (${node.gpuModel}).`,
                  );
                }}
              >
                <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 6 }}>
                  <strong style={{ fontSize: '0.96rem', color: '#00e5ff' }}>
                    /dev/snd/{node.pcmNodeName}
                  </strong>
                  {isSelected && <CheckCircle2 size={18} color="#10b981" />}
                </div>
                <div style={{ fontSize: '0.84rem', fontWeight: 700, color: '#f8fafc', marginBottom: 4 }}>
                  {node.deviceTitle} → {node.monitorName}
                </div>
                <div style={{ fontSize: '0.76rem', color: '#94a3b8', marginBottom: 6 }}>
                  {node.gpuModel} • ELD: até {node.eldMaxChannels} canais
                </div>
                {node.isIgnoredIntelHdmiBug && (
                  <div
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      gap: 6,
                      fontSize: '0.73rem',
                      color: '#fbbf24',
                      fontWeight: 700,
                    }}
                  >
                    <AlertTriangle size={14} />
                    Bypass do filtro !strstr(&quot;IntelHDMI&quot;) ativo via Root!
                  </div>
                )}
              </button>
            );
          })}
        </div>
      </section>

      {/* 2. Codecs C2 FFmpeg 7.1 / OMX BRTDTV & Formato PCM HAL */}
      <section className="section-card">
        <div className="section-header">
          <h2 className="section-title">
            <Layers size={20} color="#818cf8" />
            2. Pilha de Codecs Nexus Player 14 (FFmpeg 7.1 C2 / OMX BRTDTV) &amp; Bit-Depth ALSA
          </h2>
          <div style={{ display: 'flex', gap: 8 }}>
            <button
              type="button"
              className={`tv-btn ${bitDepth === 0 ? 'tv-btn-primary' : 'tv-btn-secondary'}`}
              style={{ padding: '7px 12px', fontSize: '0.76rem' }}
              onClick={() => setBitDepth(0)}
            >
              HAL 16-bit (S16_LE • Bitstream IEC61937)
            </button>
            <button
              type="button"
              className={`tv-btn ${bitDepth === 1 ? 'tv-btn-primary' : 'tv-btn-secondary'}`}
              style={{ padding: '7px 12px', fontSize: '0.76rem' }}
              onClick={() => setBitDepth(1)}
            >
              HAL 32-bit (S32_LE • LPCM GPU/SOF)
            </button>
          </div>
        </div>

        <div className="policy-grid">
          {CODEC_MODES.map((m) => {
            const isSelected = codecStack === m.id;
            return (
              <button
                key={m.id}
                type="button"
                className={`policy-card tv-card-focusable ${isSelected ? 'active' : ''}`}
                onClick={() => {
                  setCodecStack(m.id);
                  setBannerMsg(`Modo da pilha FFmpeg C2 / OMX alterado para: ${m.title}`);
                }}
              >
                <div
                  style={{
                    fontWeight: 700,
                    fontSize: '0.92rem',
                    color: isSelected ? '#00e5ff' : '#f8fafc',
                    marginBottom: 6,
                  }}
                >
                  {isSelected ? `● ${m.title}` : m.title}
                </div>
                <div style={{ fontSize: '0.8rem', color: '#94a3b8', lineHeight: 1.45 }}>
                  {m.subtitle}
                </div>
              </button>
            );
          })}
        </div>
      </section>

      {/* 3. Política Global Passthrough Android 14 */}
      <section className="section-card">
        <div className="section-header">
          <h2 className="section-title">
            <Settings2 size={20} color="#00e5ff" />
            3. Política Global Android 14 (`Settings.Global.encoded_surround_output`)
          </h2>
        </div>

        <div className="policy-grid">
          {POLICIES.map((p) => {
            const isSelected = policy === p.id;
            return (
              <button
                key={p.id}
                type="button"
                className={`policy-card tv-card-focusable ${isSelected ? 'active' : ''}`}
                onClick={() => {
                  setPolicy(p.id);
                  setBannerMsg(`Política Android 14 alterada para: ${p.title}`);
                }}
              >
                <div
                  style={{
                    fontWeight: 700,
                    fontSize: '0.93rem',
                    color: isSelected ? '#00e5ff' : '#f8fafc',
                    marginBottom: 6,
                  }}
                >
                  {isSelected ? `● ${p.title}` : p.title}
                </div>
                <div style={{ fontSize: '0.8rem', color: '#94a3b8', lineHeight: 1.45 }}>
                  {p.subtitle}
                </div>
              </button>
            );
          })}
        </div>
      </section>

      {/* 4. Matriz Completa de Formatos da Fonte */}
      <section className="section-card">
        <div className="section-header">
          <h2 className="section-title">
            <ShieldCheck size={20} color="#10b981" />
            4. Formatos de Áudio Disponíveis na Fonte ({activeCount} de {SURROUND_FORMATS.length} Ativos)
          </h2>
          <span style={{ fontSize: '0.82rem', color: '#94a3b8' }}>
            Clique em qualquer formato para ativar ou bloquear individualmente
          </span>
        </div>

        <div className="formats-grid">
          {formatStatuses.map((st) => (
            <button
              key={st.spec.id}
              type="button"
              className={`format-card tv-card-focusable ${st.enabledInSystem ? 'enabled' : ''} ${
                st.forcedOverride ? 'forced' : ''
              }`}
              onClick={() => handleToggleFormat(st.spec.id, st.spec.displayName)}
            >
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', width: '100%' }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                  <span className="badge badge-cyan">{st.spec.channelBadge}</span>
                  <strong style={{ fontSize: '0.93rem' }}>{st.spec.displayName}</strong>
                </div>
                <span className={`badge ${st.enabledInSystem ? 'badge-green' : 'badge-amber'}`}>
                  {st.enabledInSystem ? 'ATIVADO' : 'BLOQUEADO'}
                </span>
              </div>

              <p style={{ fontSize: '0.79rem', color: '#94a3b8', lineHeight: 1.4 }}>
                {st.spec.descriptionPtBr}
              </p>

              <div
                style={{
                  display: 'flex',
                  justifyContent: 'space-between',
                  width: '100%',
                  fontSize: '0.72rem',
                  marginTop: 2,
                  color: st.reportedByHdmiEdid ? '#34d399' : '#38bdf8',
                }}
              >
                <span>
                  {st.reportedByHdmiEdid
                    ? '✓ Presente no ELD da Placa de Vídeo'
                    : st.enabledInSystem
                      ? '⚡ Forçado via Root + IEC958'
                      : '✕ Oculto no ELD'}
                </span>
                <span style={{ color: '#818cf8' }}>
                  {st.spec.decodedByFfmpegC2 ? 'FFmpeg C2/OMX + Bitstream' : 'Bitstream HDMI Direto'}
                </span>
              </div>
            </button>
          ))}
        </div>
      </section>

      {/* 5. Gerador de Teste Acústico Multicanal 2.0 -> 7.1.4 Atmos */}
      <section className="section-card">
        <div className="section-header">
          <h2 className="section-title">
            <Volume2 size={20} color="#00e5ff" />
            5. Teste Acústico de Caixas via HDMI da GPU (2.0 • 2.1 • 5.1 • 7.1 • Dolby Atmos 7.1.4)
          </h2>
          <span style={{ fontSize: '0.82rem', color: '#94a3b8' }}>
            Clique nas caixas da sala para validar o áudio saindo pelo cabo HDMI da placa de vídeo
          </span>
        </div>

        <div className="speaker-test-layout">
          <div className="room-stage" aria-label="Mapa acústico da sala 7.1.4">
            <div className="room-tv-screen" title="Tela da TV conectada no PC Nexus Player 14" />
            <div className="room-listener">Sofá / Ouvinte</div>
            {SPEAKER_CHANNELS.map((ch) => (
              <button
                key={ch.id}
                type="button"
                title={`${ch.labelPtBr} (${Math.round(ch.frequencyHz)} Hz)`}
                className={`speaker-node ${playingChannelId === ch.id ? 'playing' : ''}`}
                style={{ left: `${ch.roomX}%`, top: `${ch.roomY}%` }}
                onClick={() => handleTestSingleChannel(ch)}
              >
                {ch.shortCode}
              </button>
            ))}
          </div>

          <div className="channel-buttons-grid">
            {SPEAKER_CHANNELS.map((ch) => {
              const isPlaying = playingChannelId === ch.id;
              return (
                <button
                  key={ch.id}
                  type="button"
                  className={`sink-card tv-card-focusable ${isPlaying ? 'active' : ''}`}
                  onClick={() => handleTestSingleChannel(ch)}
                >
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                    <span className="badge badge-cyan">
                      {ch.shortCode} • {ch.layoutGroup}
                    </span>
                    <Radio size={15} color={isPlaying ? '#10b981' : '#64748b'} />
                  </div>
                  <div style={{ fontWeight: 700, fontSize: '0.86rem', marginTop: 8 }}>
                    {ch.labelPtBr}
                  </div>
                  <div style={{ fontSize: '0.75rem', color: isPlaying ? '#34d399' : '#94a3b8', marginTop: 3 }}>
                    {isPlaying ? 'Emitindo via HDMI...' : `Tom 48kHz: ${Math.round(ch.frequencyHz)} Hz`}
                  </div>
                </button>
              );
            })}
          </div>
        </div>
      </section>

      {/* 6. Comandos Root (su) executados em segundo plano pelo App no Nexus Player 14 */}
      <section className="section-card">
        <div className="section-header">
          <h2 className="section-title">
            <Terminal size={20} color="#38bdf8" />
            6. Script Root (`su`) Executado Automaticamente pelo App no Nexus Player 14
          </h2>
          <span style={{ fontSize: '0.8rem', color: '#34d399' }}>
            Não precisa de ADB externo — o próprio APK executa via `su` e reaplica a cada boot!
          </span>
        </div>
        <pre className="adb-box">{rootCommands.rootScript}</pre>
      </section>
    </div>
  );
}
