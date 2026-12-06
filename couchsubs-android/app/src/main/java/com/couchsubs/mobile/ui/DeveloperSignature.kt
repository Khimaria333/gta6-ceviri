// SPDX-License-Identifier: AGPL-3.0-only
// Vays Siti imzası: ana ekranın, Profil'in ve Ayarlar'ın en altında, içerik bittikten sonra.
package com.couchsubs.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

@Composable
fun DeveloperSignature() {
    Column(
        Modifier.fillMaxWidth().padding(top = Tokens.Space.screen, bottom = Tokens.Space.gap),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Tokens.Space.gap),
    ) {
        // Neon çizgi: logodaki mavi-pembe-mor geçiş.
        Box(
            Modifier.width(56.dp).height(2.dp).background(
                Brush.horizontalGradient(listOf(Tokens.Color.sky, Tokens.Color.accent, Tokens.Color.plum)),
                RoundedCornerShape(1.dp),
            )
        )
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = Tokens.Color.accentText, fontWeight = FontWeight.SemiBold)) { append("Cengiz Şenay") }
                append(" tarafından ivedilikle tasarlandı")
            },
            style = Tokens.Type.caption, color = Tokens.Color.secondary, textAlign = TextAlign.Center,
        )
    }
}
