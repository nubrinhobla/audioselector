cmake_minimum_required(VERSION 3.22.1)
project(audio_hal_np14 LANGUAGES C)

add_library(audio_hal_np14 SHARED
    audio_hal_np14.c
)

target_compile_options(audio_hal_np14 PRIVATE
    -Wall
    -Wextra
    -Wno-unused-parameter
    -O2
    -fvisibility=default
)

target_link_libraries(audio_hal_np14
    log
    dl
    m
)
