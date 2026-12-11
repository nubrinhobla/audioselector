/*
 * AudioSelector NP14 — 8-channel LPCM + IEC61937 bitstream audio HAL.
 *
 * Drop-in replacement for /vendor/lib{,64}/hw/audio.primary.x86.so on
 * LineageOS 21 / Android 14 x86_64 TV builds (Nexus Player 14).
 *
 * Why this HAL exists: the stock Android-x86 audio HAL (platform_hardware_libaudio
 * hal/audio_hw.c) is hard-wired to stereo —
 *     static audio_channel_mask_t out_get_channels(...) { return AUDIO_CHANNEL_OUT_STEREO; }
 * — so AudioPolicyManager can never advertise or route 5.1/7.1 or AC3/E-AC3/DTS
 * passthrough. This HAL implements, on the AMD/Intel/NVIDIA HDA HDMI PCM
 * (pcmC<card>D<dev>p):
 *
 *   1. A stereo mixer output (AUDIO_OUTPUT_FLAG_PRIMARY) for system sounds.
 *   2. A direct PCM output up to 7.1 (AUDIO_OUTPUT_FLAG_DIRECT) with the
 *      Android -> ALSA (sound/hda/hdmi_chmap.c) channel reordering.
 *   3. An IEC61937 bitstream output (AUDIO_OUTPUT_FLAG_IEC958_NONAUDIO, 2ch
 *      and 8ch HBR at up to 192 kHz) with the "IEC958 Playback Default"
 *      channel-status bytes programmed for non-audio before PREPARE.
 *
 * The HDA HDMI PCM exposes a single playback substream, so the HAL arbitrates
 * ownership of the PCM between outputs: a direct/bitstream stream closes the
 * mixer's descriptor (making it "dormant") and the mixer transparently
 * re-opens it when the direct stream goes away.
 */
#define LOG_TAG "AudioSelectorNP14"

#include <android/log.h>

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <sys/system_properties.h>
#include <sys/types.h>
#include <time.h>
#include <unistd.h>

#include "alsa_uapi_np14.h"
#include "hardware_audio_abi.h"

#pragma GCC diagnostic ignored "-Wdeprecated-declarations"

#define ALOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define ALOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define ALOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define ALOGV(...) __android_log_print(ANDROID_LOG_VERBOSE, LOG_TAG, __VA_ARGS__)

#define NP14_MAX_CHANNELS 8
#define NP14_MAX_PERIOD_FRAMES 4096
#define NP14_DEFAULT_PERIOD_FRAMES 1024
#define NP14_DEFAULT_PERIODS 4
#define NP14_MAX_NODE_LEN 32

/* Property keys understood by this HAL (all also used by the stock HAL). */
#define PROP_HDMI_PCM "hal.audio.out.hdmi"
#define PROP_HDMI_CARD "persist.audio.hdmi.card"
#define PROP_HDMI_CARD_NUM "persist.audio.hdmi.card_num"
#define PROP_HDMI_DEVICE "persist.audio.hdmi.device"
#define PROP_HDMI_EXPLICIT "persist.audioselector.hdmi.pcm"

struct np14_pcm {
    int fd;
    unsigned rate;
    unsigned channels;
    unsigned bits;
    snd_pcm_uframes_t period_frames;
    snd_pcm_uframes_t buffer_frames;
    bool nonaudio;
};

struct np14_stream_out;

struct np14_adev {
    struct audio_hw_device device;
    pthread_mutex_t lock;

    /* Resolved HDMI routing. */
    int card;
    int pcm_device;
    char node[NP14_MAX_NODE_LEN];
    bool hdmi_present;

    /* Single-substream arbitration. */
    struct np14_stream_out *pcm_owner;

    bool mic_mute;
    bool master_mute;
    float master_volume;
    audio_mode_t mode;

    /* Diagnostics. */
    unsigned open_count;
    unsigned underruns;
    char last_error[160];
};

struct np14_stream_out {
    struct audio_stream_out stream;
    struct np14_adev *adev;

    audio_io_handle_t handle;
    audio_devices_t device_type;
    audio_output_flags_t flags;
    bool is_direct;
    bool is_nonaudio;

    uint32_t sample_rate;
    audio_channel_mask_t channel_mask;
    audio_format_t format;

    unsigned in_channels;
    unsigned out_channels;
    int8_t map[NP14_MAX_CHANNELS]; /* ALSA channel -> Android channel (-1 = silence) */
    bool identity_map;

    struct np14_pcm pcm;
    bool standby;

    float left_gain;
    float right_gain;

    uint64_t frames_written;
    int64_t bytes_written;
    bool paused;

    void *scratch;
    size_t scratch_size;
    size_t scratch_capacity;

    stream_callback_t callback;
    void *callback_cookie;
};

/* ------------------------------------------------------------------ */
/* Small helpers                                                       */
/* ------------------------------------------------------------------ */

static int np14_prop_int(const char *key, int fallback)
{
    char value[PROP_VALUE_MAX];
    int len = __system_property_get(key, value);
    if (len <= 0) return fallback;
    char *end = NULL;
    long parsed = strtol(value, &end, 10);
    if (end == value) return fallback;
    return (int)parsed;
}

static bool np14_prop_get(const char *key, char *out, size_t out_len)
{
    if (out_len == 0) return false;
    int len = __system_property_get(key, out);
    if (len <= 0) {
        out[0] = '\0';
        return false;
    }
    return true;
}

static void np14_set_error(struct np14_adev *adev, const char *fmt, ...)
{
    va_list args;
    va_start(args, fmt);
    vsnprintf(adev->last_error, sizeof(adev->last_error), fmt, args);
    va_end(args);
}

static unsigned np14_popcount(uint32_t value)
{
    unsigned count = 0;
    while (value) {
        value &= value - 1;
        count++;
    }
    return count;
}

static void np14_timespec_now(struct timespec *ts)
{
    clock_gettime(CLOCK_MONOTONIC, ts);
}

static int64_t np14_ns_between(const struct timespec *start, const struct timespec *end)
{
    return (int64_t)(end->tv_sec - start->tv_sec) * 1000000000LL +
           (int64_t)(end->tv_nsec - start->tv_nsec);
}

/* ------------------------------------------------------------------ */
/* HDMI PCM discovery                                                  */
/* ------------------------------------------------------------------ */

static bool np14_parse_pcm_node(const char *node, int *card, int *device)
{
    if (node == NULL) return false;
    int c = -1, d = -1;
    char suffix = 0;
    if (sscanf(node, "pcmC%dD%d%c", &c, &d, &suffix) != 3) return false;
    if (suffix != 'p' || c < 0 || d < 0) return false;
    if (card) *card = c;
    if (device) *device = d;
    return true;
}

/* Reads /proc/asound/card<C>/eld#<dev>.<x> and reports monitor connectivity. */
static bool np14_eld_connected(int card, int device)
{
    char dir_path[64];
    snprintf(dir_path, sizeof(dir_path), "/proc/asound/card%d", card);

    DIR *dir = opendir(dir_path);
    if (dir == NULL) return false;

    char prefix[24];
    snprintf(prefix, sizeof(prefix), "eld#%d.", device);
    size_t prefix_len = strlen(prefix);

    bool connected = false;
    struct dirent *entry;
    while ((entry = readdir(dir)) != NULL) {
        if (strncmp(entry->d_name, prefix, prefix_len) != 0) continue;

        char path[160];
        snprintf(path, sizeof(path), "%s/%s", dir_path, entry->d_name);
        FILE *file = fopen(path, "re");
        if (file == NULL) continue;

        bool monitor = false, valid = false;
        char line[256];
        while (fgets(line, sizeof(line), file) != NULL) {
            if (strstr(line, "monitor_present") != NULL && strstr(line, "1") != NULL) {
                monitor = true;
            } else if (strstr(line, "eld_valid") != NULL && strstr(line, "1") != NULL) {
                valid = true;
            }
        }
        fclose(file);

        if (monitor && valid) {
            connected = true;
            break;
        }
        if (monitor && !connected) {
            /* monitor_present without a valid ELD still means a sink is wired. */
            connected = true;
        }
    }
    closedir(dir);
    return connected;
}

struct np14_pcm_candidate {
    int card;
    int device;
    bool hdmi;
    bool connected;
};

/*
 * Scans /proc/asound/pcm for playback nodes. Lines look like:
 *   01-03: HDMI 0 : HDMI 0 : playback 1 : capture 1
 *   00-00: ALC269 Analog : ALC269 Analog : playback 1
 */
static int np14_scan_playback_nodes(struct np14_pcm_candidate *out, int max)
{
    FILE *file = fopen("/proc/asound/pcm", "re");
    if (file == NULL) return 0;

    int count = 0;
    char line[256];
    while (count < max && fgets(line, sizeof(line), file) != NULL) {
        if (strstr(line, "playback") == NULL) continue;

        int card = -1, device = -1;
        if (sscanf(line, "%d-%d:", &card, &device) != 2) continue;
        if (card < 0 || device < 0) continue;

        bool hdmi = strstr(line, "HDMI") != NULL || strstr(line, "hdmi") != NULL ||
                    strstr(line, "DisplayPort") != NULL || strstr(line, "DP") != NULL;

        out[count].card = card;
        out[count].device = device;
        out[count].hdmi = hdmi;
        out[count].connected = hdmi && np14_eld_connected(card, device);
        count++;
    }
    fclose(file);
    return count;
}

/*
 * Resolves the HDMI PCM to drive. Priority:
 *   1. persist.audioselector.hdmi.pcm / hal.audio.out.hdmi / persist.audio.hdmi.*
 *   2. first HDMI node with an ELD (monitor really connected)
 *   3. first HDMI node found in /proc/asound/pcm
 *   4. first playback node (analog fallback so audio is never lost)
 */
static bool np14_resolve_output(struct np14_adev *adev)
{
    char prop_node[NP14_MAX_NODE_LEN];
    int card = -1, device = -1;

    if (np14_prop_get(PROP_HDMI_EXPLICIT, prop_node, sizeof(prop_node)) &&
        np14_parse_pcm_node(prop_node, &card, &device)) {
        adev->card = card;
        adev->pcm_device = device;
        snprintf(adev->node, sizeof(adev->node), "pcmC%dD%dp", card, device);
        adev->hdmi_present = np14_eld_connected(card, device);
        return true;
    }

    if (np14_prop_get(PROP_HDMI_PCM, prop_node, sizeof(prop_node)) &&
        np14_parse_pcm_node(prop_node, &card, &device)) {
        adev->card = card;
        adev->pcm_device = device;
        snprintf(adev->node, sizeof(adev->node), "pcmC%dD%dp", card, device);
        adev->hdmi_present = np14_eld_connected(card, device);
        return true;
    }

    int prop_device = np14_prop_int(PROP_HDMI_DEVICE, -1);
    if (prop_device >= 0) {
        int prop_card = np14_prop_int(PROP_HDMI_CARD_NUM, -1);
        if (prop_card < 0) {
            char card_id[PROP_VALUE_MAX];
            if (np14_prop_get(PROP_HDMI_CARD, card_id, sizeof(card_id)) && card_id[0] != '\0') {
                /* "HDMI" / "Generic" style identifiers: fall back to the scan. */
                prop_card = -1;
            }
        }
        if (prop_card >= 0) {
            adev->card = prop_card;
            adev->pcm_device = prop_device;
            snprintf(adev->node, sizeof(adev->node), "pcmC%dD%dp", prop_card, prop_device);
            adev->hdmi_present = np14_eld_connected(prop_card, prop_device);
            return true;
        }
    }

    struct np14_pcm_candidate nodes[32];
    int count = np14_scan_playback_nodes(nodes, 32);

    for (int i = 0; i < count; i++) {
        if (nodes[i].hdmi && nodes[i].connected) {
            adev->card = nodes[i].card;
            adev->pcm_device = nodes[i].device;
            adev->hdmi_present = true;
            snprintf(adev->node, sizeof(adev->node), "pcmC%dD%dp", nodes[i].card, nodes[i].device);
            return true;
        }
    }
    for (int i = 0; i < count; i++) {
        if (nodes[i].hdmi) {
            adev->card = nodes[i].card;
            adev->pcm_device = nodes[i].device;
            adev->hdmi_present = false;
            snprintf(adev->node, sizeof(adev->node), "pcmC%dD%dp", nodes[i].card, nodes[i].device);
            return true;
        }
    }
    if (count > 0) {
        adev->card = nodes[0].card;
        adev->pcm_device = nodes[0].device;
        adev->hdmi_present = false;
        snprintf(adev->node, sizeof(adev->node), "pcmC%dD%dp", nodes[0].card, nodes[0].device);
        return true;
    }

    adev->card = 0;
    adev->pcm_device = 0;
    snprintf(adev->node, sizeof(adev->node), "pcmC0D0p");
    adev->hdmi_present = false;
    return false;
}

/* ------------------------------------------------------------------ */
/* ALSA control (IEC958 channel status)                                */
/* ------------------------------------------------------------------ */

static int np14_ctl_ioctl(int fd, unsigned long request, void *arg)
{
    int ret;
    do {
        ret = ioctl(fd, request, arg);
    } while (ret < 0 && errno == EINTR);
    return ret;
}

/* Finds the first control element whose name matches, preferring `index`. */
static bool np14_ctl_find(int fd, const char *name, unsigned preferred_index, unsigned *numid)
{
    struct snd_ctl_elem_list list;
    memset(&list, 0, sizeof(list));
    list.space = 0;
    list.pids = NULL;
    if (np14_ctl_ioctl(fd, SNDRV_CTL_IOCTL_ELEM_LIST, &list) < 0) return false;
    if (list.count == 0) return false;
    if (list.count > 4096) list.count = 4096;

    struct snd_ctl_elem_id *ids = calloc(list.count, sizeof(struct snd_ctl_elem_id));
    if (ids == NULL) return false;

    memset(&list, 0, sizeof(list));
    list.offset = 0;
    list.space = list.count;
    list.used = list.count;
    list.pids = ids;
    bool ok = true;
    if (np14_ctl_ioctl(fd, SNDRV_CTL_IOCTL_ELEM_LIST, &list) < 0) ok = false;

    bool found = false;
    if (ok) {
        for (unsigned i = 0; i < list.used && !found; i++) {
            if (ids[i].iface != SNDRV_CTL_ELEM_IFACE_MIXER) continue;
            if (strncmp((const char *)ids[i].name, name, SNDRV_CTL_ELEM_ID_NAME_MAXLEN) != 0) {
                continue;
            }
            if (ids[i].index != preferred_index) continue;
            *numid = ids[i].numid;
            found = true;
        }
        for (unsigned i = 0; i < list.used && !found; i++) {
            if (ids[i].iface != SNDRV_CTL_ELEM_IFACE_MIXER) continue;
            if (strncmp((const char *)ids[i].name, name, SNDRV_CTL_ELEM_ID_NAME_MAXLEN) != 0) {
                continue;
            }
            *numid = ids[i].numid;
            found = true;
        }
    }

    free(ids);
    return found;
}

static uint32_t np14_rate_to_fs(unsigned rate)
{
    switch (rate) {
        case 32000: return IEC958_AES3_CON_FS_32000;
        case 44100: return IEC958_AES3_CON_FS_44100;
        case 48000: return IEC958_AES3_CON_FS_48000;
        case 88200: return IEC958_AES3_CON_FS_88200;
        case 96000: return IEC958_AES3_CON_FS_96000;
        case 176400: return IEC958_AES3_CON_FS_176400;
        case 192000: return IEC958_AES3_CON_FS_192000;
        default: return IEC958_AES3_CON_FS_48000;
    }
}

/*
 * Programs the S/PDIF channel-status bits of the HDMI converter that backs
 * `device`. Must happen before SNDRV_PCM_IOCTL_PREPARE because the AMD
 * (patch_atihdmi) and Intel HDMI drivers latch IEC958_AES0_NONAUDIO at
 * prepare time to build the Audio InfoFrame (non-PCM, 8ch HBR 192 kHz).
 */
static void np14_program_iec958(struct np14_adev *adev, bool nonaudio, unsigned rate)
{
    char path[64];
    snprintf(path, sizeof(path), "/dev/snd/controlC%d", adev->card);

    int fd = open(path, O_RDWR | O_CLOEXEC);
    if (fd < 0) {
        ALOGW("cannot open %s: %s", path, strerror(errno));
        return;
    }

    unsigned index = (unsigned)adev->pcm_device;

    /* 1. Unmute the S/PDIF output of this converter. */
    unsigned numid = 0;
    if (np14_ctl_find(fd, "IEC958 Playback Switch", index, &numid) ||
        np14_ctl_find(fd, "IEC958 Playback Switch", 0, &numid)) {
        struct snd_ctl_elem_value value;
        memset(&value, 0, sizeof(value));
        value.id.numid = numid;
        value.id.iface = SNDRV_CTL_ELEM_IFACE_MIXER;
        value.value.integer.value[0] = 1;
        if (np14_ctl_ioctl(fd, SNDRV_CTL_IOCTL_ELEM_WRITE, &value) < 0) {
            ALOGW("IEC958 Playback Switch write failed: %s", strerror(errno));
        }
    }

    /* 2. Make every status bit writable (kernel keeps status_mask). */
    if (np14_ctl_find(fd, "IEC958 Playback Mask", index, &numid) ||
        np14_ctl_find(fd, "IEC958 Playback Mask", 0, &numid)) {
        struct snd_ctl_elem_value value;
        memset(&value, 0, sizeof(value));
        value.id.numid = numid;
        value.id.iface = SNDRV_CTL_ELEM_IFACE_MIXER;
        memset(value.value.iec958.status, 0xff, AES_IEC958_STATUS_SIZE);
        np14_ctl_ioctl(fd, SNDRV_CTL_IOCTL_ELEM_WRITE, &value);
    }

    /* 3. Consumer, copyright-not-asserted, LPCM (0x04) or non-audio (0x06). */
    if (np14_ctl_find(fd, "IEC958 Playback Default", index, &numid) ||
        np14_ctl_find(fd, "IEC958 Playback Default", 0, &numid)) {
        struct snd_ctl_elem_value value;
        memset(&value, 0, sizeof(value));
        value.id.numid = numid;
        value.id.iface = SNDRV_CTL_ELEM_IFACE_MIXER;

        unsigned char *status = value.value.iec958.status;
        status[0] = nonaudio ? (IEC958_AES0_CON_NOT_COPYRIGHT | IEC958_AES0_NONAUDIO)
                             : IEC958_AES0_CON_NOT_COPYRIGHT;
        status[1] = 0x82;
        status[2] = 0x00;
        status[3] = np14_rate_to_fs(rate);

        if (np14_ctl_ioctl(fd, SNDRV_CTL_IOCTL_ELEM_WRITE, &value) < 0) {
            ALOGW("IEC958 Playback Default write failed: %s", strerror(errno));
        } else {
            ALOGI("IEC958 status card=%d dev=%d nonaudio=%d rate=%u", adev->card, adev->pcm_device,
                  nonaudio ? 1 : 0, rate);
        }
    }

    close(fd);
}

/* ------------------------------------------------------------------ */
/* PCM open / close / write                                            */
/* ------------------------------------------------------------------ */

static void np14_pcm_close(struct np14_pcm *pcm)
{
    if (pcm->fd >= 0) {
        close(pcm->fd);
        pcm->fd = -1;
    }
    pcm->rate = 0;
    pcm->channels = 0;
    pcm->period_frames = 0;
    pcm->buffer_frames = 0;
    pcm->nonaudio = false;
}

static void np14_hw_params_init(struct snd_pcm_hw_params *params)
{
    memset(params, 0, sizeof(*params));
    params->masks[SNDRV_PCM_HW_PARAM_ACCESS].bits[0] = 1u << SNDRV_PCM_ACCESS_RW_INTERLEAVED;
    params->masks[SNDRV_PCM_HW_PARAM_FORMAT].bits[0] = 1u << SNDRV_PCM_FORMAT_S16_LE;
    params->masks[SNDRV_PCM_HW_PARAM_SUBFORMAT].bits[0] = 1u << SNDRV_PCM_SUBFORMAT_STD;

    struct snd_interval *intervals = params->intervals;
    for (unsigned i = 0; i < 12; i++) {
        intervals[i].min = 0;
        intervals[i].max = UINT32_MAX;
    }
}

static void np14_set_interval(struct snd_pcm_hw_params *params, int index, unsigned value)
{
    int slot = index - SNDRV_PCM_HW_PARAM_FIRST_INTERVAL;
    params->intervals[slot].min = value;
    params->intervals[slot].max = value;
    params->intervals[slot].integer = 1;
}

static unsigned np14_get_interval(const struct snd_pcm_hw_params *params, int index)
{
    int slot = index - SNDRV_PCM_HW_PARAM_FIRST_INTERVAL;
    return params->intervals[slot].max ? params->intervals[slot].max
                                       : params->intervals[slot].min;
}

static int np14_pcm_open(struct np14_pcm *pcm, const char *node, unsigned rate,
                         unsigned channels, bool nonaudio)
{
    char path[64];
    snprintf(path, sizeof(path), "/dev/snd/%s", node);

    int fd = open(path, O_RDWR | O_CLOEXEC | O_NONBLOCK);
    if (fd < 0) return -errno;

    int version = SNDRV_PCM_VERSION;
    if (np14_ctl_ioctl(fd, SNDRV_PCM_IOCTL_PVERSION, &version) < 0) {
        ALOGW("%s: PVERSION failed: %s", path, strerror(errno));
    }

    struct snd_pcm_hw_params params;
    np14_hw_params_init(&params);

    /* Pin the exact format; the driver fills the chosen period/buffer back in. */
    np14_set_interval(&params, SNDRV_PCM_HW_PARAM_SAMPLE_BITS, 16);
    np14_set_interval(&params, SNDRV_PCM_HW_PARAM_CHANNELS, channels);
    np14_set_interval(&params, SNDRV_PCM_HW_PARAM_RATE, rate);
    np14_set_interval(&params, SNDRV_PCM_HW_PARAM_PERIOD_SIZE, NP14_DEFAULT_PERIOD_FRAMES);
    np14_set_interval(&params, SNDRV_PCM_HW_PARAM_PERIODS, NP14_DEFAULT_PERIODS);

    if (np14_ctl_ioctl(fd, SNDRV_PCM_IOCTL_HW_PARAMS, &params) < 0) {
        int error = errno;
        ALOGW("%s: hw_params %u Hz %u ch failed: %s", path, rate, channels, strerror(error));
        close(fd);
        return -error;
    }

    snd_pcm_uframes_t period_frames = np14_get_interval(&params, SNDRV_PCM_HW_PARAM_PERIOD_SIZE);
    snd_pcm_uframes_t buffer_frames = np14_get_interval(&params, SNDRV_PCM_HW_PARAM_BUFFER_SIZE);
    if (buffer_frames == 0) {
        buffer_frames = period_frames * NP14_DEFAULT_PERIODS;
    }
    if (period_frames == 0) {
        period_frames = buffer_frames / NP14_DEFAULT_PERIODS;
    }

    struct snd_pcm_sw_params sw;
    memset(&sw, 0, sizeof(sw));
    sw.tstamp_mode = SNDRV_PCM_TSTAMP_NONE;
    sw.period_step = 1;
    sw.avail_min = period_frames ? period_frames : 1;
    sw.start_threshold = buffer_frames ? buffer_frames : 1;
    sw.stop_threshold = buffer_frames ? buffer_frames : 1;
    sw.silence_threshold = 0;
    sw.silence_size = 0;
    if (np14_ctl_ioctl(fd, SNDRV_PCM_IOCTL_SW_PARAMS, &sw) < 0) {
        ALOGV("%s: sw_params failed: %s (continuing)", path, strerror(errno));
    }

    (void)np14_ctl_ioctl(fd, SNDRV_PCM_IOCTL_PREPARE, NULL);

    int flags = fcntl(fd, F_GETFL, 0);
    if (flags >= 0) {
        /* Blocking writes: the kernel paces us against the DMA pointer. */
        fcntl(fd, F_SETFL, flags & ~O_NONBLOCK);
    }

    pcm->fd = fd;
    pcm->rate = rate;
    pcm->channels = channels;
    pcm->bits = 16;
    pcm->period_frames = period_frames;
    pcm->buffer_frames = buffer_frames;
    pcm->nonaudio = nonaudio;

    ALOGI("%s opened: %u Hz, %u ch, S16_LE, period=%lu, buffer=%lu, nonaudio=%d", path, rate,
          channels, (unsigned long)period_frames, (unsigned long)buffer_frames, nonaudio ? 1 : 0);
    return 0;
}

static size_t np14_frame_bytes(const struct np14_pcm *pcm)
{
    return (size_t)pcm->channels * (size_t)(pcm->bits / 8);
}

static ssize_t np14_pcm_write(struct np14_pcm *pcm, const void *buffer, size_t bytes)
{
    if (pcm->fd < 0) return -ENODEV;

    size_t frame_bytes = np14_frame_bytes(pcm);
    if (frame_bytes == 0) return -EINVAL;

    size_t frames = bytes / frame_bytes;
    const uint8_t *cursor = (const uint8_t *)buffer;
    size_t remaining = frames;
    int retries = 0;

    while (remaining > 0) {
        struct snd_xferi xfer;
        memset(&xfer, 0, sizeof(xfer));
        xfer.buf = (void *)cursor;
        xfer.frames = remaining;

        if (np14_ctl_ioctl(pcm->fd, SNDRV_PCM_IOCTL_WRITEI_FRAMES, &xfer) < 0) {
            int error = errno;
            if (error == EPIPE) { /* underrun: restart the stream */
                (void)np14_ctl_ioctl(pcm->fd, SNDRV_PCM_IOCTL_PREPARE, NULL);
                if (++retries > 8) return -EPIPE;
                continue;
            }
            if (error == ESTRPIPE) {
                (void)np14_ctl_ioctl(pcm->fd, SNDRV_PCM_IOCTL_RESUME, NULL);
                if (++retries > 8) return -EPIPE;
                continue;
            }
            if (error == EAGAIN) {
                struct timespec delay = {0, 2000000};
                nanosleep(&delay, NULL);
                if (++retries > 200) return -EAGAIN;
                continue;
            }
            return -error;
        }

        snd_pcm_sframes_t written = xfer.result;
        if (written <= 0) {
            if (++retries > 8) return -EIO;
            continue;
        }
        remaining -= (size_t)written;
        cursor += (size_t)written * frame_bytes;
    }

    return (ssize_t)bytes;
}

/* ------------------------------------------------------------------ */
/* PCM ownership arbitration                                           */
/* ------------------------------------------------------------------ */

static void np14_release_owner_locked(struct np14_adev *adev, struct np14_stream_out *stream)
{
    if (adev->pcm_owner == stream) {
        adev->pcm_owner = NULL;
    }
}

/*
 * Must be called with adev->lock held. Guarantees that `stream` owns the PCM
 * after a successful return, closing the previous owner's descriptor when a
 * direct/bitstream stream needs the (single) HDMI substream.
 */
static int np14_acquire_pcm_locked(struct np14_adev *adev, struct np14_stream_out *stream)
{
    if (adev->pcm_owner == stream && stream->pcm.fd >= 0 &&
        stream->pcm.rate == stream->sample_rate &&
        stream->pcm.channels == stream->out_channels &&
        stream->pcm.nonaudio == stream->is_nonaudio) {
        return 0;
    }

    if (adev->pcm_owner != NULL && adev->pcm_owner != stream) {
        struct np14_stream_out *owner = adev->pcm_owner;
        if (!stream->is_direct && owner->is_direct) {
            /* Mixer keeps running silently while a direct stream owns the PCM. */
            return -EBUSY;
        }
        ALOGI("preempting %s output for %s output", owner->is_direct ? "direct" : "mixer",
              stream->is_direct ? "direct" : "mixer");
        np14_pcm_close(&owner->pcm);
        owner->standby = true;
        adev->pcm_owner = NULL;
    }

    if (stream->pcm.fd >= 0) {
        np14_pcm_close(&stream->pcm);
    }

    if (stream->adev->node[0] == '\0') {
        np14_resolve_output(adev);
    }

    /* Non-audio (IEC61937) must be latched on the converter before PREPARE. */
    np14_program_iec958(adev, stream->is_nonaudio, stream->sample_rate);

    int status = np14_pcm_open(&stream->pcm, adev->node, stream->sample_rate,
                               stream->out_channels, stream->is_nonaudio);
    if (status < 0) {
        np14_set_error(adev, "open %s failed: %s", adev->node, strerror(-status));
        /*
         * The mixer path is allowed to degrade to 48 kHz stereo so the TV never
         * ends up completely silent on an unusual sink/EDID.
         */
        if (!stream->is_direct && (stream->sample_rate != 48000 || stream->out_channels != 2)) {
            np14_program_iec958(adev, false, 48000);
            if (np14_pcm_open(&stream->pcm, adev->node, 48000, 2, false) == 0) {
                stream->sample_rate = 48000;
                stream->out_channels = 2;
                stream->identity_map = (stream->in_channels == 2) &&
                                       (stream->map[0] == 0) && (stream->map[1] == 1);
                adev->pcm_owner = stream;
                stream->standby = false;
                return 0;
            }
        }
        return status;
    }

    adev->pcm_owner = stream;
    stream->standby = false;
    adev->open_count++;
    return 0;
}

/* ------------------------------------------------------------------ */
/* Format conversion + channel mapping                                 */
/* ------------------------------------------------------------------ */

static unsigned np14_channels_from_mask(audio_channel_mask_t mask)
{
    unsigned count = np14_popcount(mask);
    if (count == 0) return 2;
    if (count > NP14_MAX_CHANNELS) return NP14_MAX_CHANNELS;
    return count;
}

/* Fills `map` (ALSA slot -> Android slot, -1 = silence) and returns ALSA channels. */
static unsigned np14_build_map(audio_channel_mask_t mask, unsigned in_channels, int8_t *map)
{
    for (unsigned i = 0; i < NP14_MAX_CHANNELS; i++) map[i] = -1;

    if (mask == AUDIO_CHANNEL_OUT_5POINT1 || mask == AUDIO_CHANNEL_OUT_5POINT1_SIDE) {
        /* Android: FL FR FC LFE BL/BR  ->  ALSA surround51: FL FR RL RR FC LFE */
        static const int8_t kMap[6] = {0, 1, 4, 5, 2, 3};
        memcpy(map, kMap, sizeof(kMap));
        return 6;
    }
    if (mask == AUDIO_CHANNEL_OUT_7POINT1) {
        /* Android: FL FR FC LFE BL BR SL SR -> ALSA surround71 */
        static const int8_t kMap[8] = {0, 1, 4, 5, 2, 3, 6, 7};
        memcpy(map, kMap, sizeof(kMap));
        return 8;
    }
    if (mask == AUDIO_CHANNEL_OUT_QUAD) {
        static const int8_t kMap[4] = {0, 1, 2, 3};       /* FL FR BL BR */
        memcpy(map, kMap, sizeof(kMap));
        return 4;
    }
    if (mask == AUDIO_CHANNEL_OUT_QUAD_SIDE) {
        static const int8_t kMap[4] = {0, 1, 2, 3};       /* FL FR SL SR */
        memcpy(map, kMap, sizeof(kMap));
        return 4;
    }
    if (mask == AUDIO_CHANNEL_OUT_2POINT1) {
        /* FL FR LFE -> open 5.1 (HDA HDMI refuses odd channel counts) */
        map[0] = 0;
        map[1] = 1;
        map[5] = 2;
        return 6;
    }
    if (mask == AUDIO_CHANNEL_OUT_TRI || mask == AUDIO_CHANNEL_OUT_TRI_BACK ||
        mask == AUDIO_CHANNEL_OUT_3POINT1) {
        if (mask == AUDIO_CHANNEL_OUT_3POINT1) {
            map[0] = 0;
            map[1] = 1;
            map[4] = 2;
            map[5] = 3;
        } else {
            map[0] = 0;
            map[1] = 1;
            map[4] = 2;
        }
        return 6;
    }
    if (in_channels == 1 || mask == AUDIO_CHANNEL_OUT_MONO) {
        map[0] = 0;
        map[1] = 0;
        return 2;
    }
    if (in_channels == 5) {
        /* FL FR BL BR FC (AUDIO_CHANNEL_OUT_PENTA) */
        static const int8_t kMap[6] = {0, 1, 2, 3, 4, -1};
        memcpy(map, kMap, sizeof(kMap));
        return 6;
    }
    if (in_channels == 7) {
        /* FL FR FC LFE BL BR BC -> 7.1 with BC duplicated onto the sides */
        static const int8_t kMap[8] = {0, 1, 4, 5, 2, 3, 6, 6};
        memcpy(map, kMap, sizeof(kMap));
        return 8;
    }

    /* 2 channels (and any unexpected mask): straight FL/FR. */
    map[0] = 0;
    map[1] = 1;
    return (in_channels >= 2) ? 2 : 2;
}

static bool np14_map_is_identity(const int8_t *map, unsigned channels)
{
    for (unsigned i = 0; i < channels; i++) {
        if (map[i] != (int8_t)i) return false;
    }
    return true;
}

static int np14_scratch_reserve(struct np14_stream_out *stream, size_t bytes)
{
    if (stream->scratch_capacity >= bytes) return 0;
    void *buffer = realloc(stream->scratch, bytes);
    if (buffer == NULL) return -ENOMEM;
    stream->scratch = buffer;
    stream->scratch_capacity = bytes;
    return 0;
}

/*
 * Converts arbitrary Android PCM (16/24/32-bit packed, 8_24, float) to the
 * interleaved S16_LE layout the HDMI converter expects, applying gain and the
 * Android -> ALSA channel order at the same time.
 */
static int np14_convert(struct np14_stream_out *stream, const void *src, size_t frames,
                        void **out_buffer)
{
    const unsigned in_channels = stream->in_channels;
    const unsigned out_channels = stream->out_channels;
    const size_t out_frame_bytes = (size_t)out_channels * sizeof(int16_t);
    const size_t needed = frames * out_frame_bytes;

    if (np14_scratch_reserve(stream, needed) < 0) return -ENOMEM;

    int16_t *dst = (int16_t *)stream->scratch;
    const uint8_t *in = (const uint8_t *)src;
    const bool apply_gain = (stream->left_gain != 1.0f || stream->right_gain != 1.0f);

    for (size_t frame = 0; frame < frames; frame++) {
        int16_t *out_frame = dst + frame * out_channels;

        for (unsigned slot = 0; slot < out_channels; slot++) {
            int8_t source = stream->map[slot];
            if (source < 0 || (unsigned)source >= in_channels) {
                out_frame[slot] = 0;
                continue;
            }

            const uint8_t *sample = in + (frame * in_channels + (unsigned)source) *
                                                (stream->format == AUDIO_FORMAT_PCM_16_BIT ? 2 :
                                                 stream->format == AUDIO_FORMAT_PCM_32_BIT ||
                                                         stream->format == AUDIO_FORMAT_PCM_FLOAT ? 4 :
                                                 stream->format == AUDIO_FORMAT_PCM_24_BIT_PACKED ? 3 : 4);

            float value;
            switch (stream->format) {
                case AUDIO_FORMAT_PCM_16_BIT:
                    value = (float)(*(const int16_t *)sample) / 32768.0f;
                    break;
                case AUDIO_FORMAT_PCM_24_BIT_PACKED: {
                    int32_t v = (int32_t)((uint32_t)sample[0] << 8 | (uint32_t)sample[1] << 16 |
                                          (uint32_t)sample[2] << 24) >> 8;
                    value = (float)v / 8388608.0f;
                    break;
                }
                case AUDIO_FORMAT_PCM_32_BIT:
                    value = (float)(*(const int32_t *)sample) / 2147483648.0f;
                    break;
                case AUDIO_FORMAT_PCM_8_24_BIT:
                    value = (float)(*(const int32_t *)sample) / 8388608.0f;
                    break;
                case AUDIO_FORMAT_PCM_FLOAT:
                    value = *(const float *)sample;
                    break;
                default:
                    value = 0.0f;
                    break;
            }

            if (apply_gain) {
                value *= (source == 0) ? stream->left_gain : stream->right_gain;
            }

            if (value > 1.0f) value = 1.0f;
            if (value < -1.0f) value = -1.0f;
            out_frame[slot] = (int16_t)(value * 32767.0f);
        }
    }

    *out_buffer = stream->scratch;
    stream->scratch_size = needed;
    return 0;
}

/* ------------------------------------------------------------------ */
/* audio_stream_out implementation                                     */
/* ------------------------------------------------------------------ */

static uint32_t out_get_sample_rate(const struct audio_stream *stream)
{
    const struct np14_stream_out *out = (const struct np14_stream_out *)stream;
    return out->sample_rate;
}

static int out_set_sample_rate(struct audio_stream *stream, uint32_t rate)
{
    struct np14_stream_out *out = (struct np14_stream_out *)stream;
    if (rate == 0) return -EINVAL;
    out->sample_rate = rate;
    return 0;
}

static size_t out_get_buffer_size(const struct audio_stream *stream)
{
    const struct np14_stream_out *out = (const struct np14_stream_out *)stream;
    unsigned period = out->pcm.period_frames ? (unsigned)out->pcm.period_frames
                                             : NP14_DEFAULT_PERIOD_FRAMES;
    unsigned frame_bytes = (out->out_channels ? out->out_channels : 2) * 2;
    return (size_t)period * NP14_DEFAULT_PERIODS * (size_t)frame_bytes;
}

static audio_channel_mask_t out_get_channels(const struct audio_stream *stream)
{
    const struct np14_stream_out *out = (const struct np14_stream_out *)stream;
    return out->channel_mask;
}

static audio_format_t out_get_format(const struct audio_stream *stream)
{
    const struct np14_stream_out *out = (const struct np14_stream_out *)stream;
    return out->format;
}

static int out_set_format(struct audio_stream *stream, audio_format_t format)
{
    struct np14_stream_out *out = (struct np14_stream_out *)stream;
    out->format = format;
    return 0;
}

static int out_standby(struct audio_stream *stream)
{
    struct np14_stream_out *out = (struct np14_stream_out *)stream;
    struct np14_adev *adev = out->adev;

    pthread_mutex_lock(&adev->lock);
    if (out->pcm.fd >= 0) {
        (void)np14_ctl_ioctl(out->pcm.fd, SNDRV_PCM_IOCTL_DROP, NULL);
        np14_pcm_close(&out->pcm);
    }
    np14_release_owner_locked(adev, out);
    out->standby = true;
    out->paused = false;
    pthread_mutex_unlock(&adev->lock);
    return 0;
}

static int out_dump(const struct audio_stream *stream, int fd)
{
    const struct np14_stream_out *out = (const struct np14_stream_out *)stream;
    /* AudioFlinger só dumpa STREAMS (out_dump), não o audio_hw_device: esta linha é
     * a assinatura que o instalador do APK procura em `dumpsys media.audio_flinger`
     * para confirmar que o HAL v4 (e não o estéreo do vendor) está carregado. */
    dprintf(fd, "AudioSelector NP14 HAL (8ch LPCM + IEC61937)\n");
    dprintf(fd,
            "  NP14 stream: node=%s rate=%u in_channels=%u out_channels=%u format=%#x "
            "direct=%d nonaudio=%d frames=%llu\n",
            out->adev->node, out->sample_rate, out->in_channels, out->out_channels, out->format,
            out->is_direct ? 1 : 0, out->is_nonaudio ? 1 : 0,
            (unsigned long long)out->frames_written);
    return 0;
}

static audio_devices_t out_get_device(const struct audio_stream *stream)
{
    const struct np14_stream_out *out = (const struct np14_stream_out *)stream;
    return out->device_type;
}

static int out_set_device(struct audio_stream *stream, audio_devices_t device)
{
    struct np14_stream_out *out = (struct np14_stream_out *)stream;
    out->device_type = device;
    return 0;
}

static char *out_get_parameters(const struct audio_stream *stream, const char *keys)
{
    const struct np14_stream_out *out = (const struct np14_stream_out *)stream;
    char buffer[512];
    buffer[0] = '\0';

    if (keys == NULL) return strdup("");

    if (strstr(keys, AUDIO_PARAMETER_STREAM_SUP_CHANNELS) != NULL) {
        /* LPCM path advertises everything the HDMI converter accepts. */
        snprintf(buffer, sizeof(buffer),
                 "%s=AUDIO_CHANNEL_OUT_STEREO|AUDIO_CHANNEL_OUT_2POINT1|"
                 "AUDIO_CHANNEL_OUT_QUAD|AUDIO_CHANNEL_OUT_QUAD_SIDE|"
                 "AUDIO_CHANNEL_OUT_5POINT1|AUDIO_CHANNEL_OUT_5POINT1_SIDE|"
                 "AUDIO_CHANNEL_OUT_7POINT1",
                 AUDIO_PARAMETER_STREAM_SUP_CHANNELS);
    } else if (strstr(keys, AUDIO_PARAMETER_STREAM_SUP_FORMATS) != NULL) {
        if (out->is_nonaudio) {
            snprintf(buffer, sizeof(buffer),
                     "%s=AUDIO_FORMAT_IEC61937|AUDIO_FORMAT_AC3|AUDIO_FORMAT_E_AC3|"
                     "AUDIO_FORMAT_DTS|AUDIO_FORMAT_DTS_HD",
                     AUDIO_PARAMETER_STREAM_SUP_FORMATS);
        } else {
            snprintf(buffer, sizeof(buffer),
                     "%s=AUDIO_FORMAT_PCM_16_BIT|AUDIO_FORMAT_PCM_24_BIT_PACKED|"
                     "AUDIO_FORMAT_PCM_32_BIT|AUDIO_FORMAT_PCM_8_24_BIT|AUDIO_FORMAT_PCM_FLOAT",
                     AUDIO_PARAMETER_STREAM_SUP_FORMATS);
        }
    } else if (strstr(keys, AUDIO_PARAMETER_STREAM_SUP_SAMPLING_RATES) != NULL) {
        snprintf(buffer, sizeof(buffer), "%s=32000|44100|48000|88200|96000|176400|192000",
                 AUDIO_PARAMETER_STREAM_SUP_SAMPLING_RATES);
    } else if (strstr(keys, AUDIO_PARAMETER_STREAM_FRAME_COUNT) != NULL) {
        snprintf(buffer, sizeof(buffer), "%s=%lu", AUDIO_PARAMETER_STREAM_FRAME_COUNT,
                 (unsigned long)(out->pcm.buffer_frames ? out->pcm.buffer_frames
                                                        : NP14_DEFAULT_PERIOD_FRAMES));
    } else if (strstr(keys, AUDIO_PARAMETER_STREAM_HW_AV_SYNC) != NULL) {
        snprintf(buffer, sizeof(buffer), "%s=%s", AUDIO_PARAMETER_STREAM_HW_AV_SYNC,
                 (out->flags & AUDIO_OUTPUT_FLAG_HW_AV_SYNC) ? "AUDIO_HW_AV_SYNC_ON"
                                                             : "AUDIO_HW_AV_SYNC_OFF");
    }

    return strdup(buffer);
}

static int out_set_parameters(struct audio_stream *stream, const char *kv_pairs)
{
    struct np14_stream_out *out = (struct np14_stream_out *)stream;
    struct np14_adev *adev = out->adev;

    if (kv_pairs == NULL) return 0;

    if (strstr(kv_pairs, AUDIO_PARAMETER_KEY_ROUTING) != NULL ||
        strstr(kv_pairs, AUDIO_PARAMETER_KEY_CARD) != NULL ||
        strstr(kv_pairs, AUDIO_PARAMETER_KEY_DEVICE) != NULL ||
        strstr(kv_pairs, "hdmi_pcm") != NULL) {
        pthread_mutex_lock(&adev->lock);
        np14_resolve_output(adev);
        pthread_mutex_unlock(&adev->lock);
    }

    return 0;
}

static int out_add_audio_effect(const struct audio_stream *stream, effect_handle_t effect)
{
    (void)stream;
    (void)effect;
    return 0;
}

static int out_remove_audio_effect(const struct audio_stream *stream, effect_handle_t effect)
{
    (void)stream;
    (void)effect;
    return 0;
}

static uint32_t out_get_latency(const struct audio_stream_out *stream)
{
    const struct np14_stream_out *out = (const struct np14_stream_out *)stream;
    unsigned buffer_frames = out->pcm.buffer_frames ? (unsigned)out->pcm.buffer_frames
                                                    : NP14_DEFAULT_PERIOD_FRAMES * NP14_DEFAULT_PERIODS;
    if (out->sample_rate == 0) return 0;
    return (uint32_t)((uint64_t)buffer_frames * 1000 / out->sample_rate);
}

static int out_set_volume(struct audio_stream_out *stream, float left, float right)
{
    struct np14_stream_out *out = (struct np14_stream_out *)stream;
    out->left_gain = left;
    out->right_gain = right;
    return 0;
}

static ssize_t out_write(struct audio_stream_out *stream, const void *buffer, size_t bytes)
{
    struct np14_stream_out *out = (struct np14_stream_out *)stream;
    struct np14_adev *adev = out->adev;

    if (buffer == NULL) return -EINVAL;

    size_t in_frame_bytes;
    switch (out->format) {
        case AUDIO_FORMAT_PCM_16_BIT: in_frame_bytes = 2; break;
        case AUDIO_FORMAT_PCM_24_BIT_PACKED: in_frame_bytes = 3; break;
        case AUDIO_FORMAT_PCM_32_BIT:
        case AUDIO_FORMAT_PCM_8_24_BIT:
        case AUDIO_FORMAT_PCM_FLOAT: in_frame_bytes = 4; break;
        default: in_frame_bytes = 0; break;
    }
    if (in_frame_bytes == 0) {
        /* Raw compressed formats never reach this stream (SpdifStreamOut wraps them). */
        out->frames_written += bytes / (out->in_channels * 2);
        return (ssize_t)bytes;
    }

    in_frame_bytes *= out->in_channels;
    if (in_frame_bytes == 0) return -EINVAL;
    size_t frames = bytes / in_frame_bytes;
    if (frames == 0) return 0;

    pthread_mutex_lock(&adev->lock);

    if (out->paused) {
        pthread_mutex_unlock(&adev->lock);
        return (ssize_t)bytes;
    }

    int status = np14_acquire_pcm_locked(adev, out);
    if (status == -EBUSY) {
        /* A bitstream/direct stream owns the converter: swallow system audio. */
        pthread_mutex_unlock(&adev->lock);
        if (out->sample_rate > 0) {
            struct timespec delay;
            uint64_t nanos = (uint64_t)frames * 1000000000ULL / out->sample_rate;
            delay.tv_sec = (time_t)(nanos / 1000000000ULL);
            delay.tv_nsec = (long)(nanos % 1000000000ULL);
            if (delay.tv_sec > 0 || delay.tv_nsec > 1000000) {
                delay.tv_sec = 0;
                delay.tv_nsec = 500000; /* never stall the mixer thread */
            }
            nanosleep(&delay, NULL);
        }
        out->frames_written += frames;
        return (ssize_t)bytes;
    }
    if (status < 0) {
        pthread_mutex_unlock(&adev->lock);
        return status;
    }

    void *payload = (void *)buffer;
    if (!out->identity_map || out->format != AUDIO_FORMAT_PCM_16_BIT ||
        out->left_gain != 1.0f || out->right_gain != 1.0f) {
        if (np14_convert(out, buffer, frames, &payload) < 0) {
            pthread_mutex_unlock(&adev->lock);
            return -ENOMEM;
        }
    }

    ssize_t written = np14_pcm_write(&out->pcm, payload, frames * out->out_channels * 2);
    if (written < 0) {
        adev->underruns++;
        np14_set_error(adev, "write %s failed: %s", adev->node, strerror((int)-written));
        np14_pcm_close(&out->pcm);
        np14_release_owner_locked(adev, out);
        pthread_mutex_unlock(&adev->lock);
        return written;
    }

    out->frames_written += frames;
    out->bytes_written += (int64_t)bytes;

    if (out->callback != NULL) {
        out->callback(STREAM_CBK_EVENT_WRITE_READY, NULL, out->callback_cookie);
    }

    pthread_mutex_unlock(&adev->lock);
    return (ssize_t)bytes;
}

static int out_get_render_position(const struct audio_stream_out *stream, uint32_t *dsp_frames)
{
    const struct np14_stream_out *out = (const struct np14_stream_out *)stream;
    if (dsp_frames == NULL) return -EINVAL;
    *dsp_frames = (uint32_t)out->frames_written;
    return 0;
}

static int out_get_presentation_position(const struct audio_stream_out *stream, uint64_t *frames,
                                         struct timespec *timestamp)
{
    const struct np14_stream_out *out = (const struct np14_stream_out *)stream;
    if (frames == NULL || timestamp == NULL) return -EINVAL;

    uint64_t played = out->frames_written;
    if (out->pcm.fd >= 0) {
        snd_pcm_sframes_t delay = 0;
        if (np14_ctl_ioctl(out->pcm.fd, SNDRV_PCM_IOCTL_DELAY, &delay) >= 0 && delay >= 0) {
            uint64_t pending = (uint64_t)delay;
            played = (played > pending) ? played - pending : 0;
        }
    }
    *frames = played;
    np14_timespec_now(timestamp);
    return 0;
}

static int out_get_next_write_timestamp(const struct audio_stream_out *stream, int64_t *timestamp)
{
    (void)stream;
    if (timestamp == NULL) return -EINVAL;
    *timestamp = 0;
    return -EINVAL;
}

static int out_set_callback(struct audio_stream_out *stream, stream_callback_t callback,
                            void *cookie)
{
    struct np14_stream_out *out = (struct np14_stream_out *)stream;
    out->callback = callback;
    out->callback_cookie = cookie;
    return 0;
}

static int out_pause(struct audio_stream_out *stream)
{
    struct np14_stream_out *out = (struct np14_stream_out *)stream;
    struct np14_adev *adev = out->adev;
    pthread_mutex_lock(&adev->lock);
    out->paused = true;
    if (out->pcm.fd >= 0) {
        (void)np14_ctl_ioctl(out->pcm.fd, SNDRV_PCM_IOCTL_PAUSE, (void *)1);
    }
    pthread_mutex_unlock(&adev->lock);
    return 0;
}

static int out_resume(struct audio_stream_out *stream)
{
    struct np14_stream_out *out = (struct np14_stream_out *)stream;
    struct np14_adev *adev = out->adev;
    pthread_mutex_lock(&adev->lock);
    out->paused = false;
    if (out->pcm.fd >= 0) {
        (void)np14_ctl_ioctl(out->pcm.fd, SNDRV_PCM_IOCTL_PAUSE, (void *)0);
    }
    pthread_mutex_unlock(&adev->lock);
    return 0;
}

static int out_drain(struct audio_stream_out *stream, audio_drain_type_t type)
{
    struct np14_stream_out *out = (struct np14_stream_out *)stream;
    struct np14_adev *adev = out->adev;
    pthread_mutex_lock(&adev->lock);
    if (out->pcm.fd >= 0) {
        (void)np14_ctl_ioctl(out->pcm.fd, SNDRV_PCM_IOCTL_DRAIN, NULL);
    }
    pthread_mutex_unlock(&adev->lock);
    if (type == AUDIO_DRAIN_EARLY_NOTIFY && out->callback != NULL) {
        out->callback(STREAM_CBK_EVENT_DRAIN_READY, NULL, out->callback_cookie);
    }
    return 0;
}

static int out_flush(struct audio_stream_out *stream)
{
    struct np14_stream_out *out = (struct np14_stream_out *)stream;
    struct np14_adev *adev = out->adev;
    pthread_mutex_lock(&adev->lock);
    if (out->pcm.fd >= 0) {
        (void)np14_ctl_ioctl(out->pcm.fd, SNDRV_PCM_IOCTL_DROP, NULL);
        (void)np14_ctl_ioctl(out->pcm.fd, SNDRV_PCM_IOCTL_PREPARE, NULL);
    }
    out->frames_written = 0;
    pthread_mutex_unlock(&adev->lock);
    return 0;
}

static int out_start(const struct audio_stream_out *stream)
{
    (void)stream;
    return 0;
}

static int out_stop(const struct audio_stream_out *stream)
{
    (void)stream;
    return 0;
}

static int out_create_mmap_buffer(const struct audio_stream_out *stream, int32_t min_size_frames,
                                  struct audio_mmap_buffer_info *info)
{
    (void)stream;
    (void)min_size_frames;
    (void)info;
    return -ENOSYS;
}

static int out_get_mmap_position(const struct audio_stream_out *stream,
                                 struct audio_mmap_position *position)
{
    (void)stream;
    (void)position;
    return -ENOSYS;
}

static void out_update_source_metadata(struct audio_stream_out *stream,
                                       const struct source_metadata *metadata)
{
    (void)stream;
    (void)metadata;
}

static int out_set_event_callback(struct audio_stream_out *stream, stream_event_callback_t callback,
                                  void *cookie)
{
    (void)stream;
    (void)callback;
    (void)cookie;
    return 0;
}

static void out_update_source_metadata_v7(struct audio_stream_out *stream,
                                          const struct source_metadata_v7 *metadata)
{
    (void)stream;
    (void)metadata;
}

static int out_get_dual_mono_mode(struct audio_stream_out *stream, audio_dual_mono_mode_t *mode)
{
    (void)stream;
    if (mode) *mode = AUDIO_DUAL_MONO_MODE_OFF;
    return 0;
}

static int out_set_dual_mono_mode(struct audio_stream_out *stream,
                                  const audio_dual_mono_mode_t mode)
{
    (void)stream;
    (void)mode;
    return 0;
}

static int out_get_audio_description_mix_level(struct audio_stream_out *stream, float *leveldB)
{
    (void)stream;
    if (leveldB) *leveldB = 0.0f;
    return 0;
}

static int out_set_audio_description_mix_level(struct audio_stream_out *stream, const float leveldB)
{
    (void)stream;
    (void)leveldB;
    return 0;
}

static int out_get_playback_rate_parameters(struct audio_stream_out *stream,
                                            struct audio_playback_rate_t *playbackRate)
{
    (void)stream;
    (void)playbackRate;
    return -ENOSYS;
}

static int out_set_playback_rate_parameters(struct audio_stream_out *stream,
                                            const struct audio_playback_rate_t *playbackRate)
{
    (void)stream;
    (void)playbackRate;
    return -ENOSYS;
}

static int out_set_latency_mode(struct audio_stream_out *stream, audio_latency_mode_t mode)
{
    (void)stream;
    (void)mode;
    return 0;
}

static int out_get_recommended_latency_modes(struct audio_stream_out *stream,
                                             audio_latency_mode_t *modes, size_t *num_modes)
{
    (void)stream;
    if (modes != NULL && num_modes != NULL && *num_modes > 0) {
        modes[0] = AUDIO_LATENCY_MODE_FREE;
        *num_modes = 1;
    } else if (num_modes != NULL) {
        *num_modes = 1;
    }
    return 0;
}

static int out_set_latency_mode_callback(struct audio_stream_out *stream,
                                         stream_latency_mode_callback_t callback, void *cookie)
{
    (void)stream;
    (void)callback;
    (void)cookie;
    return 0;
}

static void out_init(struct np14_stream_out *out, struct np14_adev *adev)
{
    memset(out, 0, sizeof(*out));
    out->stream.common.get_sample_rate = out_get_sample_rate;
    out->stream.common.set_sample_rate = out_set_sample_rate;
    out->stream.common.get_buffer_size = out_get_buffer_size;
    out->stream.common.get_channels = out_get_channels;
    out->stream.common.get_format = out_get_format;
    out->stream.common.set_format = out_set_format;
    out->stream.common.standby = out_standby;
    out->stream.common.dump = out_dump;
    out->stream.common.get_device = out_get_device;
    out->stream.common.set_device = out_set_device;
    out->stream.common.set_parameters = out_set_parameters;
    out->stream.common.get_parameters = out_get_parameters;
    out->stream.common.add_audio_effect = out_add_audio_effect;
    out->stream.common.remove_audio_effect = out_remove_audio_effect;

    out->stream.get_latency = out_get_latency;
    out->stream.set_volume = out_set_volume;
    out->stream.write = out_write;
    out->stream.get_render_position = out_get_render_position;
    out->stream.get_next_write_timestamp = out_get_next_write_timestamp;
    out->stream.set_callback = out_set_callback;
    out->stream.pause = out_pause;
    out->stream.resume = out_resume;
    out->stream.drain = out_drain;
    out->stream.flush = out_flush;
    out->stream.get_presentation_position = out_get_presentation_position;
    out->stream.start = out_start;
    out->stream.stop = out_stop;
    out->stream.create_mmap_buffer = out_create_mmap_buffer;
    out->stream.get_mmap_position = out_get_mmap_position;
    out->stream.update_source_metadata = out_update_source_metadata;
    out->stream.set_event_callback = out_set_event_callback;
    out->stream.update_source_metadata_v7 = out_update_source_metadata_v7;
    out->stream.get_dual_mono_mode = out_get_dual_mono_mode;
    out->stream.set_dual_mono_mode = out_set_dual_mono_mode;
    out->stream.get_audio_description_mix_level = out_get_audio_description_mix_level;
    out->stream.set_audio_description_mix_level = out_set_audio_description_mix_level;
    out->stream.get_playback_rate_parameters = out_get_playback_rate_parameters;
    out->stream.set_playback_rate_parameters = out_set_playback_rate_parameters;
    out->stream.set_latency_mode = out_set_latency_mode;
    out->stream.get_recommended_latency_modes = out_get_recommended_latency_modes;
    out->stream.set_latency_mode_callback = out_set_latency_mode_callback;

    out->adev = adev;
    out->pcm.fd = -1;
    out->left_gain = 1.0f;
    out->right_gain = 1.0f;
    out->identity_map = false;
    out->standby = true;
}

/* ------------------------------------------------------------------ */
/* audio_stream_in (minimal capture so the mic keeps working)           */
/* ------------------------------------------------------------------ */

struct np14_stream_in {
    struct audio_stream_in stream;
    struct np14_adev *adev;
    int fd;
    uint32_t sample_rate;
    audio_channel_mask_t channel_mask;
    audio_format_t format;
    size_t period_bytes;
    bool active;
    bool standby;
};

static uint32_t in_get_sample_rate(const struct audio_stream *stream)
{
    return ((const struct np14_stream_in *)stream)->sample_rate;
}

static int in_set_sample_rate(struct audio_stream *stream, uint32_t rate)
{
    ((struct np14_stream_in *)stream)->sample_rate = rate;
    return 0;
}

static size_t in_get_buffer_size(const struct audio_stream *stream)
{
    const struct np14_stream_in *in = (const struct np14_stream_in *)stream;
    return in->period_bytes ? in->period_bytes : 1280;
}

static audio_channel_mask_t in_get_channels(const struct audio_stream *stream)
{
    return ((const struct np14_stream_in *)stream)->channel_mask;
}

static audio_format_t in_get_format(const struct audio_stream *stream)
{
    return ((const struct np14_stream_in *)stream)->format;
}

static int in_set_format(struct audio_stream *stream, audio_format_t format)
{
    ((struct np14_stream_in *)stream)->format = format;
    return 0;
}

static void in_close(struct np14_stream_in *in)
{
    if (in->fd >= 0) {
        close(in->fd);
        in->fd = -1;
    }
    in->active = false;
    in->standby = true;
}

static int in_open(struct np14_stream_in *in)
{
    if (in->fd >= 0) return 0;

    char node[NP14_MAX_NODE_LEN];
    int card = np14_prop_int("persist.audio.in.mic_card", 0);
    int device = np14_prop_int("persist.audio.in.mic_device", 0);
    char prop[PROP_VALUE_MAX];
    if (np14_prop_get("hal.audio.in.mic", prop, sizeof(prop))) {
        int c = -1, d = -1;
        char suffix = 0;
        if (sscanf(prop, "pcmC%dD%d%c", &c, &d, &suffix) == 3 && suffix == 'c') {
            card = c;
            device = d;
        }
    }
    snprintf(node, sizeof(node), "/dev/snd/pcmC%dD%dc", card, device);

    int fd = open(node, O_RDWR | O_CLOEXEC);
    if (fd < 0) return -errno;

    struct snd_pcm_hw_params params;
    np14_hw_params_init(&params);
    np14_set_interval(&params, SNDRV_PCM_HW_PARAM_SAMPLE_BITS, 16);
    np14_set_interval(&params, SNDRV_PCM_HW_PARAM_CHANNELS, 2);
    np14_set_interval(&params, SNDRV_PCM_HW_PARAM_RATE,
                      in->sample_rate ? in->sample_rate : 48000);
    if (np14_ctl_ioctl(fd, SNDRV_PCM_IOCTL_HW_PARAMS, &params) < 0) {
        int error = errno;
        close(fd);
        return -error;
    }
    (void)np14_ctl_ioctl(fd, SNDRV_PCM_IOCTL_PREPARE, NULL);

    in->fd = fd;
    in->active = true;
    in->standby = false;
    in->period_bytes = 1024;
    ALOGI("capture %s opened at %u Hz", node, in->sample_rate);
    return 0;
}

static int in_standby(struct audio_stream *stream)
{
    struct np14_stream_in *in = (struct np14_stream_in *)stream;
    in_close(in);
    return 0;
}

static int in_dump(const struct audio_stream *stream, int fd)
{
    const struct np14_stream_in *in = (const struct np14_stream_in *)stream;
    dprintf(fd, "  NP14 capture: fd=%d rate=%u active=%d\n", in->fd, in->sample_rate,
            in->active ? 1 : 0);
    return 0;
}

static audio_devices_t in_get_device(const struct audio_stream *stream)
{
    (void)stream;
    return AUDIO_DEVICE_NONE;
}

static int in_set_device(struct audio_stream *stream, audio_devices_t device)
{
    (void)stream;
    (void)device;
    return 0;
}

static int in_set_parameters(struct audio_stream *stream, const char *kv_pairs)
{
    (void)stream;
    (void)kv_pairs;
    return 0;
}

static char *in_get_parameters(const struct audio_stream *stream, const char *keys)
{
    (void)stream;
    (void)keys;
    return strdup("");
}

static int in_add_audio_effect(const struct audio_stream *stream, effect_handle_t effect)
{
    (void)stream;
    (void)effect;
    return 0;
}

static int in_remove_audio_effect(const struct audio_stream *stream, effect_handle_t effect)
{
    (void)stream;
    (void)effect;
    return 0;
}

static int in_set_gain(struct audio_stream_in *stream, float gain)
{
    (void)stream;
    (void)gain;
    return 0;
}

static ssize_t in_read(struct audio_stream_in *stream, void *buffer, size_t bytes)
{
    struct np14_stream_in *in = (struct np14_stream_in *)stream;
    if (buffer == NULL) return -EINVAL;
    if (in->adev->mic_mute) {
        memset(buffer, 0, bytes);
        return (ssize_t)bytes;
    }
    if (in->fd < 0) {
        int status = in_open(in);
        if (status < 0) return status;
    }

    struct snd_xferi xfer;
    memset(&xfer, 0, sizeof(xfer));
    xfer.buf = buffer;
    xfer.frames = bytes / 4; /* stereo S16_LE */
    if (np14_ctl_ioctl(in->fd, SNDRV_PCM_IOCTL_READI_FRAMES, &xfer) < 0) {
        int error = errno;
        (void)np14_ctl_ioctl(in->fd, SNDRV_PCM_IOCTL_PREPARE, NULL);
        if (error == EPIPE) return 0;
        return -error;
    }
    return (ssize_t)(xfer.result * 4);
}

static uint32_t in_get_input_frames_lost(struct audio_stream_in *stream)
{
    (void)stream;
    return 0;
}

static int in_get_capture_position(const struct audio_stream_in *stream, int64_t *frames,
                                   int64_t *time)
{
    (void)stream;
    if (frames) *frames = 0;
    if (time) *time = 0;
    return -ENOSYS;
}

static int in_start(const struct audio_stream_in *stream)
{
    struct np14_stream_in *in = (struct np14_stream_in *)stream;
    in->active = true;
    return 0;
}

static int in_stop(const struct audio_stream_in *stream)
{
    struct np14_stream_in *in = (struct np14_stream_in *)stream;
    in->active = false;
    return 0;
}

static int in_create_mmap_buffer(const struct audio_stream_in *stream, int32_t min_size_frames,
                                 struct audio_mmap_buffer_info *info)
{
    (void)stream;
    (void)min_size_frames;
    (void)info;
    return -ENOSYS;
}

static int in_get_mmap_position(const struct audio_stream_in *stream,
                                struct audio_mmap_position *position)
{
    (void)stream;
    (void)position;
    return -ENOSYS;
}

static int in_get_active_microphones(const struct audio_stream_in *stream,
                                     struct audio_microphone_characteristic_t *mic_array,
                                     size_t *mic_count)
{
    (void)stream;
    (void)mic_array;
    if (mic_count) *mic_count = 0;
    return 0;
}

static int in_set_microphone_direction(const struct audio_stream_in *stream, uint32_t direction)
{
    (void)stream;
    (void)direction;
    return 0;
}

static int in_set_microphone_field_dimension(const struct audio_stream_in *stream, float zoom)
{
    (void)stream;
    (void)zoom;
    return 0;
}

static void in_update_sink_metadata(struct audio_stream_in *stream,
                                    const struct sink_metadata *metadata)
{
    (void)stream;
    (void)metadata;
}

static void in_update_sink_metadata_v7(struct audio_stream_in *stream,
                                       const struct sink_metadata_v7 *metadata)
{
    (void)stream;
    (void)metadata;
}

/* ------------------------------------------------------------------ */
/* audio_hw_device implementation                                      */
/* ------------------------------------------------------------------ */

static uint32_t adev_get_supported_devices(const struct audio_hw_device *dev)
{
    (void)dev;
    return AUDIO_DEVICE_OUT_SPEAKER | AUDIO_DEVICE_OUT_HDMI | AUDIO_DEVICE_OUT_HDMI_ARC |
           AUDIO_DEVICE_OUT_LINE | AUDIO_DEVICE_OUT_SPDIF;
}

static int adev_init_check(const struct audio_hw_device *dev)
{
    (void)dev;
    return 0;
}

static int adev_set_voice_volume(struct audio_hw_device *dev, float volume)
{
    struct np14_adev *adev = (struct np14_adev *)dev;
    pthread_mutex_lock(&adev->lock);
    adev->master_volume = volume;
    pthread_mutex_unlock(&adev->lock);
    return 0;
}

static int adev_set_master_volume(struct audio_hw_device *dev, float volume)
{
    return adev_set_voice_volume(dev, volume);
}

static int adev_get_master_volume(struct audio_hw_device *dev, float *volume)
{
    struct np14_adev *adev = (struct np14_adev *)dev;
    if (volume == NULL) return -EINVAL;
    pthread_mutex_lock(&adev->lock);
    *volume = adev->master_volume;
    pthread_mutex_unlock(&adev->lock);
    return 0;
}

static int adev_set_mode(struct audio_hw_device *dev, audio_mode_t mode)
{
    struct np14_adev *adev = (struct np14_adev *)dev;
    pthread_mutex_lock(&adev->lock);
    adev->mode = mode;
    pthread_mutex_unlock(&adev->lock);
    return 0;
}

static int adev_set_mic_mute(struct audio_hw_device *dev, bool state)
{
    struct np14_adev *adev = (struct np14_adev *)dev;
    pthread_mutex_lock(&adev->lock);
    adev->mic_mute = state;
    pthread_mutex_unlock(&adev->lock);
    return 0;
}

static int adev_get_mic_mute(const struct audio_hw_device *dev, bool *state)
{
    const struct np14_adev *adev = (const struct np14_adev *)dev;
    if (state == NULL) return -EINVAL;
    *state = adev->mic_mute;
    return 0;
}

static int adev_set_parameters(struct audio_hw_device *dev, const char *kv_pairs)
{
    struct np14_adev *adev = (struct np14_adev *)dev;
    if (kv_pairs == NULL) return 0;

    if (strstr(kv_pairs, "hdmi_pcm") != NULL || strstr(kv_pairs, "card") != NULL ||
        strstr(kv_pairs, "device") != NULL) {
        pthread_mutex_lock(&adev->lock);
        np14_resolve_output(adev);
        ALOGI("routing updated: node=%s connected=%d", adev->node, adev->hdmi_present ? 1 : 0);
        pthread_mutex_unlock(&adev->lock);
    }
    return 0;
}

static char *adev_get_parameters(const struct audio_hw_device *dev, const char *keys)
{
    const struct np14_adev *adev = (const struct np14_adev *)dev;
    char buffer[256];
    buffer[0] = '\0';

    if (keys != NULL && strstr(keys, "hdmi_pcm") != NULL) {
        snprintf(buffer, sizeof(buffer), "hdmi_pcm=%s", adev->node);
    }
    return strdup(buffer);
}

static size_t adev_get_input_buffer_size(const struct audio_hw_device *dev,
                                         const struct audio_config *config)
{
    (void)dev;
    (void)config;
    return 1024 * 2 * sizeof(int16_t);
}

static int adev_open_output_stream(struct audio_hw_device *dev, audio_io_handle_t handle,
                                   audio_devices_t devices, audio_output_flags_t flags,
                                   struct audio_config *config,
                                   struct audio_stream_out **stream_out, const char *address)
{
    struct np14_adev *adev = (struct np14_adev *)dev;
    (void)address;

    if (config == NULL || stream_out == NULL) return -EINVAL;

    audio_format_t format = config->format;
    if (format == AUDIO_FORMAT_DEFAULT) format = AUDIO_FORMAT_PCM_16_BIT;

    bool is_nonaudio = (flags & AUDIO_OUTPUT_FLAG_IEC958_NONAUDIO) != 0 ||
                       format == AUDIO_FORMAT_IEC61937;

    switch (format) {
        case AUDIO_FORMAT_PCM_16_BIT:
        case AUDIO_FORMAT_PCM_24_BIT_PACKED:
        case AUDIO_FORMAT_PCM_32_BIT:
        case AUDIO_FORMAT_PCM_8_24_BIT:
        case AUDIO_FORMAT_PCM_FLOAT:
        case AUDIO_FORMAT_IEC61937:
            break;
        case AUDIO_FORMAT_AC3:
        case AUDIO_FORMAT_E_AC3:
        case AUDIO_FORMAT_E_AC3_JOC:
        case AUDIO_FORMAT_DTS:
        case AUDIO_FORMAT_DTS_HD:
        case AUDIO_FORMAT_DOLBY_TRUEHD:
            /*
             * Reject raw compressed formats on a DIRECT stream so AudioHwDevice
             * wraps them in SpdifStreamOut (IEC958_NONAUDIO + 2ch PCM). The
             * wrapper re-opens with PCM_16_BIT and the 1x/4x rate multiplier.
             */
            if (!is_nonaudio) {
                ALOGI("rejecting raw format %#x so AudioFlinger can wrap it in IEC61937", format);
                np14_set_error(adev, "raw format %#x rejected for SPDIF wrapping", format);
                return -EINVAL;
            }
            break;
        default:
            ALOGW("unsupported output format %#x", format);
            return -EINVAL;
    }

    struct np14_stream_out *out = calloc(1, sizeof(*out));
    if (out == NULL) return -ENOMEM;
    out_init(out, adev);

    out->handle = handle;
    out->device_type = devices;
    out->flags = flags;
    out->format = format;
    out->is_nonaudio = is_nonaudio;
    out->is_direct = (flags & AUDIO_OUTPUT_FLAG_DIRECT) != 0 || (flags & AUDIO_OUTPUT_FLAG_COMPRESS_OFFLOAD) != 0;

    uint32_t rate = config->sample_rate;
    if (rate == 0) rate = 48000;

    audio_channel_mask_t mask = config->channel_mask;
    unsigned in_channels = np14_channels_from_mask(mask);

    if (is_nonaudio) {
        /*
         * Compressed bitstreams are carried over 2 (AC3/DTS) or 8 (HBR) IEC958
         * subframes and must never be reordered or down-mixed.
         */
        if (in_channels > 2) {
            in_channels = 8;
            out->out_channels = 8;
        } else {
            in_channels = 2;
            out->out_channels = 2;
        }
        for (unsigned i = 0; i < NP14_MAX_CHANNELS; i++) {
            out->map[i] = (i < in_channels) ? (int8_t)i : -1;
        }
        out->identity_map = true;
    } else {
        out->out_channels = np14_build_map(mask, in_channels, out->map);
        out->identity_map = np14_map_is_identity(out->map, out->out_channels);
    }

    out->sample_rate = rate;
    out->in_channels = in_channels;
    out->channel_mask = mask ? mask : AUDIO_CHANNEL_OUT_STEREO;

    /* Report back what will actually reach the converter. */
    config->format = format;
    config->sample_rate = rate;

    ALOGI("open_output: handle=%d devices=%#x flags=%#x format=%#x rate=%u mask=%#x "
          "in_ch=%u out_ch=%u direct=%d nonaudio=%d",
          handle, devices, flags, format, rate, out->channel_mask, in_channels,
          out->out_channels, out->is_direct ? 1 : 0, is_nonaudio ? 1 : 0);

    *stream_out = &out->stream;
    return 0;
}

static void adev_close_output_stream(struct audio_hw_device *dev,
                                     struct audio_stream_out *stream_out)
{
    (void)dev;
    struct np14_stream_out *out = (struct np14_stream_out *)stream_out;
    if (out == NULL) return;

    out->stream.common.standby(&out->stream.common);
    free(out->scratch);
    free(out);
}

static int adev_open_input_stream(struct audio_hw_device *dev, audio_io_handle_t handle,
                                  audio_devices_t devices, struct audio_config *config,
                                  struct audio_stream_in **stream_in, audio_input_flags_t flags,
                                  const char *address, audio_source_t source)
{
    struct np14_adev *adev = (struct np14_adev *)dev;
    (void)handle;
    (void)devices;
    (void)flags;
    (void)address;
    (void)source;

    if (config == NULL || stream_in == NULL) return -EINVAL;

    struct np14_stream_in *in = calloc(1, sizeof(*in));
    if (in == NULL) return -ENOMEM;

    in->stream.common.get_sample_rate = in_get_sample_rate;
    in->stream.common.set_sample_rate = in_set_sample_rate;
    in->stream.common.get_buffer_size = in_get_buffer_size;
    in->stream.common.get_channels = in_get_channels;
    in->stream.common.get_format = in_get_format;
    in->stream.common.set_format = in_set_format;
    in->stream.common.standby = in_standby;
    in->stream.common.dump = in_dump;
    in->stream.common.get_device = in_get_device;
    in->stream.common.set_device = in_set_device;
    in->stream.common.set_parameters = in_set_parameters;
    in->stream.common.get_parameters = in_get_parameters;
    in->stream.common.add_audio_effect = in_add_audio_effect;
    in->stream.common.remove_audio_effect = in_remove_audio_effect;
    in->stream.set_gain = in_set_gain;
    in->stream.read = in_read;
    in->stream.get_input_frames_lost = in_get_input_frames_lost;
    in->stream.get_capture_position = in_get_capture_position;
    in->stream.start = in_start;
    in->stream.stop = in_stop;
    in->stream.create_mmap_buffer = in_create_mmap_buffer;
    in->stream.get_mmap_position = in_get_mmap_position;
    in->stream.get_active_microphones = in_get_active_microphones;
    in->stream.set_microphone_direction = in_set_microphone_direction;
    in->stream.set_microphone_field_dimension = in_set_microphone_field_dimension;
    in->stream.update_sink_metadata = in_update_sink_metadata;
    in->stream.update_sink_metadata_v7 = in_update_sink_metadata_v7;

    in->adev = adev;
    in->fd = -1;
    in->sample_rate = config->sample_rate ? config->sample_rate : 48000;
    in->channel_mask = AUDIO_CHANNEL_IN_STEREO;
    in->format = AUDIO_FORMAT_PCM_16_BIT;
    in->period_bytes = 1024;
    in->standby = true;

    config->sample_rate = in->sample_rate;
    config->channel_mask = AUDIO_CHANNEL_IN_STEREO;
    config->format = AUDIO_FORMAT_PCM_16_BIT;

    *stream_in = &in->stream;
    return 0;
}

static void adev_close_input_stream(struct audio_hw_device *dev, struct audio_stream_in *stream_in)
{
    struct np14_stream_in *in = (struct np14_stream_in *)stream_in;
    (void)dev;
    if (in == NULL) return;
    in_close(in);
    free(in);
}

static int adev_get_microphones(const struct audio_hw_device *dev,
                                struct audio_microphone_characteristic_t *mic_array,
                                size_t *mic_count)
{
    (void)dev;
    (void)mic_array;
    if (mic_count) *mic_count = 0;
    return 0;
}

static int adev_dump(const struct audio_hw_device *dev, int fd)
{
    const struct np14_adev *adev = (const struct np14_adev *)dev;
    dprintf(fd,
            "\nAudioSelector NP14 HAL (8ch LPCM + IEC61937)\n"
            "  hdmi node      : %s (card %d / device %d, connected=%d)\n"
            "  owner          : %s\n"
            "  opens          : %u\n"
            "  write errors   : %u\n"
            "  mic muted      : %d\n"
            "  master volume  : %.2f\n"
            "  last error     : %s\n",
            adev->node, adev->card, adev->pcm_device, adev->hdmi_present ? 1 : 0,
            adev->pcm_owner ? (adev->pcm_owner->is_direct ? "direct/bitstream" : "mixer") : "none",
            adev->open_count, adev->underruns, adev->mic_mute ? 1 : 0, adev->master_volume,
            adev->last_error[0] ? adev->last_error : "(none)");
    return 0;
}

static int adev_set_master_mute(struct audio_hw_device *dev, bool mute)
{
    struct np14_adev *adev = (struct np14_adev *)dev;
    pthread_mutex_lock(&adev->lock);
    adev->master_mute = mute;
    pthread_mutex_unlock(&adev->lock);
    return 0;
}

static int adev_get_master_mute(struct audio_hw_device *dev, bool *mute)
{
    struct np14_adev *adev = (struct np14_adev *)dev;
    if (mute == NULL) return -EINVAL;
    *mute = adev->master_mute;
    return 0;
}

static int adev_create_audio_patch(struct audio_hw_device *dev, unsigned int num_sources,
                                   const struct audio_port_config *sources,
                                   unsigned int num_sinks, const struct audio_port_config *sinks,
                                   audio_patch_handle_t *handle)
{
    (void)dev;
    (void)num_sources;
    (void)sources;
    (void)num_sinks;
    (void)sinks;
    (void)handle;
    /* Software patches only: routing is resolved internally by the HAL. */
    return -ENOSYS;
}

static int adev_release_audio_patch(struct audio_hw_device *dev, audio_patch_handle_t handle)
{
    (void)dev;
    (void)handle;
    return -ENOSYS;
}

static int adev_get_audio_port(struct audio_hw_device *dev, struct audio_port *port)
{
    (void)dev;
    (void)port;
    return -ENOSYS;
}

static int adev_set_audio_port_config(struct audio_hw_device *dev,
                                      const struct audio_port_config *config)
{
    (void)dev;
    (void)config;
    return -ENOSYS;
}

static int adev_add_device_effect(struct audio_hw_device *dev, audio_port_handle_t device,
                                  effect_handle_t effect)
{
    (void)dev;
    (void)device;
    (void)effect;
    return -ENOSYS;
}

static int adev_remove_device_effect(struct audio_hw_device *dev, audio_port_handle_t device,
                                     effect_handle_t effect)
{
    (void)dev;
    (void)device;
    (void)effect;
    return -ENOSYS;
}

/* ------------------------------------------------------------------ */
/* Module open / close                                                 */
/* ------------------------------------------------------------------ */

static int adev_close(hw_device_t *device)
{
    struct np14_adev *adev = (struct np14_adev *)device;
    pthread_mutex_lock(&adev->lock);
    if (adev->pcm_owner != NULL) {
        np14_pcm_close(&adev->pcm_owner->pcm);
        adev->pcm_owner = NULL;
    }
    pthread_mutex_unlock(&adev->lock);
    pthread_mutex_destroy(&adev->lock);
    free(adev);
    return 0;
}

static int adev_open(const hw_module_t *module, const char *name, hw_device_t **device)
{
    if (name == NULL || strcmp(name, AUDIO_HARDWARE_INTERFACE) != 0) {
        ALOGE("invalid interface name %s", name ? name : "(null)");
        return -EINVAL;
    }
    if (device == NULL) return -EINVAL;

    struct np14_adev *adev = calloc(1, sizeof(*adev));
    if (adev == NULL) return -ENOMEM;

    pthread_mutex_init(&adev->lock, NULL);

    adev->device.common.tag = HARDWARE_DEVICE_TAG;
    adev->device.common.version = AUDIO_DEVICE_API_VERSION_2_0;
    adev->device.common.module = (struct hw_module_t *)module;
    adev->device.common.close = adev_close;

    adev->device.get_supported_devices = adev_get_supported_devices;
    adev->device.init_check = adev_init_check;
    adev->device.set_voice_volume = adev_set_voice_volume;
    adev->device.set_master_volume = adev_set_master_volume;
    adev->device.get_master_volume = adev_get_master_volume;
    adev->device.set_mode = adev_set_mode;
    adev->device.set_mic_mute = adev_set_mic_mute;
    adev->device.get_mic_mute = adev_get_mic_mute;
    adev->device.set_parameters = adev_set_parameters;
    adev->device.get_parameters = adev_get_parameters;
    adev->device.get_input_buffer_size = adev_get_input_buffer_size;
    adev->device.open_output_stream = adev_open_output_stream;
    adev->device.close_output_stream = adev_close_output_stream;
    adev->device.open_input_stream = adev_open_input_stream;
    adev->device.close_input_stream = adev_close_input_stream;
    adev->device.get_microphones = adev_get_microphones;
    adev->device.dump = adev_dump;
    adev->device.set_master_mute = adev_set_master_mute;
    adev->device.get_master_mute = adev_get_master_mute;
    adev->device.create_audio_patch = adev_create_audio_patch;
    adev->device.release_audio_patch = adev_release_audio_patch;
    adev->device.get_audio_port = adev_get_audio_port;
    adev->device.set_audio_port_config = adev_set_audio_port_config;
    adev->device.add_device_effect = adev_add_device_effect;
    adev->device.remove_device_effect = adev_remove_device_effect;
    adev->device.get_audio_port_v7 = NULL;
    adev->device.set_device_connected_state_v7 = NULL;

    adev->master_volume = 1.0f;
    adev->mode = AUDIO_MODE_NORMAL;

    np14_resolve_output(adev);

    ALOGI("HAL opened (API %#x): HDMI PCM %s (connected=%d)", AUDIO_DEVICE_API_VERSION_2_0,
          adev->node, adev->hdmi_present ? 1 : 0);

    *device = &adev->device.common;
    return 0;
}

static struct hw_module_methods_t adev_module_methods = {
        .open = adev_open,
};

struct audio_module HAL_MODULE_INFO_SYM = {
        .common =
                {
                        .tag = HARDWARE_MODULE_TAG,
                        .module_api_version = AUDIO_MODULE_API_VERSION_0_1,
                        .hal_api_version = HARDWARE_HAL_API_VERSION,
                        .id = AUDIO_HARDWARE_MODULE_ID,
                        .name = "AudioSelector NP14 HDMI 8ch HAL",
                        .author = "AudioSelector",
                        .methods = &adev_module_methods,
                        .dso = NULL,
                        .reserved = {0},
                },
};
