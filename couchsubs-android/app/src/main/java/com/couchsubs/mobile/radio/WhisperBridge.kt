// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.radio

/** Vays Siti: whisper.cpp (libvays-whisper.so). Yalnız telsiz açıkken yüklenir. */
object WhisperBridge {
    val loaded: Boolean by lazy {
        try {
            System.loadLibrary("vays-whisper")
            true
        } catch (error: UnsatisfiedLinkError) {
            false
        }
    }

    @JvmStatic external fun open(model: String): Long
    @JvmStatic external fun close(ptr: Long)
    /** 16 kHz tek kanal örnekler; bölümler satır satır. */
    @JvmStatic external fun transcribe(ptr: Long, samples: FloatArray, threads: Int, prompt: String?): String?
}
