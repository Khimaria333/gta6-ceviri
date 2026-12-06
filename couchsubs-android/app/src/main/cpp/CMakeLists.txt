# SPDX-License-Identifier: AGPL-3.0-only
# couchsubs-jni: libchiaki (third-party/chiaki-ng, değiştirilmeden) + Android MediaCodec görüntü çözücü.
# Seçenekler Mac/Windows'la aynı (scripts/build-chiaki-macos.sh, windows/native/CMakeLists.txt): yalnız PS5 arama,
# uyandırma, kayıt ve görüntü akışı. Ses, kol, arayüz ve FFmpeg kapalı.
cmake_minimum_required(VERSION 3.20)
project(couchsubs_jni C CXX)

set(CHIAKI_SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../third-party/chiaki-ng" CACHE PATH "chiaki-ng kaynakları")

foreach(off CHIAKI_ENABLE_GUI CHIAKI_ENABLE_CLI CHIAKI_ENABLE_TESTS CHIAKI_ENABLE_FFMPEG_DECODER
		CHIAKI_ENABLE_PI_DECODER CHIAKI_LIB_ENABLE_OPUS CHIAKI_ENABLE_SPEEX CHIAKI_ENABLE_SETSU
		CHIAKI_ENABLE_STEAMDECK_NATIVE CHIAKI_ENABLE_STEAM_SHORTCUT CHIAKI_ENABLE_BOREALIS
		BUILD_SHARED_LIBS USE_NGHTTP2 USE_LIBIDN2 CURL_ZSTD CURL_BROTLI CURL_USE_LIBPSL CURL_USE_LIBSSH2
		USE_LIBRTMP CURL_ZLIB)
	set(${off} OFF CACHE STRING "" FORCE)
endforeach()
set(CURL_DISABLE_LDAP ON CACHE BOOL "" FORCE)
# Android'de sistem OpenSSL, json-c ve miniupnpc yok: chiaki-ng'nin kendi dış proje tarifleriyle kaynaktan derlenir.
foreach(on CHIAKI_LIB_OPENSSL_EXTERNAL_PROJECT CHIAKI_LIB_JSONC_EXTERNAL_PROJECT CHIAKI_LIB_MINIUPNPC_EXTERNAL_PROJECT
		CHIAKI_ENABLE_ANDROID)
	set(${on} ON CACHE STRING "" FORCE)
endforeach()
# CHIAKI_ENABLE_ANDROID libevent'i devre dışı bırakır ama chiaki-ng'nin eski Android uygulamasını da (android/app) ekler;
# o, oboe'yu arar. Hiç derlemediğimiz o hedef için boş bir oboe paketi verilir (bkz. oboe-stub/).
set(oboe_DIR "${CMAKE_CURRENT_SOURCE_DIR}/oboe-stub" CACHE PATH "" FORCE)

add_subdirectory("${CHIAKI_SOURCE_DIR}" chiaki EXCLUDE_FROM_ALL)

add_library(couchsubs-jni SHARED couchsubs-jni.c video-decoder.c video-decoder.h)
target_link_libraries(couchsubs-jni PRIVATE chiaki-lib log mediandk android)
set_target_properties(couchsubs-jni PROPERTIES C_VISIBILITY_PRESET hidden)
target_compile_options(couchsubs-jni PRIVATE -Wall)
# 16 KB sayfa boyutlu cihazlar (Android 15+, Play şartı): LOAD segmentleri 16 KB hizalı. chiaki-ng ve OpenSSL bu
# kütüphaneye durağan bağlandığı için hizayı yalnız buradaki bağlama belirler.
target_link_options(couchsubs-jni PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,-z,common-page-size=16384")

# Vays Siti: polis telsizi konuşma tanıma (whisper.cpp, yalnız işlemci, durağan ggml). Ayrı kütüphane: yalnız telsiz açıkken
# yüklenir.
set(WHISPER_SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../third-party/whisper.cpp" CACHE PATH "whisper.cpp kaynakları")
foreach(off WHISPER_BUILD_TESTS WHISPER_BUILD_EXAMPLES WHISPER_BUILD_SERVER WHISPER_CURL WHISPER_SDL2 GGML_OPENMP GGML_NATIVE
		GGML_VULKAN GGML_OPENCL GGML_BUILD_TESTS GGML_BUILD_EXAMPLES WHISPER_ALL_WARNINGS)
	set(${off} OFF CACHE BOOL "" FORCE)
endforeach()
if(ANDROID_ABI STREQUAL "arm64-v8a")
	set(GGML_CPU_ARM_ARCH "armv8.2-a+fp16" CACHE STRING "" FORCE)
endif()
add_subdirectory("${WHISPER_SOURCE_DIR}" whisper EXCLUDE_FROM_ALL)
add_library(vays-whisper SHARED whisper-jni.c)
target_link_libraries(vays-whisper PRIVATE whisper log)
set_target_properties(vays-whisper PROPERTIES C_VISIBILITY_PRESET hidden)
target_link_options(vays-whisper PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,-z,common-page-size=16384" "-Wl,--exclude-libs,ALL")
