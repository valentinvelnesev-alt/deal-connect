package com.dealands.connect.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dealands.connect.model.AppModel
import com.dealands.connect.model.tr
import com.dealands.connect.vpn.TunnelPhase

@Composable
fun WelcomeScreen(model: AppModel, edges: Edges, scan: () -> Unit) {
    val p = ink
    val loading = model.isLoading
    val links = LocalUriHandler.current
    OrbitPage(
        edges,
        orbit = { Orbit(if (loading) Pose.Loading else Pose.Wave, emptyList(), null, 0f, if (loading) TunnelPhase.Connecting else TunnelPhase.Off) },
        status = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FitWords(if (loading) tr("Загружаем серверы", "Loading servers") else tr("Вставьте подписку", "Add your subscription"), display(23, p.ink), center = true)
                val problem = model.problem
                Words(
                    problem ?: tr("Скопируйте ссылку в личном кабинете или в\u00A0боте и вставьте её сюда", "Copy the link from your account or the bot and paste it here"),
                    text(16, if (problem == null) p.ink2 else p.danger, FontWeight.Medium),
                    Modifier.padding(horizontal = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }, center = true,
                )
            }
        },
        controls = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Field(model, !loading, scan)
                Box(Modifier.fillMaxWidth().press { links.open(Links.CABINET) }.heightIn(min = 54.dp), contentAlignment = Alignment.Center) {
                    Words(tr("Открыть личный кабинет", "Open your account"), text(15, p.accent), center = true)
                }
            }
        },
    )
}

@Composable
private fun Field(model: AppModel, enabled: Boolean, scan: () -> Unit) {
    val hint = tr("Ссылка подписки", "Subscription link")
    val p = ink
    var value by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    fun add(text: String) {
        focus.clearFocus()
        model.add(text)
    }
    Row(
        Modifier.fillMaxWidth().glass().heightIn(min = if (LocalCompact.current) 62.dp else 70.dp).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.press(enabled, onClick = scan).semantics { contentDescription = tr("Сканировать QR-код", "Scan a QR code") }.size(48.dp).background(p.chip, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Glyph(Icon.Qr, p.accent, 22.dp) }
        BasicTextField(
            value, { value = it }, Modifier.weight(1f).semantics { contentDescription = hint }, enabled,
            textStyle = text(16, p.ink, FontWeight.Medium), singleLine = true, cursorBrush = SolidColor(Helmet.high),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onGo = { add(value) }),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Words(hint, text(16, p.ink3, FontWeight.Medium), lines = 1)
                    field()
                }
            },
        )
        if (value.isEmpty()) Box(
            Modifier.press(enabled) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val copied = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                value = copied.take(2000)
                add(copied)
            }.background(Helmet.brush, Pill).heightIn(min = 50.dp).padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) { Words(tr("Вставить", "Paste"), text(15, Color.White), lines = 1) }
        else Box(
            Modifier.press(enabled) { add(value) }.semantics { contentDescription = tr("Добавить подписку", "Add subscription") }.size(50.dp).background(Helmet.brush, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Glyph(Icon.Next, Color.White, 22.dp, 2.6f) }
    }
}
