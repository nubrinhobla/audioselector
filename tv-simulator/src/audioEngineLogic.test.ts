import { describe, expect, it } from 'vitest';
import {
  ALSA_GPU_NODE_PRESETS,
  buildNexusPlayer14RootScript,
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

  it('gera script Root (su) com setprop hal.audio.out.hdmi, IEC958 e killall audioserver', () => {
    const nvidiaNode = ALSA_GPU_NODE_PRESETS.find((n) => n.pcmNodeName === 'pcmC1D3p')!;
    const statuses = evaluateFormatStatuses('force_all', nvidiaNode, new Set());
    const script = buildNexusPlayer14RootScript('force_all', nvidiaNode, 0, statuses);

    expect(script.modeValue).toBe(2);
    expect(script.rootScript).toContain('setprop hal.audio.out.hdmi pcmC1D3p');
    expect(script.rootScript).toContain('alsa_amixer -c 1 set IEC958 on');
    expect(script.rootScript).toContain('killall audioserver');
  });
});
