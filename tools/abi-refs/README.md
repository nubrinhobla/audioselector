# ABI refs — HAL de áudio do Nexus Player 14 (Android 14 / LineageOS 21)

Cópias **somente para referência de ABI** usadas pelo HAL proprietário em
`app/src/main/cpp/`. Nada daqui é compilado no APK: os arquivos existem para
que `tools/check-hal-syntax.sh` consiga validar `audio_hal_np14.c` num host sem
Android NDK (o sandbox do CI local só tem `gcc`).

| Arquivo | Origem | Licença |
| --- | --- | --- |
| `asound.h` | `LineageOS/android_bionic@lineage-21.0` `libc/kernel/uapi/sound/asound.h` | Apache-2.0 |
| `hardware.h` | `LineageOS/android_hardware_libhardware@lineage-21.0` `include/hardware/hardware.h` | Apache-2.0 |
| `enums.h` | `LineageOS/android_hardware_interfaces@lineage-21.0` `media/audio/common/7.0/types.h` (enumerações) | Apache-2.0 |
| `audio_h_nc.h` | `LineageOS/android_hardware_libhardware@lineage-21.0` `include/hardware/audio.h` | Apache-2.0 |
| `sys_audio_nc.h` | `LineageOS/android_system_media@lineage-21.0` `include/system/audio.h` | Apache-2.0 |
| `policy70.xsd` | `LineageOS/android_hardware_interfaces@lineage-21.0` `media/audio/7.0/default/audio_policy_configuration.xsd` | Apache-2.0 |
| `shim/android/log.h`, `shim/sys/system_properties.h` | declarações mínimas escritas para este projeto | Apache-2.0 |

Fatos de ABI confirmados nestes arquivos e usados pelo HAL v4:

- `struct audio_config` é `__attribute__((aligned(8)))` com
  `sample_rate`, `channel_mask`, `format`, `offload_info`, `frame_count`.
- `SNDRV_PCM_IOCTL_HW_PARAMS = _IOWR('A', 0x11, snd_pcm_hw_params)`,
  `WRITEI_FRAMES = _IOW('A', 0x50, snd_xferi)`, `RESUME = _IO('A', 0x47)`.
- IEC958 (`IFACE_MIXER=2`, `ELEM_TYPE_IEC958=5`) precisa do `SNDRV_CTL_IOCTL_ELEM_WRITE`
  (`'U' 0x12`) para o `patch_atihdmi` habilitar o bit non-PCM no `pcm_prepare`.
- `AUDIO_CHANNEL_IN_FRONT_LEFT = 0x4`, `AUDIO_CHANNEL_IN_FRONT_RIGHT = 0x8`.
