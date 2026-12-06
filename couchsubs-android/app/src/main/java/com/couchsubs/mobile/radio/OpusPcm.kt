// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.radio

import android.media.MediaCodec
import android.media.MediaFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Vays Siti: PS5'in Opus paketlerini Android'in kendi çözücüsüyle (MediaCodec, "audio/opus") 16 bit PCM'e çevirir. Aynı iş
 * parçacığından çağrılmalı. Telefonda ses çalınmaz.
 */
class OpusPcm(val channels: Int, val rate: Int) {
    private val codec: MediaCodec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
    private val info = MediaCodec.BufferInfo()
    private var timeUs = 0L
    private var shorts = ShortArray(rate / 50 * channels * 4)

    init {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, rate, channels)
        // csd-0: OpusHead (RFC 7845), csd-1: kodek gecikmesi, csd-2: atlama ön-yuvarlama (nanosaniye).
        val head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN)
        head.put("OpusHead".toByteArray(Charsets.US_ASCII)).put(1).put(channels.toByte()).putShort(0).putInt(rate).putShort(0).put(0)
        head.flip()
        format.setByteBuffer("csd-0", head)
        format.setByteBuffer("csd-1", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(0L).also { it.flip() })
        format.setByteBuffer("csd-2", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(80_000_000L).also { it.flip() })
        codec.configure(format, null, null, 0)
        codec.start()
    }

    /** Bir paketi verir; çıkan PCM'i [sink]'e (örnekler, sayı) iletir. */
    fun decode(packet: ByteArray, sink: (ShortArray, Int) -> Unit) {
        val input = codec.dequeueInputBuffer(10_000)
        if (input >= 0) {
            val buffer = codec.getInputBuffer(input) ?: return
            buffer.clear()
            val size = minOf(packet.size, buffer.remaining())
            buffer.put(packet, 0, size)
            codec.queueInputBuffer(input, 0, size, timeUs, 0)
            timeUs += 10_000
        }
        while (true) {
            val output = codec.dequeueOutputBuffer(info, 0)
            if (output < 0) break
            val buffer = codec.getOutputBuffer(output)
            if (buffer != null && info.size > 0) {
                buffer.position(info.offset)
                buffer.limit(info.offset + info.size)
                val shortBuffer = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                val count = shortBuffer.remaining()
                if (shorts.size < count) shorts = ShortArray(count)
                shortBuffer.get(shorts, 0, count)
                sink(shorts, count)
            }
            codec.releaseOutputBuffer(output, false)
        }
    }

    fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
    }
}
