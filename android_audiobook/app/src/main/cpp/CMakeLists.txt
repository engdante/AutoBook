cmake_minimum_required(VERSION 3.22.1)
project(mp3enc C)

file(GLOB LAME_SRC ${CMAKE_CURRENT_SOURCE_DIR}/lame/*.c)
add_library(mp3enc SHARED ${LAME_SRC} mp3enc_jni.c)
target_include_directories(mp3enc PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/lame ${CMAKE_CURRENT_SOURCE_DIR}/lame/vector)
target_compile_definitions(mp3enc PRIVATE
    STDC_HEADERS HAVE_STDINT_H HAVE_INTTYPES_H HAVE_LIMITS_H HAVE_STRING_H HAVE_STDLIB_H HAVE_ERRNO_H
    ieee754_float32_t=float)
target_compile_options(mp3enc PRIVATE -O3 -w -ffast-math)
target_link_libraries(mp3enc log m)
