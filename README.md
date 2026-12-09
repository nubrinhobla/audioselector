# AudioSelector TV — Edição Nexus Player 14 (LineageOS 21.0 x86_64)

Aplicativo utilitário de sistema feito sob medida para o **Nexus Player 14 Android TV** (**LineageOS 21.0-x86_64_tv por @hmtheboy154 / BRTDTV**), utilizando **Root (`su`)**, controle direto de nós **ALSA HDMI da Placa de Vídeo (`/dev/snd/pcmC*D*p`)**, **IEC958 Bitstream** e integração com a pilha **FFmpeg 7.1 C2 / OMX** para ativar **todos os formatos de áudio disponíveis na fonte** (`2.0`, `2.1`, `5.1`, `7.1`, `Dolby Digital`, `Dolby Digital Plus`, `Dolby Atmos`, `Dolby TrueHD`, `Dolby MAT`, `DTS` e `DTS-HD MA / DTS:X`).

---

## Por que um App Específico para o Nexus Player 14 (LineageOS 21 x86_64)?

Ao inspecionar o código-fonte do HAL de áudio usado na sua ISO (`android-generic/platform_hardware_libaudio/hal/audio_hw.c` e `LineageOS-TV-x86/android_device_generic_x86_64_tv/init.sh`), identificamos **4 gargalos reais** que impedem o áudio multicanal/Atmos no PC ligado via HDMI:

1. **Bloqueio Hardcoded de GPUs Intel (`!strstr(info->id, "IntelHDMI")`)**: O `select_card()` do `audio_hw.c` ignora placas cujo identificador contenha `IntelHDMI`, caindo para o áudio analógico da placa-mãe (`pcmC0D0p`).
2. **Múltiplos pinos HDMI na GPU (`pcmC*D3p`, `pcmC*D7p`, `pcmC*D8p`, `pcmC*D9p`)**: Placas AMD (`amdgpu`), NVIDIA e Intel expõem de 3 a 4 saídas HDMI/DP diferentes. O HAL pega apenas a primeira e mantém em cache estático (`cached_info[7]`), deixando a TV muda se o cabo estiver na segunda porta HDMI.
3. **Switches Digitais `IEC958` Mutados para Bitstream**: Sem ativar todos os índices `IEC958` via `alsa_amixer`, trilhas Bitstream (`AC-3`, `E-AC-3 Atmos`, `TrueHD`, `DTS-HD`) não atravessam o cabo HDMI.
4. **Propriedades Voláteis no Reboot**: As propriedades `hal.audio.out.hdmi`, `hal.audio.out` e `hal.audio.primary.hdmi` se perdem ao reiniciar o PC se não forem reaplicadas no `BOOT_COMPLETED`.

### O que o AudioSelector TV faz automaticamente com 1 clique no Controle Remoto (via `su`):
- Lê `/proc/asound/cards`, `/proc/asound/pcm` e `/proc/asound/cardX/eld#*` (nos Kernels **6.1.112, 6.7.10, 6.9.9 e 6.12.30**) para descobrir **exatamente em qual porta HDMI da placa de vídeo sua TV/Soundbar/Receiver está plugada** (`eld_valid=1`, nome do monitor e máximo de canais);
- Concede a si mesmo `WRITE_SECURE_SETTINGS` via `su` (zero necessidade de outro PC com ADB);
- Fixa `hal.audio.primary.hdmi=1`, `hal.audio.out.hdmi=pcmCXDYp` e `hal.audio.out=pcmCXDYp` (contornando o filtro `IntelHDMI` e escolhendo o pino certo da GPU);
- Permite alternar entre **16-bit (`S16_LE`)** para Bitstream IEC61937 e **32-bit (`S32_LE`)** para GPUs SOF/modernas (`hal.audio.out.hdmi.format`);
- Destrava todos os canais digitais `IEC958` com `alsa_amixer` + salva em `alsa_ctl store`;
- Grava `encoded_surround_output=2` e libera todos os 12 formatos (`2.0` até `Dolby Atmos / TrueHD / DTS-HD`) no Android 14 (`API 34`);
- Reinicia apenas o `audioserver` na hora (sem precisar reiniciar o PC) e **reaplica tudo automaticamente a cada boot** via `AlsaHdmiBootReceiver`!

---

## Compatibilidade Exata com seu Sistema

- **Sistema:** Nexus Player 14 Android TV (`LineageOS 21.0-x86_64_tv` — Android 14 / `minSdk = 34`, `targetSdk = 34`)
- **Arquitetura APK:** `x86_64` e `x86` (nativo para seu PC + compatível com Houdini 14.0.0)
- **Kernels suportados:** `6.1.112`, `6.7.10`, `6.9.9`, `6.12.30`
- **Variantes suportadas:** Tanto **`NP_14_ATV_C2`** (`c2.ffmpeg.*` até 8 canais / 192 kHz) quanto **`NP_14_ATV_OMX`** (`OMX.ffmpeg.*` / BRTDTV)

---

## Compilando o APK ou Baixando pelo GitHub Actions

Localmente com JDK 17 + Android SDK 35:

```bash
gradle assembleDebug testDebugUnitTest
```

Ou automaticamente via GitHub Actions (`.github/workflows/ci.yml`), que gera o artefato **`AudioSelectorTV-debug-apk`** pronto para instalar no seu Nexus Player 14.

---

## Simulador Interativo no Navegador

```bash
cd tv-simulator
npm install
npm run dev
```

## Licença

[MIT](LICENSE)
