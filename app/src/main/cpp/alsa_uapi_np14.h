/*
 * AudioSelector NP14 — minimal Linux ALSA UAPI subset.
 *
 * Exact copies of the structures/ioctls declared by
 *   bionic/libc/kernel/uapi/sound/asound.h   (Linux 6.x, SNDRV_PCM_VERSION 2.0.15)
 *
 * Vendored so the HAL can be compiled by the Android NDK without relying on
 * <sound/asound.h> being present in the sysroot, and so the ABI sizes used for
 * the SNDRV_PCM_IOCTL and SNDRV_CTL_IOCTL numbers always match the x86/x86_64 kernel.
 */
#ifndef AUDIOSELECTOR_NP14_ALSA_UAPI_H
#define AUDIOSELECTOR_NP14_ALSA_UAPI_H

#include <sys/ioctl.h>
#include <time.h>

typedef unsigned long snd_pcm_uframes_t;
typedef signed long snd_pcm_sframes_t;

#define SNDRV_PROTOCOL_VERSION(major, minor, subminor) \
    (((major) << 16) | ((minor) << 8) | (subminor))

#define SNDRV_PCM_VERSION SNDRV_PROTOCOL_VERSION(2, 0, 15)
#define SNDRV_CTL_VERSION SNDRV_PROTOCOL_VERSION(2, 0, 9)

/* --------------------------------------------------------------- */
/* IEC958 (S/PDIF) channel status                                    */
/* --------------------------------------------------------------- */

#define AES_IEC958_STATUS_SIZE 24

struct snd_aes_iec958 {
    unsigned char status[AES_IEC958_STATUS_SIZE];
    unsigned char subcode[147];
    unsigned char pad;
    unsigned char dig_subframe[4];
};

/* IEC958 status-bit helpers (byte 0 / byte 3) */
#define IEC958_AES0_PROFESSIONAL (1 << 0)
#define IEC958_AES0_NONAUDIO (1 << 1)
#define IEC958_AES0_CON_NOT_COPYRIGHT (1 << 2)
#define IEC958_AES0_CON_EMPHASIS (1 << 3)

#define IEC958_AES3_CON_FS_44100 0x00
#define IEC958_AES3_CON_FS_48000 0x02
#define IEC958_AES3_CON_FS_32000 0x03
#define IEC958_AES3_CON_FS_22050 0x04
#define IEC958_AES3_CON_FS_24000 0x06
#define IEC958_AES3_CON_FS_88200 0x08
#define IEC958_AES3_CON_FS_96000 0x0a
#define IEC958_AES3_CON_FS_176400 0x0c
#define IEC958_AES3_CON_FS_192000 0x0e

/* --------------------------------------------------------------- */
/* PCM                                                              */
/* --------------------------------------------------------------- */

enum {
    SNDRV_PCM_STREAM_PLAYBACK = 0,
    SNDRV_PCM_STREAM_CAPTURE,
};

#define SNDRV_PCM_ACCESS_RW_INTERLEAVED ((int)3)
#define SNDRV_PCM_ACCESS_RW_NONINTERLEAVED ((int)4)

#define SNDRV_PCM_FORMAT_S16_LE ((int)2)
#define SNDRV_PCM_FORMAT_S32_LE ((int)10)
#define SNDRV_PCM_SUBFORMAT_STD ((int)0)

#define SNDRV_PCM_HW_PARAM_ACCESS 0
#define SNDRV_PCM_HW_PARAM_FORMAT 1
#define SNDRV_PCM_HW_PARAM_SUBFORMAT 2
#define SNDRV_PCM_HW_PARAM_FIRST_MASK SNDRV_PCM_HW_PARAM_ACCESS
#define SNDRV_PCM_HW_PARAM_LAST_MASK SNDRV_PCM_HW_PARAM_SUBFORMAT
#define SNDRV_PCM_HW_PARAM_SAMPLE_BITS 8
#define SNDRV_PCM_HW_PARAM_FRAME_BITS 9
#define SNDRV_PCM_HW_PARAM_CHANNELS 10
#define SNDRV_PCM_HW_PARAM_RATE 11
#define SNDRV_PCM_HW_PARAM_PERIOD_TIME 12
#define SNDRV_PCM_HW_PARAM_PERIOD_SIZE 13
#define SNDRV_PCM_HW_PARAM_PERIOD_BYTES 14
#define SNDRV_PCM_HW_PARAM_PERIODS 15
#define SNDRV_PCM_HW_PARAM_BUFFER_TIME 16
#define SNDRV_PCM_HW_PARAM_BUFFER_SIZE 17
#define SNDRV_PCM_HW_PARAM_BUFFER_BYTES 18
#define SNDRV_PCM_HW_PARAM_TICK_TIME 19
#define SNDRV_PCM_HW_PARAM_FIRST_INTERVAL SNDRV_PCM_HW_PARAM_SAMPLE_BITS
#define SNDRV_PCM_HW_PARAM_LAST_INTERVAL SNDRV_PCM_HW_PARAM_TICK_TIME

#define SNDRV_MASK_MAX 256

struct snd_interval {
    unsigned int min, max;
    unsigned int openmin : 1, openmax : 1, integer : 1, empty : 1;
};

struct snd_mask {
    uint32_t bits[(SNDRV_MASK_MAX + 31) / 32];
};

struct snd_pcm_hw_params {
    unsigned int flags;
    struct snd_mask masks[SNDRV_PCM_HW_PARAM_LAST_MASK - SNDRV_PCM_HW_PARAM_FIRST_MASK + 1];
    struct snd_mask mres[5];
    struct snd_interval intervals[SNDRV_PCM_HW_PARAM_LAST_INTERVAL -
                                 SNDRV_PCM_HW_PARAM_FIRST_INTERVAL + 1];
    struct snd_interval ires[9];
    unsigned int rmask;
    unsigned int cmask;
    unsigned int info;
    unsigned int msbits;
    unsigned int rate_num;
    unsigned int rate_den;
    snd_pcm_uframes_t fifo_size;
    unsigned char reserved[64];
};

enum {
    SNDRV_PCM_TSTAMP_NONE = 0,
    SNDRV_PCM_TSTAMP_ENABLE,
};

struct snd_pcm_sw_params {
    int tstamp_mode;
    unsigned int period_step;
    unsigned int sleep_min;
    snd_pcm_uframes_t avail_min;
    snd_pcm_uframes_t xfer_align;
    snd_pcm_uframes_t start_threshold;
    snd_pcm_uframes_t stop_threshold;
    snd_pcm_uframes_t silence_threshold;
    snd_pcm_uframes_t silence_size;
    snd_pcm_uframes_t boundary;
    unsigned int proto;
    unsigned int tstamp_type;
    unsigned char reserved[56];
};

struct snd_xferi {
    snd_pcm_sframes_t result;
    void *buf;
    snd_pcm_uframes_t frames;
};

#define SNDRV_PCM_IOCTL_PVERSION _IOR('A', 0x00, int)
#define SNDRV_PCM_IOCTL_HW_PARAMS _IOWR('A', 0x11, struct snd_pcm_hw_params)
#define SNDRV_PCM_IOCTL_HW_FREE _IO('A', 0x12)
#define SNDRV_PCM_IOCTL_SW_PARAMS _IOWR('A', 0x13, struct snd_pcm_sw_params)
#define SNDRV_PCM_IOCTL_DELAY _IOR('A', 0x21, snd_pcm_sframes_t)
#define SNDRV_PCM_IOCTL_PREPARE _IO('A', 0x40)
#define SNDRV_PCM_IOCTL_RESET _IO('A', 0x41)
#define SNDRV_PCM_IOCTL_START _IO('A', 0x42)
#define SNDRV_PCM_IOCTL_DROP _IO('A', 0x43)
#define SNDRV_PCM_IOCTL_DRAIN _IO('A', 0x44)
#define SNDRV_PCM_IOCTL_PAUSE _IOW('A', 0x45, int)
#define SNDRV_PCM_IOCTL_RESUME _IO('A', 0x47)
#define SNDRV_PCM_IOCTL_WRITEI_FRAMES _IOW('A', 0x50, struct snd_xferi)
#define SNDRV_PCM_IOCTL_READI_FRAMES _IOR('A', 0x51, struct snd_xferi)

/* --------------------------------------------------------------- */
/* Control interface                                                */
/* --------------------------------------------------------------- */

#define SNDRV_CTL_ELEM_ID_NAME_MAXLEN 44

#define SNDRV_CTL_ELEM_IFACE_MIXER ((int)2)

#define SNDRV_CTL_ELEM_TYPE_NONE ((int)0)
#define SNDRV_CTL_ELEM_TYPE_BOOLEAN ((int)1)
#define SNDRV_CTL_ELEM_TYPE_INTEGER ((int)2)
#define SNDRV_CTL_ELEM_TYPE_ENUMERATED ((int)3)
#define SNDRV_CTL_ELEM_TYPE_BYTES ((int)4)
#define SNDRV_CTL_ELEM_TYPE_IEC958 ((int)5)

#define SNDRV_CTL_ELEM_ACCESS_READ (1 << 0)
#define SNDRV_CTL_ELEM_ACCESS_WRITE (1 << 1)
#define SNDRV_CTL_ELEM_ACCESS_READWRITE (SNDRV_CTL_ELEM_ACCESS_READ | SNDRV_CTL_ELEM_ACCESS_WRITE)

struct snd_ctl_elem_id {
    unsigned int numid;
    int iface;
    unsigned int device;
    unsigned int subdevice;
    unsigned char name[SNDRV_CTL_ELEM_ID_NAME_MAXLEN];
    unsigned int index;
};

struct snd_ctl_elem_list {
    unsigned int offset;
    unsigned int space;
    unsigned int used;
    unsigned int count;
    struct snd_ctl_elem_id *pids;
    unsigned char reserved[50];
};

struct snd_ctl_elem_value {
    struct snd_ctl_elem_id id;
    unsigned int indirect : 1;
    union {
        union {
            long value[128];
            long *value_ptr;
        } integer;
        union {
            long long value[64];
            long long *value_ptr;
        } integer64;
        union {
            unsigned int item[128];
            unsigned int *item_ptr;
        } enumerated;
        union {
            unsigned char data[512];
            unsigned char *data_ptr;
        } bytes;
        struct snd_aes_iec958 iec958;
    } value;
    unsigned char reserved[128];
};

#define SNDRV_CTL_IOCTL_PVERSION _IOR('U', 0x00, int)
#define SNDRV_CTL_IOCTL_ELEM_LIST _IOWR('U', 0x10, struct snd_ctl_elem_list)
#define SNDRV_CTL_IOCTL_ELEM_READ _IOWR('U', 0x12, struct snd_ctl_elem_value)
#define SNDRV_CTL_IOCTL_ELEM_WRITE _IOWR('U', 0x13, struct snd_ctl_elem_value)

#endif /* AUDIOSELECTOR_NP14_ALSA_UAPI_H */
