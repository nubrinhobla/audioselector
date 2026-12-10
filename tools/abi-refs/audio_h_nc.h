


#ifndef ANDROID_AUDIO_HAL_INTERFACE_H
#define ANDROID_AUDIO_HAL_INTERFACE_H

#include <stdint.h>
#include <strings.h>
#include <sys/cdefs.h>
#include <sys/types.h>
#include <time.h>

#include <cutils/bitops.h>

#include <hardware/hardware.h>
#include <system/audio.h>
#include <hardware/audio_effect.h>

__BEGIN_DECLS


#define AUDIO_HARDWARE_MODULE_ID "audio"


#define AUDIO_HARDWARE_INTERFACE "audio_hw_if"



#define AUDIO_MODULE_API_VERSION_0_1 HARDWARE_MODULE_API_VERSION(0, 1)
#define AUDIO_MODULE_API_VERSION_CURRENT AUDIO_MODULE_API_VERSION_0_1


#define AUDIO_DEVICE_API_VERSION_0_0 HARDWARE_DEVICE_API_VERSION(0, 0)
#define AUDIO_DEVICE_API_VERSION_1_0 HARDWARE_DEVICE_API_VERSION(1, 0)
#define AUDIO_DEVICE_API_VERSION_2_0 HARDWARE_DEVICE_API_VERSION(2, 0)
#define AUDIO_DEVICE_API_VERSION_3_0 HARDWARE_DEVICE_API_VERSION(3, 0)
#define AUDIO_DEVICE_API_VERSION_3_1 HARDWARE_DEVICE_API_VERSION(3, 1)
#define AUDIO_DEVICE_API_VERSION_3_2 HARDWARE_DEVICE_API_VERSION(3, 2)
#define AUDIO_DEVICE_API_VERSION_CURRENT AUDIO_DEVICE_API_VERSION_3_2

#define AUDIO_DEVICE_API_VERSION_MIN AUDIO_DEVICE_API_VERSION_2_0








#define AUDIO_PARAMETER_KEY_TTY_MODE "tty_mode"
#define AUDIO_PARAMETER_VALUE_TTY_OFF "tty_off"
#define AUDIO_PARAMETER_VALUE_TTY_VCO "tty_vco"
#define AUDIO_PARAMETER_VALUE_TTY_HCO "tty_hco"
#define AUDIO_PARAMETER_VALUE_TTY_FULL "tty_full"


#define AUDIO_PARAMETER_KEY_HAC "HACSetting"
#define AUDIO_PARAMETER_VALUE_HAC_ON "ON"
#define AUDIO_PARAMETER_VALUE_HAC_OFF "OFF"


#define AUDIO_PARAMETER_A2DP_SINK_ADDRESS "a2dp_sink_address"


#define AUDIO_PARAMETER_A2DP_SOURCE_ADDRESS "a2dp_source_address"


#define AUDIO_PARAMETER_KEY_BT_SCO_WB "bt_wbs"


#define AUDIO_PARAMETER_KEY_BT_SCO_HEADSET_NAME "bt_headset_name"


#define AUDIO_PARAMETER_KEY_HFP_ENABLE            "hfp_enable"
#define AUDIO_PARAMETER_KEY_HFP_SET_SAMPLING_RATE "hfp_set_sampling_rate"
#define AUDIO_PARAMETER_KEY_HFP_VOLUME            "hfp_volume"


#define AUDIO_PARAMETER_KEY_ROTATION "rotation"




#define AUDIO_PARAMETER_KEY_AANC "aanc_enabled"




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

    
    char * (*get_parameters)(const struct audio_stream *stream,
                             const char *keys);
    int (*add_audio_effect)(const struct audio_stream *stream,
                             effect_handle_t effect);
    int (*remove_audio_effect)(const struct audio_stream *stream,
                             effect_handle_t effect);
};
typedef struct audio_stream audio_stream_t;


typedef enum {
    STREAM_CBK_EVENT_WRITE_READY, 
    STREAM_CBK_EVENT_DRAIN_READY,  
    STREAM_CBK_EVENT_ERROR, 
} stream_callback_event_t;

typedef enum {
    STREAM_EVENT_CBK_TYPE_CODEC_FORMAT_CHANGED, 
} stream_event_callback_type_t;

typedef int (*stream_callback_t)(stream_callback_event_t event, void *param, void *cookie);

typedef int (*stream_event_callback_t)(stream_event_callback_type_t event,
                                       void *param, void *cookie);


typedef enum {
    AUDIO_DRAIN_ALL,            
    AUDIO_DRAIN_EARLY_NOTIFY    
} audio_drain_type_t;

typedef struct source_metadata {
    size_t track_count;
    
    struct playback_track_metadata* tracks;
} source_metadata_t;

typedef struct sink_metadata {
    size_t track_count;
    
    struct record_track_metadata* tracks;
} sink_metadata_t;


typedef struct source_metadata_v7 {
    size_t track_count;
    
    struct playback_track_metadata_v7* tracks;
} source_metadata_v7_t;


typedef struct sink_metadata_v7 {
    size_t track_count;
    
    struct record_track_metadata_v7* tracks;
} sink_metadata_v7_t;


typedef void (*stream_latency_mode_callback_t)(
        audio_latency_mode_t *modes, size_t num_modes, void *cookie);


struct audio_stream_out {
    
    struct audio_stream common;

    
    uint32_t (*get_latency)(const struct audio_stream_out *stream);

    
    int (*set_volume)(struct audio_stream_out *stream, float left, float right);

    
    ssize_t (*write)(struct audio_stream_out *stream, const void* buffer,
                     size_t bytes);

    
    int (*get_render_position)(const struct audio_stream_out *stream,
                               uint32_t *dsp_frames);

    
    int (*get_next_write_timestamp)(const struct audio_stream_out *stream,
                                    int64_t *timestamp);

    
    int (*set_callback)(struct audio_stream_out *stream,
            stream_callback_t callback, void *cookie);

    
    int (*pause)(struct audio_stream_out* stream);

    
    int (*resume)(struct audio_stream_out* stream);

    
    int (*drain)(struct audio_stream_out* stream, audio_drain_type_t type );

    
   int (*flush)(struct audio_stream_out* stream);

    
    int (*get_presentation_position)(const struct audio_stream_out *stream,
                               uint64_t *frames, struct timespec *timestamp);

    
    int (*start)(const struct audio_stream_out* stream);

    
    int (*stop)(const struct audio_stream_out* stream);

    
    int (*create_mmap_buffer)(const struct audio_stream_out *stream,
                              int32_t min_size_frames,
                              struct audio_mmap_buffer_info *info);

    
    int (*get_mmap_position)(const struct audio_stream_out *stream,
                             struct audio_mmap_position *position);

    
    void (*update_source_metadata)(struct audio_stream_out *stream,
                                   const struct source_metadata* source_metadata);

    
    int (*set_event_callback)(struct audio_stream_out *stream,
                              stream_event_callback_t callback,
                              void *cookie);

    
    void (*update_source_metadata_v7)(struct audio_stream_out *stream,
                                      const struct source_metadata_v7* source_metadata);

    
    int (*get_dual_mono_mode)(struct audio_stream_out *stream, audio_dual_mono_mode_t *mode);

    
    int (*set_dual_mono_mode)(struct audio_stream_out *stream, const audio_dual_mono_mode_t mode);

    
    int (*get_audio_description_mix_level)(struct audio_stream_out *stream, float *leveldB);

    
    int (*set_audio_description_mix_level)(struct audio_stream_out *stream, const float leveldB);

    
    int (*get_playback_rate_parameters)(struct audio_stream_out *stream,
                                        audio_playback_rate_t *playbackRate);

    
    int (*set_playback_rate_parameters)(struct audio_stream_out *stream,
                                        const audio_playback_rate_t *playbackRate);

    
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

    
    ssize_t (*read)(struct audio_stream_in *stream, void* buffer,
                    size_t bytes);

    
    uint32_t (*get_input_frames_lost)(struct audio_stream_in *stream);

    
    int (*get_capture_position)(const struct audio_stream_in *stream,
                                int64_t *frames, int64_t *time);

    
    int (*start)(const struct audio_stream_in* stream);

    
    int (*stop)(const struct audio_stream_in* stream);

    
    int (*create_mmap_buffer)(const struct audio_stream_in *stream,
                              int32_t min_size_frames,
                              struct audio_mmap_buffer_info *info);

    
    int (*get_mmap_position)(const struct audio_stream_in *stream,
                             struct audio_mmap_position *position);

    
    int (*get_active_microphones)(const struct audio_stream_in *stream,
                                  struct audio_microphone_characteristic_t *mic_array,
                                  size_t *mic_count);

    
    int (*set_microphone_direction)(const struct audio_stream_in *stream,
                                    audio_microphone_direction_t direction);

    
    int (*set_microphone_field_dimension)(const struct audio_stream_in *stream,
                                          float zoom);

    
    void (*update_sink_metadata)(struct audio_stream_in *stream,
                                 const struct sink_metadata* sink_metadata);

    
    void (*update_sink_metadata_v7)(struct audio_stream_in *stream,
                                    const struct sink_metadata_v7* sink_metadata);
};
typedef struct audio_stream_in audio_stream_in_t;


__attribute__((__deprecated__))
static inline size_t audio_stream_frame_size(const struct audio_stream *s)
{
    size_t chan_samp_sz;
    audio_format_t format = s->get_format(s);

    if (audio_has_proportional_frames(format)) {
        chan_samp_sz = audio_bytes_per_sample(format);
        return popcount(s->get_channels(s)) * chan_samp_sz;
    }

    return sizeof(int8_t);
}


static inline size_t audio_stream_out_frame_size(const struct audio_stream_out *s)
{
    size_t chan_samp_sz;
    audio_format_t format = s->common.get_format(&s->common);

    if (audio_has_proportional_frames(format)) {
        chan_samp_sz = audio_bytes_per_sample(format);
        return audio_channel_count_from_out_mask(s->common.get_channels(&s->common)) * chan_samp_sz;
    }

    return sizeof(int8_t);
}


static inline size_t audio_stream_in_frame_size(const struct audio_stream_in *s)
{
    size_t chan_samp_sz;
    audio_format_t format = s->common.get_format(&s->common);

    if (audio_has_proportional_frames(format)) {
        chan_samp_sz = audio_bytes_per_sample(format);
        return audio_channel_count_from_in_mask(s->common.get_channels(&s->common)) * chan_samp_sz;
    }

    return sizeof(int8_t);
}




struct audio_module {
    struct hw_module_t common;
};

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

    
    char * (*get_parameters)(const struct audio_hw_device *dev,
                             const char *keys);

    
    size_t (*get_input_buffer_size)(const struct audio_hw_device *dev,
                                    const struct audio_config *config);

    

    int (*open_output_stream)(struct audio_hw_device *dev,
                              audio_io_handle_t handle,
                              audio_devices_t devices,
                              audio_output_flags_t flags,
                              struct audio_config *config,
                              struct audio_stream_out **stream_out,
                              const char *address);

    void (*close_output_stream)(struct audio_hw_device *dev,
                                struct audio_stream_out* stream_out);

    
    int (*open_input_stream)(struct audio_hw_device *dev,
                             audio_io_handle_t handle,
                             audio_devices_t devices,
                             struct audio_config *config,
                             struct audio_stream_in **stream_in,
                             audio_input_flags_t flags,
                             const char *address,
                             audio_source_t source);

    void (*close_input_stream)(struct audio_hw_device *dev,
                               struct audio_stream_in *stream_in);

    
    int (*get_microphones)(const struct audio_hw_device *dev,
                           struct audio_microphone_characteristic_t *mic_array,
                           size_t *mic_count);

    
    int (*dump)(const struct audio_hw_device *dev, int fd);

    
    int (*set_master_mute)(struct audio_hw_device *dev, bool mute);

    
    int (*get_master_mute)(struct audio_hw_device *dev, bool *mute);

    

    
    int (*create_audio_patch)(struct audio_hw_device *dev,
                               unsigned int num_sources,
                               const struct audio_port_config *sources,
                               unsigned int num_sinks,
                               const struct audio_port_config *sinks,
                               audio_patch_handle_t *handle);

    
    int (*release_audio_patch)(struct audio_hw_device *dev,
                               audio_patch_handle_t handle);

    
    int (*get_audio_port)(struct audio_hw_device *dev,
                          struct audio_port *port);

    
    int (*set_audio_port_config)(struct audio_hw_device *dev,
                         const struct audio_port_config *config);

    
    int (*add_device_effect)(struct audio_hw_device *dev,
                        audio_port_handle_t device, effect_handle_t effect);

    
    int (*remove_device_effect)(struct audio_hw_device *dev,
                        audio_port_handle_t device, effect_handle_t effect);

    
    int (*get_audio_port_v7)(struct audio_hw_device *dev,
                             struct audio_port_v7 *port);

    
    int (*set_device_connected_state_v7)(struct audio_hw_device *dev,
                                         struct audio_port_v7 *port,
                                         bool connected);
};
typedef struct audio_hw_device audio_hw_device_t;



static inline int audio_hw_device_open(const struct hw_module_t* module,
                                       struct audio_hw_device** device)
{
    return module->methods->open(module, AUDIO_HARDWARE_INTERFACE,
                                 TO_HW_DEVICE_T_OPEN(device));
}

static inline int audio_hw_device_close(struct audio_hw_device* device)
{
    return device->common.close(&device->common);
}


__END_DECLS

#endif  
