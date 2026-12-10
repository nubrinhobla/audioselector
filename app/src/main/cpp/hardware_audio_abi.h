/*
 * AudioSelector NP14 — self-contained Android audio HAL ABI (API 2.0).
 *
 * This header re-declares the exact struct layouts exported by
 *   hardware/libhardware/include/hardware/hardware.h
 *   hardware/libhardware/include/hardware/audio.h
 *   system/media/audio/include/system/audio.h
 *   system/media/audio/include/system/audio-hal-enums.h
 *
 * The declarations are kept byte-for-byte compatible with Android 14 (LineageOS 21)
 * so the library can be bind-mounted over /vendor/lib{,64}/hw/audio.primary.x86.so
 * and be loaded by android.hardware.audio.service (HIDL 7.1 wrapper) without
 * linking against libhardware/libcutils (which are not part of the NDK sysroot).
 */
#ifndef AUDIOSELECTOR_NP14_HARDWARE_AUDIO_ABI_H
#define AUDIOSELECTOR_NP14_HARDWARE_AUDIO_ABI_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <time.h>

#ifdef __cplusplus
extern "C" {
#endif

/* ------------------------------------------------------------------ */
/* hardware/libhardware/include/hardware/hardware.h                    */
/* ------------------------------------------------------------------ */

#define MAKE_TAG_CONSTANT(A, B, C, D) (((A) << 24) | ((B) << 16) | ((C) << 8) | (D))
#define HARDWARE_MODULE_TAG MAKE_TAG_CONSTANT('H', 'W', 'M', 'T')
#define HARDWARE_DEVICE_TAG MAKE_TAG_CONSTANT('H', 'W', 'D', 'T')

#define HARDWARE_MAKE_API_VERSION(maj, min) ((((maj) & 0xff) << 8) | ((min) & 0xff))
#define HARDWARE_MODULE_API_VERSION(maj, min) HARDWARE_MAKE_API_VERSION(maj, min)
#define HARDWARE_DEVICE_API_VERSION(maj, min) HARDWARE_MAKE_API_VERSION(maj, min)
#define HARDWARE_HAL_API_VERSION HARDWARE_MAKE_API_VERSION(1, 0)

#define HW_DEVICE_T_API_VERSION 2

struct hw_module_t;
struct hw_module_methods_t;
struct hw_device_t;

typedef struct hw_module_t {
    uint32_t tag;
    uint16_t module_api_version;
    uint16_t hal_api_version;
    const char *id;
    const char *name;
    const char *author;
    struct hw_module_methods_t *methods;
    void *dso;
    uint32_t reserved[32 - 7];
} hw_module_t;

typedef struct hw_module_methods_t {
    int (*open)(const struct hw_module_t *module, const char *id,
                struct hw_device_t **device);
} hw_module_methods_t;

typedef struct hw_device_t {
    uint32_t tag;
    uint32_t version;
    struct hw_module_t *module;
    uint32_t reserved[12];
    int (*close)(struct hw_device_t *device);
} hw_device_t;

#define HAL_MODULE_INFO_SYM HMI
#define HAL_MODULE_INFO_SYM_AS_STR "HMI"

/* ------------------------------------------------------------------ */
/* system/media/audio/include/system/audio-hal-enums.h                 */
/* ------------------------------------------------------------------ */

typedef int32_t audio_io_handle_t;
typedef int32_t audio_patch_handle_t;
typedef int32_t audio_port_handle_t;
typedef uint32_t audio_devices_t;
typedef uint32_t audio_channel_mask_t;
typedef uint32_t audio_format_t;
typedef uint32_t audio_stream_type_t;
typedef uint32_t audio_mode_t;
typedef uint32_t audio_source_t;
typedef uint32_t audio_output_flags_t;
typedef uint32_t audio_input_flags_t;
typedef uint32_t audio_usage_t;
typedef uint32_t audio_encapsulation_mode_t;

/* audio_channel_mask_t bits */
enum {
    AUDIO_CHANNEL_OUT_FRONT_LEFT = 0x1u,
    AUDIO_CHANNEL_OUT_FRONT_RIGHT = 0x2u,
    AUDIO_CHANNEL_OUT_FRONT_CENTER = 0x4u,
    AUDIO_CHANNEL_OUT_LOW_FREQUENCY = 0x8u,
    AUDIO_CHANNEL_OUT_BACK_LEFT = 0x10u,
    AUDIO_CHANNEL_OUT_BACK_RIGHT = 0x20u,
    AUDIO_CHANNEL_OUT_FRONT_LEFT_OF_CENTER = 0x40u,
    AUDIO_CHANNEL_OUT_FRONT_RIGHT_OF_CENTER = 0x80u,
    AUDIO_CHANNEL_OUT_BACK_CENTER = 0x100u,
    AUDIO_CHANNEL_OUT_SIDE_LEFT = 0x200u,
    AUDIO_CHANNEL_OUT_SIDE_RIGHT = 0x400u,
    AUDIO_CHANNEL_OUT_TOP_CENTER = 0x800u,
    AUDIO_CHANNEL_OUT_TOP_FRONT_LEFT = 0x1000u,
    AUDIO_CHANNEL_OUT_TOP_FRONT_CENTER = 0x2000u,
    AUDIO_CHANNEL_OUT_TOP_FRONT_RIGHT = 0x4000u,
    AUDIO_CHANNEL_OUT_TOP_BACK_LEFT = 0x8000u,
    AUDIO_CHANNEL_OUT_TOP_BACK_CENTER = 0x10000u,
    AUDIO_CHANNEL_OUT_TOP_BACK_RIGHT = 0x20000u,
    AUDIO_CHANNEL_OUT_TOP_SIDE_LEFT = 0x40000u,
    AUDIO_CHANNEL_OUT_TOP_SIDE_RIGHT = 0x80000u,
};

enum {
    AUDIO_CHANNEL_OUT_MONO = AUDIO_CHANNEL_OUT_FRONT_LEFT,
    AUDIO_CHANNEL_OUT_STEREO = AUDIO_CHANNEL_OUT_FRONT_LEFT | AUDIO_CHANNEL_OUT_FRONT_RIGHT,
    AUDIO_CHANNEL_OUT_2POINT1 = AUDIO_CHANNEL_OUT_FRONT_LEFT | AUDIO_CHANNEL_OUT_FRONT_RIGHT |
            AUDIO_CHANNEL_OUT_LOW_FREQUENCY,
    AUDIO_CHANNEL_OUT_TRI = AUDIO_CHANNEL_OUT_FRONT_LEFT | AUDIO_CHANNEL_OUT_FRONT_RIGHT |
            AUDIO_CHANNEL_OUT_FRONT_CENTER,
    AUDIO_CHANNEL_OUT_TRI_BACK = AUDIO_CHANNEL_OUT_FRONT_LEFT | AUDIO_CHANNEL_OUT_FRONT_RIGHT |
            AUDIO_CHANNEL_OUT_BACK_CENTER,
    AUDIO_CHANNEL_OUT_3POINT1 = AUDIO_CHANNEL_OUT_FRONT_LEFT | AUDIO_CHANNEL_OUT_FRONT_RIGHT |
            AUDIO_CHANNEL_OUT_FRONT_CENTER | AUDIO_CHANNEL_OUT_LOW_FREQUENCY,
    AUDIO_CHANNEL_OUT_QUAD = AUDIO_CHANNEL_OUT_FRONT_LEFT | AUDIO_CHANNEL_OUT_FRONT_RIGHT |
            AUDIO_CHANNEL_OUT_BACK_LEFT | AUDIO_CHANNEL_OUT_BACK_RIGHT,
    AUDIO_CHANNEL_OUT_QUAD_SIDE = AUDIO_CHANNEL_OUT_FRONT_LEFT | AUDIO_CHANNEL_OUT_FRONT_RIGHT |
            AUDIO_CHANNEL_OUT_SIDE_LEFT | AUDIO_CHANNEL_OUT_SIDE_RIGHT,
    AUDIO_CHANNEL_OUT_SURROUND = AUDIO_CHANNEL_OUT_FRONT_LEFT | AUDIO_CHANNEL_OUT_FRONT_RIGHT |
            AUDIO_CHANNEL_OUT_FRONT_CENTER | AUDIO_CHANNEL_OUT_BACK_CENTER,
    AUDIO_CHANNEL_OUT_5POINT1 = AUDIO_CHANNEL_OUT_FRONT_LEFT | AUDIO_CHANNEL_OUT_FRONT_RIGHT |
            AUDIO_CHANNEL_OUT_FRONT_CENTER | AUDIO_CHANNEL_OUT_LOW_FREQUENCY |
            AUDIO_CHANNEL_OUT_BACK_LEFT | AUDIO_CHANNEL_OUT_BACK_RIGHT,
    AUDIO_CHANNEL_OUT_5POINT1_SIDE = AUDIO_CHANNEL_OUT_FRONT_LEFT | AUDIO_CHANNEL_OUT_FRONT_RIGHT |
            AUDIO_CHANNEL_OUT_FRONT_CENTER | AUDIO_CHANNEL_OUT_LOW_FREQUENCY |
            AUDIO_CHANNEL_OUT_SIDE_LEFT | AUDIO_CHANNEL_OUT_SIDE_RIGHT,
    AUDIO_CHANNEL_OUT_7POINT1 = AUDIO_CHANNEL_OUT_FRONT_LEFT | AUDIO_CHANNEL_OUT_FRONT_RIGHT |
            AUDIO_CHANNEL_OUT_FRONT_CENTER | AUDIO_CHANNEL_OUT_LOW_FREQUENCY |
            AUDIO_CHANNEL_OUT_BACK_LEFT | AUDIO_CHANNEL_OUT_BACK_RIGHT |
            AUDIO_CHANNEL_OUT_SIDE_LEFT | AUDIO_CHANNEL_OUT_SIDE_RIGHT,
    AUDIO_CHANNEL_NONE = 0u,
};

enum {
    AUDIO_CHANNEL_IN_FRONT_LEFT = 0x4u,
    AUDIO_CHANNEL_IN_FRONT_RIGHT = 0x8u,
    AUDIO_CHANNEL_IN_MONO = AUDIO_CHANNEL_IN_FRONT_LEFT,
    AUDIO_CHANNEL_IN_STEREO = AUDIO_CHANNEL_IN_FRONT_LEFT | AUDIO_CHANNEL_IN_FRONT_RIGHT,
};

/* audio_devices_t */
enum {
    AUDIO_DEVICE_NONE = 0x0u,
    AUDIO_DEVICE_OUT_EARPIECE = 0x1u,
    AUDIO_DEVICE_OUT_SPEAKER = 0x2u,
    AUDIO_DEVICE_OUT_WIRED_HEADSET = 0x4u,
    AUDIO_DEVICE_OUT_WIRED_HEADPHONE = 0x8u,
    AUDIO_DEVICE_OUT_BLUETOOTH_SCO = 0x10u,
    AUDIO_DEVICE_OUT_BLUETOOTH_A2DP = 0x80u,
    AUDIO_DEVICE_OUT_HDMI = 0x400u,
    AUDIO_DEVICE_OUT_AUX_DIGITAL = 0x400u,
    AUDIO_DEVICE_OUT_LINE = 0x20000u,
    AUDIO_DEVICE_OUT_HDMI_ARC = 0x40000u,
    AUDIO_DEVICE_OUT_HDMI_EARC = 0x80000u,
    AUDIO_DEVICE_OUT_SPDIF = 0x100000u,
    AUDIO_DEVICE_OUT_USB_DEVICE = 0x4000u,
};

/* audio_format_t */
enum {
    AUDIO_FORMAT_DEFAULT = 0x00000000u,
    AUDIO_FORMAT_PCM_16_BIT = 0x00000001u,
    AUDIO_FORMAT_PCM_8_BIT = 0x00000002u,
    AUDIO_FORMAT_PCM_32_BIT = 0x00000003u,
    AUDIO_FORMAT_PCM_8_24_BIT = 0x00000004u,
    AUDIO_FORMAT_PCM_FLOAT = 0x00000005u,
    AUDIO_FORMAT_PCM_24_BIT_PACKED = 0x00000006u,
    AUDIO_FORMAT_MP3 = 0x01000000u,
    AUDIO_FORMAT_AC3 = 0x09000000u,
    AUDIO_FORMAT_E_AC3 = 0x0a000000u,
    AUDIO_FORMAT_E_AC3_JOC = 0x0a000001u,
    AUDIO_FORMAT_DTS = 0x0b000000u,
    AUDIO_FORMAT_DTS_HD = 0x0c000000u,
    AUDIO_FORMAT_IEC61937 = 0x0d000000u,
    AUDIO_FORMAT_DOLBY_TRUEHD = 0x0e000000u,
    AUDIO_FORMAT_AAC = 0x04000000u,
};

#define AUDIO_FORMAT_MAIN_MASK 0xFF000000u
#define AUDIO_FORMAT_SUB_MASK 0x00FFFFFFu

/* audio_output_flags_t */
enum {
    AUDIO_OUTPUT_FLAG_NONE = 0x0,
    AUDIO_OUTPUT_FLAG_DIRECT = 0x1,
    AUDIO_OUTPUT_FLAG_PRIMARY = 0x2,
    AUDIO_OUTPUT_FLAG_DEEP_BUFFER = 0x4,
    AUDIO_OUTPUT_FLAG_COMPRESS_OFFLOAD = 0x8,
    AUDIO_OUTPUT_FLAG_NON_BLOCKING = 0x10,
    AUDIO_OUTPUT_FLAG_HW_AV_SYNC = 0x40,
    AUDIO_OUTPUT_FLAG_TTS = 0x80,
    AUDIO_OUTPUT_FLAG_RAW = 0x100,
    AUDIO_OUTPUT_FLAG_SYNC = 0x200,
    AUDIO_OUTPUT_FLAG_IEC958_NONAUDIO = 0x400,
    AUDIO_OUTPUT_FLAG_DIRECT_PCM = 0x2000,
    AUDIO_OUTPUT_FLAG_MMAP_NOIRQ = 0x4000,
    AUDIO_OUTPUT_FLAG_VOIP_RX = 0x8000,
    AUDIO_OUTPUT_FLAG_INCALL_MUSIC = 0x10000,
    AUDIO_OUTPUT_FLAG_SPATIALIZER = 0x200000,
};

/* audio_input_flags_t */
enum {
    AUDIO_INPUT_FLAG_NONE = 0x0,
    AUDIO_INPUT_FLAG_DIRECT = 0x8,
    AUDIO_INPUT_FLAG_FAST = 0x4,
    AUDIO_INPUT_FLAG_MMAP_NOIRQ = 0x4000,
};

/* audio_stream_type_t */
enum {
    AUDIO_STREAM_VOICE_CALL = 0,
    AUDIO_STREAM_SYSTEM = 1,
    AUDIO_STREAM_RING = 2,
    AUDIO_STREAM_MUSIC = 3,
    AUDIO_STREAM_ALARM = 4,
    AUDIO_STREAM_NOTIFICATION = 5,
    AUDIO_STREAM_BLUETOOTH_SCO = 6,
    AUDIO_STREAM_SYSTEM_ENFORCED = 7,
    AUDIO_STREAM_DTMF = 8,
    AUDIO_STREAM_TTS = 9,
    AUDIO_STREAM_ACCESSIBILITY = 10,
    AUDIO_STREAM_ASSISTANT = 11,
};

/* audio_mode_t */
enum {
    AUDIO_MODE_NORMAL = 0,
    AUDIO_MODE_RINGTONE = 1,
    AUDIO_MODE_IN_CALL = 2,
    AUDIO_MODE_IN_COMMUNICATION = 3,
};

/* audio_source_t */
enum {
    AUDIO_SOURCE_DEFAULT = 0,
    AUDIO_SOURCE_MIC = 1,
    AUDIO_SOURCE_VOICE_RECOGNITION = 6,
    AUDIO_SOURCE_UNPROCESSED = 9,
};

/* audio_usage_t */
enum {
    AUDIO_USAGE_UNKNOWN = 0,
    AUDIO_USAGE_MEDIA = 1,
};

/* audio_encapsulation_mode_t */
enum {
    AUDIO_ENCAPSULATION_MODE_NONE = 0,
    AUDIO_ENCAPSULATION_MODE_ELEMENTARY_STREAM = 1,
};

/* Audio parameters */
#define AUDIO_PARAMETER_KEY_SAMPLING_RATE "sampling_rate"
#define AUDIO_PARAMETER_KEY_CHANNEL_MASK "channel_mask"
#define AUDIO_PARAMETER_KEY_HW_AV_SYNC "hw_av_sync"
#define AUDIO_PARAMETER_KEY_ROUTING "routing"
#define AUDIO_PARAMETER_KEY_CARD "card"
#define AUDIO_PARAMETER_KEY_DEVICE "device"
#define AUDIO_PARAMETER_KEY_DEVICES "devices"

#define AUDIO_PARAMETER_STREAM_SUP_FORMATS "sup_formats"
#define AUDIO_PARAMETER_STREAM_SUP_CHANNELS "sup_channels"
#define AUDIO_PARAMETER_STREAM_SUP_SAMPLING_RATES "sup_sampling_rates"
#define AUDIO_PARAMETER_STREAM_FRAME_COUNT "frame_count"
#define AUDIO_PARAMETER_STREAM_HW_AV_SYNC "hw_av_sync"

#define AUDIO_HARDWARE_MODULE_ID "audio"
#define AUDIO_HARDWARE_INTERFACE "audio_hw_if"
#define AUDIO_DEVICE_API_VERSION_2_0 HARDWARE_DEVICE_API_VERSION(2, 0)
#define AUDIO_DEVICE_API_VERSION_CURRENT AUDIO_DEVICE_API_VERSION_2_0
#define AUDIO_MODULE_API_VERSION_0_1 HARDWARE_MODULE_API_VERSION(0, 1)

/* ------------------------------------------------------------------ */
/* system/audio.h                                                     */
/* ------------------------------------------------------------------ */

typedef struct {
    uint16_t version;
    uint16_t size;
    uint32_t sample_rate;
    audio_channel_mask_t channel_mask;
    audio_format_t format;
    audio_stream_type_t stream_type;
    uint32_t bit_rate;
    int64_t duration_us;
    bool has_video;
    bool is_streaming;
    uint32_t bit_width;
    uint32_t offload_buffer_size;
    audio_usage_t usage;
    audio_encapsulation_mode_t encapsulation_mode;
    int32_t content_id;
    int32_t sync_id;
} __attribute__((aligned(8))) audio_offload_info_t;

#define AUDIO_MAKE_OFFLOAD_INFO_VERSION(maj, min) ((((maj) & 0xff) << 8) | ((min) & 0xff))
#define AUDIO_OFFLOAD_INFO_VERSION_0_2 AUDIO_MAKE_OFFLOAD_INFO_VERSION(0, 2)
#define AUDIO_OFFLOAD_INFO_VERSION_CURRENT AUDIO_OFFLOAD_INFO_VERSION_0_2

struct __attribute__((aligned(8))) audio_config {
    uint32_t sample_rate;
    audio_channel_mask_t channel_mask;
    audio_format_t format;
    audio_offload_info_t offload_info;
    uint32_t frame_count;
};
typedef struct audio_config audio_config_t;

struct audio_config_base {
    uint32_t sample_rate;
    audio_channel_mask_t channel_mask;
    audio_format_t format;
};
typedef struct audio_config_base audio_config_base_t;

/* Opaque to this HAL — pointers only. */
struct audio_port;
struct audio_port_v7;
struct audio_port_config;
struct audio_patch;
struct audio_microphone_characteristic_t;
struct audio_mmap_buffer_info;
struct audio_mmap_position;
struct audio_playback_rate_t;
struct source_metadata;
struct sink_metadata;
struct source_metadata_v7;
struct sink_metadata_v7;
typedef void *effect_handle_t;

/* ------------------------------------------------------------------ */
/* hardware/audio.h                                                   */
/* ------------------------------------------------------------------ */

typedef enum {
    STREAM_CBK_EVENT_WRITE_READY,
    STREAM_CBK_EVENT_DRAIN_READY,
    STREAM_CBK_EVENT_ERROR,
} stream_callback_event_t;

typedef enum {
    STREAM_EVENT_CBK_TYPE_CODEC_FORMAT_CHANGED,
} stream_event_callback_type_t;

typedef int (*stream_callback_t)(stream_callback_event_t event, void *param, void *cookie);
typedef int (*stream_event_callback_t)(stream_event_callback_type_t event, void *param,
                                       void *cookie);
typedef void (*stream_latency_mode_callback_t)(void *modes, size_t num_modes, void *cookie);

typedef enum {
    AUDIO_DRAIN_ALL,
    AUDIO_DRAIN_EARLY_NOTIFY,
} audio_drain_type_t;

typedef enum {
    AUDIO_DUAL_MONO_MODE_OFF = 0,
} audio_dual_mono_mode_t;

typedef enum {
    AUDIO_LATENCY_MODE_FREE = 0,
    AUDIO_LATENCY_MODE_LOW = 1,
} audio_latency_mode_t;

struct audio_stream {
    uint32_t (*get_sample_rate)(const struct audio_stream *stream);
    int (*set_sample_rate)(struct audio_stream *stream, uint32_t rate);
    size_t (*get_buffer_size)(const struct audio_stream *stream);
    audio_channel_mask_t (*get_channels)(const struct audio_stream *stream);
    audio_format_t (*get_format)(const struct audio_stream *stream);
    int (*set_format)(struct audio_stream *stream, audio_format_t format);
    int (*standby)(struct audio_stream *stream);
    int (*dump)(const struct audio_stream *stream, int fd);
    audio_devices_t (*get_device)(const struct audio_stream *stream);
    int (*set_device)(struct audio_stream *stream, audio_devices_t device);
    int (*set_parameters)(struct audio_stream *stream, const char *kv_pairs);
    char *(*get_parameters)(const struct audio_stream *stream, const char *keys);
    int (*add_audio_effect)(const struct audio_stream *stream, effect_handle_t effect);
    int (*remove_audio_effect)(const struct audio_stream *stream, effect_handle_t effect);
};
typedef struct audio_stream audio_stream_t;

struct audio_stream_out {
    struct audio_stream common;

    uint32_t (*get_latency)(const struct audio_stream_out *stream);
    int (*set_volume)(struct audio_stream_out *stream, float left, float right);
    ssize_t (*write)(struct audio_stream_out *stream, const void *buffer, size_t bytes);
    int (*get_render_position)(const struct audio_stream_out *stream, uint32_t *dsp_frames);
    int (*get_next_write_timestamp)(const struct audio_stream_out *stream, int64_t *timestamp);
    int (*set_callback)(struct audio_stream_out *stream, stream_callback_t callback,
                        void *cookie);
    int (*pause)(struct audio_stream_out *stream);
    int (*resume)(struct audio_stream_out *stream);
    int (*drain)(struct audio_stream_out *stream, audio_drain_type_t type);
    int (*flush)(struct audio_stream_out *stream);
    int (*get_presentation_position)(const struct audio_stream_out *stream, uint64_t *frames,
                                     struct timespec *timestamp);
    int (*start)(const struct audio_stream_out *stream);
    int (*stop)(const struct audio_stream_out *stream);
    int (*create_mmap_buffer)(const struct audio_stream_out *stream, int32_t min_size_frames,
                              struct audio_mmap_buffer_info *info);
    int (*get_mmap_position)(const struct audio_stream_out *stream,
                             struct audio_mmap_position *position);
    void (*update_source_metadata)(struct audio_stream_out *stream,
                                   const struct source_metadata *source_metadata);
    int (*set_event_callback)(struct audio_stream_out *stream, stream_event_callback_t callback,
                              void *cookie);
    void (*update_source_metadata_v7)(struct audio_stream_out *stream,
                                      const struct source_metadata_v7 *source_metadata);
    int (*get_dual_mono_mode)(struct audio_stream_out *stream, audio_dual_mono_mode_t *mode);
    int (*set_dual_mono_mode)(struct audio_stream_out *stream,
                              const audio_dual_mono_mode_t mode);
    int (*get_audio_description_mix_level)(struct audio_stream_out *stream, float *leveldB);
    int (*set_audio_description_mix_level)(struct audio_stream_out *stream, const float leveldB);
    int (*get_playback_rate_parameters)(struct audio_stream_out *stream,
                                        struct audio_playback_rate_t *playbackRate);
    int (*set_playback_rate_parameters)(struct audio_stream_out *stream,
                                        const struct audio_playback_rate_t *playbackRate);
    int (*set_latency_mode)(struct audio_stream_out *stream, audio_latency_mode_t mode);
    int (*get_recommended_latency_modes)(struct audio_stream_out *stream,
                                         audio_latency_mode_t *modes, size_t *num_modes);
    int (*set_latency_mode_callback)(struct audio_stream_out *stream,
                                     stream_latency_mode_callback_t callback, void *cookie);
};
typedef struct audio_stream_out audio_stream_out_t;

struct audio_stream_in {
    struct audio_stream common;

    int (*set_gain)(struct audio_stream_in *stream, float gain);
    ssize_t (*read)(struct audio_stream_in *stream, void *buffer, size_t bytes);
    uint32_t (*get_input_frames_lost)(struct audio_stream_in *stream);
    int (*get_capture_position)(const struct audio_stream_in *stream, int64_t *frames,
                                int64_t *time);
    int (*start)(const struct audio_stream_in *stream);
    int (*stop)(const struct audio_stream_in *stream);
    int (*create_mmap_buffer)(const struct audio_stream_in *stream, int32_t min_size_frames,
                              struct audio_mmap_buffer_info *info);
    int (*get_mmap_position)(const struct audio_stream_in *stream,
                             struct audio_mmap_position *position);
    int (*get_active_microphones)(const struct audio_stream_in *stream,
                                  struct audio_microphone_characteristic_t *mic_array,
                                  size_t *mic_count);
    int (*set_microphone_direction)(const struct audio_stream_in *stream, uint32_t direction);
    int (*set_microphone_field_dimension)(const struct audio_stream_in *stream, float zoom);
    void (*update_sink_metadata)(struct audio_stream_in *stream,
                                 const struct sink_metadata *sink_metadata);
    void (*update_sink_metadata_v7)(struct audio_stream_in *stream,
                                    const struct sink_metadata_v7 *sink_metadata);
};
typedef struct audio_stream_in audio_stream_in_t;

struct audio_hw_device {
    struct hw_device_t common;

    uint32_t (*get_supported_devices)(const struct audio_hw_device *dev);
    int (*init_check)(const struct audio_hw_device *dev);
    int (*set_voice_volume)(struct audio_hw_device *dev, float volume);
    int (*set_master_volume)(struct audio_hw_device *dev, float volume);
    int (*get_master_volume)(struct audio_hw_device *dev, float *volume);
    int (*set_mode)(struct audio_hw_device *dev, audio_mode_t mode);
    int (*set_mic_mute)(struct audio_hw_device *dev, bool state);
    int (*get_mic_mute)(const struct audio_hw_device *dev, bool *state);
    int (*set_parameters)(struct audio_hw_device *dev, const char *kv_pairs);
    char *(*get_parameters)(const struct audio_hw_device *dev, const char *keys);
    size_t (*get_input_buffer_size)(const struct audio_hw_device *dev,
                                    const struct audio_config *config);
    int (*open_output_stream)(struct audio_hw_device *dev, audio_io_handle_t handle,
                              audio_devices_t devices, audio_output_flags_t flags,
                              struct audio_config *config, struct audio_stream_out **stream_out,
                              const char *address);
    void (*close_output_stream)(struct audio_hw_device *dev,
                                struct audio_stream_out *stream_out);
    int (*open_input_stream)(struct audio_hw_device *dev, audio_io_handle_t handle,
                             audio_devices_t devices, struct audio_config *config,
                             struct audio_stream_in **stream_in, audio_input_flags_t flags,
                             const char *address, audio_source_t source);
    void (*close_input_stream)(struct audio_hw_device *dev, struct audio_stream_in *stream_in);
    int (*get_microphones)(const struct audio_hw_device *dev,
                           struct audio_microphone_characteristic_t *mic_array, size_t *mic_count);
    int (*dump)(const struct audio_hw_device *dev, int fd);
    int (*set_master_mute)(struct audio_hw_device *dev, bool mute);
    int (*get_master_mute)(struct audio_hw_device *dev, bool *mute);
    int (*create_audio_patch)(struct audio_hw_device *dev, unsigned int num_sources,
                              const struct audio_port_config *sources, unsigned int num_sinks,
                              const struct audio_port_config *sinks,
                              audio_patch_handle_t *handle);
    int (*release_audio_patch)(struct audio_hw_device *dev, audio_patch_handle_t handle);
    int (*get_audio_port)(struct audio_hw_device *dev, struct audio_port *port);
    int (*set_audio_port_config)(struct audio_hw_device *dev,
                                 const struct audio_port_config *config);
    int (*add_device_effect)(struct audio_hw_device *dev, audio_port_handle_t device,
                             effect_handle_t effect);
    int (*remove_device_effect)(struct audio_hw_device *dev, audio_port_handle_t device,
                                effect_handle_t effect);
    int (*get_audio_port_v7)(struct audio_hw_device *dev, struct audio_port_v7 *port);
    int (*set_device_connected_state_v7)(struct audio_hw_device *dev, struct audio_port_v7 *port,
                                         bool connected);
};
typedef struct audio_hw_device audio_hw_device_t;

struct audio_module {
    struct hw_module_t common;
};

static inline int audio_hw_device_open(const struct hw_module_t *module,
                                       struct audio_hw_device **device)
{
    return module->methods->open(module, AUDIO_HARDWARE_INTERFACE,
                                 (struct hw_device_t **)device);
}

static inline int audio_hw_device_close(struct audio_hw_device *device)
{
    return device->common.close(&device->common);
}

#ifdef __cplusplus
}
#endif

#endif /* AUDIOSELECTOR_NP14_HARDWARE_AUDIO_ABI_H */
