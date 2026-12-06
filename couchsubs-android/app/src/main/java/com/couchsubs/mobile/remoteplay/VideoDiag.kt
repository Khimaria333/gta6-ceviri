// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.remoteplay

/**
 * Vays Siti: PS5 görüntüsünün telefondaki biçimi (Ayarlar'da gösterilir). "Renk yok" ise çeviri kutularının zemin rengi
 * oyundan alınamaz, gri tonla bulunur.
 */
object VideoDiag {
    @Volatile private var width = 0
    @Volatile private var height = 0
    @Volatile private var format = 0
    @Volatile private var chroma = false
    @Volatile private var frames = 0L

    fun update(width: Int, height: Int, format: Int, chroma: Boolean) {
        this.width = width; this.height = height; this.format = format; this.chroma = chroma
        frames++
    }

    fun line(): String =
        if (frames == 0L) "Görüntü renk bilgisi: henüz PS5 görüntüsü yok (oyunu başlatınca burada görünür)."
        else "Görüntü renk bilgisi: ${if (chroma) "VAR (kutular oyunun renklerini alır)" else "YOK (kutular gri tonla boyanır)"} · " +
            "biçim 0x${Integer.toHexString(format)} · ${width}x$height"
}
