import { describe, expect, it } from 'vitest';
import {
  ALSA_GPU_NODE_PRESETS,
  buildHalOverlayPlan,
  buildHalOverlayScript,
  buildNexusPlayer14RootScript,
  halOverlayStage,
  HAL_OVERLAY_STAGES,
  HAL_SURROUND_CHANNEL_MAP,
  planHalOverlaySteps,
  evaluateFormatStatuses,
  SURROUND_FORMATS,
} from './audioEngineLogic';

describe('audioEngineLogic — Nexus Player 14 (LineageOS 21.0 x86_64)', () => {
  it('contorna bug IntelHDMI e ativa todos os 12 formatos (2.0 a Dolby Atmos/TrueHD/DTS-HD) em force_all', () => {
    const intelNode = ALSA_GPU_NODE_PRESETS.find((n) => n.pcmNodeName === 'pcmC0D3p')!;
    expect(intelNode.isIgnoredIntelHdmiBug).toBe(true);

    const statuses = evaluateFormatStatuses('force_all', intelNode, new Set());
    expect(statuses.every((s) => s.enabledInSystem)).toBe(true);
    expect(statuses.length).toBe(SURROUND_FORMATS.length);
  });

  it('restringe apenas a PCM 2.0 quando em modo Downmix Seguro (never)', () => {
    const amdNode = ALSA_GPU_NODE_PRESETS[1];
    const statuses = evaluateFormatStatuses('never', amdNode, new Set(['dolby_truehd_atmos']));
    const enabledIds = statuses.filter((s) => s.enabledInSystem).map((s) => s.spec.id);

    expect(enabledIds).toEqual(['pcm_2_0']);
  });

  it('gera script Dual-HAL (persist.audio.hdmi.* + hal.audio.out.hdmi + IEC958 + vendor.audio-hal)', () => {
    const amdNode = ALSA_GPU_NODE_PRESETS.find((n) => n.pcmNodeName === 'pcmC1D7p')!;
    const statuses = evaluateFormatStatuses('force_all', amdNode, new Set());
    const script = buildNexusPlayer14RootScript('force_all', amdNode, 0, statuses);

    expect(script.modeValue).toBe(2);
    expect(script.rootScript).toContain('setprop persist.audio.hdmi.card HDMI');
    expect(script.rootScript).toContain('setprop persist.audio.hdmi.device 7');
    expect(script.rootScript).toContain('setprop persist.audio.hdmi.multichannel true');
    expect(script.rootScript).toContain('setprop hal.audio.out.hdmi pcmC1D7p');
  });
});

describe('v4.0 — HAL próprio (bind-mount sobre /vendor EROFS)', () => {
  it('gera script com chcon, bind-mount do HAL 32/64-bit e da política 7.0', () => {
    const script = buildHalOverlayScript('pcmC1D7p');

    expect(script).toContain('chcon u:object_r:vendor_hal_file:s0 /data/vendor/audio/libaudio_hal_np14.so');
    expect(script).toContain(
      'mount -o bind /data/vendor/audio/libaudio_hal_np14.so /vendor/lib/hw/audio.primary.x86.so',
    );
    expect(script).toContain(
      'mount -o bind /data/vendor/audio/libaudio_hal_np14_64.so /vendor/lib64/hw/audio.primary.x86.so',
    );
    expect(script).toContain(
      'mount -o bind /data/vendor/audio/audio_policy_configuration_np14.xml /vendor/etc/audio_policy_configuration.xml',
    );
    expect(script).toContain('setprop persist.audioselector.hdmi.pcm pcmC1D7p');
    expect(script).toContain('setprop ctl.restart vendor.audio-hal');
    expect(script).toContain('AudioSelector NP14');
  });

  it('mantém a ordem de canais Android -> ALSA do hdmi_chmap.c', () => {
    expect(HAL_SURROUND_CHANNEL_MAP['5POINT1']).toEqual([0, 1, 4, 5, 2, 3]);
    expect(HAL_SURROUND_CHANNEL_MAP['7POINT1']).toEqual([0, 1, 4, 5, 2, 3, 6, 7]);
  });

  it('monta o alvo de rollback com os três bind-mounts', () => {
    const plan = buildHalOverlayPlan('pcmC1D3p');
    expect(plan.bindMountedPaths).toHaveLength(3);
    expect(plan.rollbackCommand).toContain('umount /vendor/etc/audio_policy_configuration.xml');
  });
});

describe('v4.0 — fluxo do botão "INSTALAR HAL v4" no simulador', () => {
  it('narra a instalação até HAL_LOADED passando por STAGED e BIND_MOUNTED', () => {
    const steps = planHalOverlaySteps('pcmC1D7p');
    const stages = steps.map((s) => s.stage);

    expect(stages).toContain('STAGED');
    expect(stages).toContain('BIND_MOUNTED');
    expect(stages[stages.length - 1]).toBe('HAL_LOADED');

    const text = steps.map((s) => s.line).join('\n');
    expect(text).toContain('/data/vendor/audio/libaudio_hal_np14.so');
    expect(text).toContain('/data/vendor/audio/libaudio_hal_np14_64.so');
    expect(text).toContain('setprop ctl.restart vendor.audio-hal');
    expect(text).toContain('AudioSelector NP14');
  });

  it('descreve cada estágio em português e o resumo do HAL_LOADED', () => {
    expect(halOverlayStage('NOT_INSTALLED').labelPtBr).toContain('Não instalado');
    expect(halOverlayStage('HAL_LOADED').summaryPtBr).toContain('8 canais');
    expect(HAL_OVERLAY_STAGES).toHaveLength(5);
  });
});
