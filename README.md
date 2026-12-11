# AudioSelector TV — Edição Nexus Player 14 (LineageOS 21.0 x86_64)

Aplicativo utilitário de sistema feito sob medida para o **Nexus Player 14 Android TV** (**LineageOS 21.0-x86_64_tv por @hmtheboy154 / BRTDTV**), utilizando **Root (`su`)**, controle direto de nós **ALSA HDMI da Placa de Vídeo (`/dev/snd/pcmC*D*p`)**, **IEC958 Bitstream** e integração com a pilha **FFmpeg 7.1 C2 / OMX** para ativar **todos os formatos de áudio disponíveis na fonte** (`2.0`, `2.1`, `5.1`, `7.1`, `Dolby Digital`, `Dolby Digital Plus`, `Dolby Atmos`, `Dolby TrueHD`, `Dolby MAT`, `DTS` e `DTS-HD MA / DTS:X`).

---

## v4.0.1 — HAL de áudio próprio (é isto que finalmente libera 5.1/7.1 e Bitstream)

Até a v3.0.0 o app só reconfigurava propriedades e a política do Android. O sintoma
continuava o mesmo: o menu de formatos do Android TV e **todos** os apps (Kodi, VLC,
Stremio, Plex, Netflix, YouTube) só enxergavam **2.0 PCM**. A causa raiz está no HAL
de áudio do vendor:

```c
/* android-generic/platform_hardware_libaudio — hal/audio_hw.c (stock) */
static uint32_t out_get_channels(const struct audio_stream *stream)
{
    return AUDIO_CHANNEL_OUT_STEREO;   /* sempre 2 canais, ignorando o ELD/EDID */
}
```

Com isso o `AudioPolicyManager` monta um único perfil de saída de 2 canais e o
`AudioFlinger` faz downmix de tudo antes de chegar ao `snd_pcm`.

A v4.0.0 instala um HAL C próprio (`libaudio_hal_np14.so`, ~2.100 linhas em
`app/src/main/cpp/`) que implementa `audio_hw_device` + `audio_stream_out` para o
HIDL 7.1 do LineageOS 21:

- **`get_channels_mask()` real** (2.0 → 7.1, mapeado para o `hdmi_chmap.c` do kernel:
  `5.1 = FL,FR,RL,RR,FC,LFE`, `7.1 = FL,FR,RBL,RBR,FC,LFE,RSL,RSR`);
- **mixing estéreo/multicanal por software** (converte qualquer `channel_mask` do
  Android para o layout suportado pelo receptor, com `-1` = canal descartado);
- **passthrough IEC61937** em `DIRECT`: devolve `-EINVAL` para AC-3/E-AC-3/DTS/HBR de
  propósito, para o `AudioFlinger` cair no caminho `SpdifStreamOut` (PCM 16-bit estéreo
  com `AUDIO_OUTPUT_FLAG_IEC958_NONAUDIO` e taxa ×1/×4) — é esse caminho que embrulha
  o bitstream corretamente; aceitar o formato cru quebra o `openDirectOutput`;
- **IEC958 programado antes do `PREPARE`** (`Playback Default` + `Playback Switch`),
  exigido pelo `patch_atihdmi` do kernel para ligar o bit non-PCM;
- **política `audio_policy_configuration` 7.0 própria**: `HDMI Out` em
  `<attachedDevices>`/`<defaultOutputDevice>`, mixPorts `primary output` (PRIMARY),
  `direct_pcm` (DIRECT_PCM) e `hdmi_bitstream` (DIRECT), `encodedFormats`
  `AC3 E_AC3 E_AC3_JOC DTS DTS_HD DTS_HD_MA IEC61937` e `<surroundSound>` inline.
  (TrueHD/`DOLBY_TRUEHD` fica fora: o `SPDIFEncoder` do Android 14 não tem packer MAT.)

### Como o HAL é instalado se o `/vendor` é EROFS

O `BoardConfig.mk` do `device/generic/x86_64_tv` usa `USE_EROFS := 1`, portanto nada é
escrito em `/vendor`. O `HalOverlayInstaller` executa, via `su` (ou pela Ponte ADB
local `127.0.0.1:5555`):

1. copia as duas ABIs (`libaudio_hal_np14.so` x86 **e** x86_64 — o serviço
   `vendor.audio-hal` é `prefer32`) e o XML da política para `/data/vendor/audio`;
   a ABI x86 é extraída do próprio APK, porque o `PackageManager` só extrai a primária;
2. guarda uma cópia do HAL/política originais (`stock.*`) — só na primeira vez;
3. aplica `chmod 0644`, `chown root:root` e o contexto SELinux
   (`u:object_r:vendor_hal_file:s0` / `u:object_r:vendor_configs_file:s0`);
4. faz `mount -o bind` sobre `/vendor/lib{,64}/hw/audio.primary.x86.so` e
   `/vendor/etc/audio_policy_configuration.xml` (com `nsenter -t 1 -m` quando o bind
   não aparece no namespace do `init`);
5. `setprop ctl.restart vendor.audio-hal` e confirma a assinatura
   `AudioSelector NP14` no `dumpsys media.audio_flinger` (6 tentativas × 2 s);
6. **rollback automático**: se o HAL não carregar, desmonta tudo, religa o HAL original
   e devolve `NP14_RESTORED_OK` — o aparelho nunca fica sem áudio.

O bind-mount some a cada boot (é estado de kernel), então o `AlsaHdmiBootReceiver`
reaplica o overlay no `BOOT_COMPLETED` quando `hal_overlay_installed = true`.

### Validando o resultado

No próprio app, o cartão **“0. HAL v4 Próprio”** mostra o estágio
(`Não instalado` → `Bibliotecas copiadas` → `Bind-mount aplicado` → `HAL v4 carregado`),
os bind-mounts lidos de `/proc/self/mounts`, o contexto SELinux e os formatos que o
`AudioFlinger` passou a reportar. Pelo ADB:

```bash
adb shell dumpsys media.audio_flinger | grep -A8 "AudioSelector NP14"
adb shell dumpsys media.audio_policy  | grep -E "direct_pcm|hdmi_bitstream|HDMI Out"
```

### Se o cartão continuar em "HAL estéreo original / 2.0"

A v4.0.1 corrige a verificação (a v4.0.0 achava que o HAL não tinha carregado porque o
`AudioFlinger` só dumpa *streams* — a assinatura agora sai no `out_dump`). Se ainda
aparecer o HAL original, o cartão mostra **por quê**:

| Mensagem | Causa | O que fazer |
| --- | --- | --- |
| "SEM ROOT/ADB ATIVO" | o app não tem `su` nem a ponte ADB | Opções do Desenvolvedor → Depuração por rede (5555) ou Acesso Root |
| "O shell disponível não é root (uid 0)" | a ponte ADB conectou, mas `adb root` foi recusado | usar Magisk/KernelSU, ou build userdebug com `adb root` |
| "Falha ao montar o HAL v4 em /vendor" | `mount -o bind` recusado (SELinux/EROFS) | ver o log do app (linha do erro) |
| "audioserver não subiu" | política XML rejeitada | o app faz **rollback automático**; o áudio original volta |
| "Bind-mount aplicado, mas o AudioFlinger não confirmou" | HAL carregou mas o dump não trouxe a assinatura | reinicie o aparelho; o boot reaplica o overlay |

O log completo de cada tentativa fica em
`/sdcard/Android/data/br.com.audioselector.tv/files/hal_v4_ultimo_log.txt`
(e dentro do app, abaixo dos botões). Verificação manual por ADB:

```bash
adb shell "grep -c audio.primary /proc/1/mounts"                       # 3 = os três bind-mounts
adb shell dumpsys media.audio_flinger | grep -E "AudioSelector NP14|NP14 stream"
adb shell dumpsys media.audio_policy  | grep -E "direct_pcm|hdmi_bitstream"
adb shell getprop init.svc.audioserver                                 # running
```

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
# Requer NDK 27.2.12479018 + CMake 3.22.1 (o CI instala via sdkmanager)
gradle assembleDebug assembleRelease testDebugUnitTest
```

O HAL em C pode ser validado sem NDK, apenas com `gcc`:

```bash
tools/check-hal-syntax.sh              # gcc -fsyntax-only usando os shims de tools/abi-refs
python3 tools/check-hal-overlay-templates.py   # valida as templates de shell do instalador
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
