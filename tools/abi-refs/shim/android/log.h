#ifndef SHIM_ANDROID_LOG_H
#define SHIM_ANDROID_LOG_H
#include <stdarg.h>
#define ANDROID_LOG_VERBOSE 2
#define ANDROID_LOG_INFO 4
#define ANDROID_LOG_WARN 5
#define ANDROID_LOG_ERROR 6
int __android_log_print(int prio, const char *tag, const char *fmt, ...);
#endif
