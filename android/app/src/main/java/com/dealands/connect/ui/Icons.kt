package com.dealands.connect.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Значки одной толщины на сетке 24×24. */
enum class Icon(internal val data: String, internal val filled: Boolean = false) {
    Power("M12 3.5v8M7.2 6.6a7.6 7.6 0 1 0 9.6 0"),
    Planet("M12 5.2a6.8 6.8 0 1 1 0 13.6a6.8 6.8 0 1 1 0-13.6M5.6 9.9C3 12.6 1.7 15 2.5 16.2c1.2 1.8 6.4.3 11.700-3.400S22.700 9.500 21.500 7.700c-.7-1.100-3-.9-5.900.2"),
    Servers("M5.500 4h13a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2M5.500 13h13a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2M7.500 7.500h.01M7.500 16.500h.01M11.500 7.500h5M11.500 16.500h5"),
    Person("M12 4a4 4 0 1 1 0 8a4 4 0 1 1 0-8M4.500 20.200c.8-3.500 3.800-5.200 7.500-5.200s6.700 1.700 7.500 5.200"),
    Forward("M9.500 5.500l6.500 6.500l-6.500 6.500"),
    Outside("M7.500 16.500l9-9M9 7.500h7.500V15"),
    Next("M5 12h14M13 6l6 6l-6 6"),
    Down("M12 5v14M6 13l6 6l6-6"),
    Up("M12 19V5M6 11l6-6l6 6"),
    Check("M5.500 12.500l4.300 4.300l8.700-9.300"),
    Refresh("M19.500 12a7.500 7.500 0 1 1-2.300-5.400M19.500 3.500v4.200h-4.200"),
    Gauge("M4.600 17.500a9 9 0 1 1 14.800 0M12 14l4-5"),
    Link("M10 14.200a4 4 0 0 0 5.700 0l3.100-3.100a4 4 0 0 0-5.700-5.700l-1.200 1.200M14 9.800a4 4 0 0 0-5.700 0l-3.100 3.100a4 4 0 0 0 5.700 5.700l1.200-1.200"),
    Back("M9 6L4.500 10.500L9 15M5 10.500h9a5 5 0 0 1 0 10h-3"),
    Left("M14.500 5.500L8 12l6.500 6.500"),
    Close("M6.500 6.500l11 11M17.500 6.500l-11 11"),
    Plus("M12 5v14M5 12h14"),
    Sliders("M4 7h8.800M17.200 7H20M4 17h2.800M11.200 17H20M15 4.800a2.200 2.200 0 1 1 0 4.400a2.200 2.200 0 1 1 0-4.400M9 14.800a2.200 2.200 0 1 1 0 4.400a2.200 2.200 0 1 1 0-4.400"),
    Route("M6 15.800a2.200 2.200 0 1 1 0 4.400a2.200 2.200 0 1 1 0-4.400M18 3.800a2.200 2.200 0 1 1 0 4.400a2.200 2.200 0 1 1 0-4.400M8.200 18H15a3 3 0 0 0 0-6H9a3 3 0 0 1 0-6h6.800"),
    Apps("M5.500 4h3.500a1.500 1.500 0 0 1 1.500 1.500v3.500a1.500 1.500 0 0 1-1.500 1.500H5.500a1.500 1.500 0 0 1-1.500-1.500V5.500a1.500 1.500 0 0 1 1.500-1.500M15 4h3.500a1.500 1.500 0 0 1 1.500 1.500v3.500a1.500 1.500 0 0 1-1.500 1.500H15a1.500 1.500 0 0 1-1.500-1.500V5.500a1.500 1.500 0 0 1 1.500-1.500M5.500 13.500h3.500a1.500 1.500 0 0 1 1.500 1.500v3.500a1.500 1.500 0 0 1-1.500 1.500H5.500a1.500 1.500 0 0 1-1.500-1.500V15a1.500 1.500 0 0 1 1.500-1.500M15 13.500h3.500a1.500 1.500 0 0 1 1.500 1.500v3.500a1.500 1.500 0 0 1-1.500 1.500H15a1.500 1.500 0 0 1-1.500-1.500V15a1.500 1.500 0 0 1 1.500-1.500"),
    Look("M3.500 18.500L8.500 6l5 12.500M5.300 14h6.400M15 18.500l2.800-7l2.700 7M16 16h3.600"),
    Bell("M6 16V11a6 6 0 0 1 12 0v5l1.500 2h-15zM10 21h4"),
    Chart("M5 20v-6M12 20V5M19 20v-10"),
    Log("M6.500 3.500H14L19 8.500v10.500a1.500 1.500 0 0 1-1.500 1.500h-11a1.500 1.500 0 0 1-1.500-1.500V5a1.500 1.500 0 0 1 1.500-1.500M8.500 12h7M8.500 16h5"),
    Badge("M5.500 6h13a1.500 1.500 0 0 1 1.500 1.500v9a1.500 1.500 0 0 1-1.500 1.500h-13a1.500 1.500 0 0 1-1.500-1.500v-9a1.500 1.500 0 0 1 1.500-1.500M8 12h.01M11.500 10.500h5M11.500 13.500h3"),
    Info("M12 3.500a8.500 8.500 0 1 1 0 17a8.500 8.500 0 1 1 0-17M12 11.500v4.500M12 8h.01"),
    Trash("M5 7h14M9.500 7V4.500h5V7M7 7l.8 12.500h8.400L17 7M10.500 11v5M13.500 11v5"),
    Qr("M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2.500v2.500M20 14v.01M17.500 20H20v-2.500M14 20v-.01"),
    Copy("M10 9h8.500a1 1 0 0 1 1 1v9.500a1 1 0 0 1-1 1H10a1 1 0 0 1-1-1V10a1 1 0 0 1 1-1M15 9V4.500a1 1 0 0 0-1-1H5.500a1 1 0 0 0-1 1V14a1 1 0 0 0 1 1H9"),
    Share("M12 15V4M8 7.500l4-4l4 4M7 11.500H5.500v9h13v-9H17"),
    Search("M11 4a7 7 0 1 1 0 14a7 7 0 1 1 0-14M16.200 16.200L20.500 20.500"),
    Phone("M8.500 3h7a1.500 1.500 0 0 1 1.500 1.500v15a1.500 1.500 0 0 1-1.500 1.500h-7a1.500 1.500 0 0 1-1.500-1.500v-15a1.500 1.500 0 0 1 1.500-1.500M11 18h2"),
    Mail("M5 6h14a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1M4.500 7L12 13l7.500-6"),
    Channel("M20.500 4.500L3.500 11l5.500 2.500L18 18.500zM9 13.500v5.500l3-3.700M9 13.500l11.500-9"),
    Chat("M5.500 5h13a1.500 1.500 0 0 1 1.500 1.500v8a1.500 1.500 0 0 1-1.500 1.500H12l-4.500 4v-4h-2a1.500 1.500 0 0 1-1.500-1.500v-8a1.500 1.500 0 0 1 1.500-1.500"),
    Shield("M12 3.500l7 2.500v5.500c0 4.500-3 7.500-7 9c-4-1.500-7-4.500-7-9V6z"),
    Import("M12 4v11M8 11.500l4 4l4-4M5 20h14"),
    Edit("M4.500 19.500l1-4L16 5l3 3L8.500 18.500z"),
    Picture("M5 5h14a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1M4 16l5-5l4.500 4.500l2-2L20 17M15.500 9h.01"),
    Bolt("M13.500 2.500L5 13.500h6L10 21.500L19 10h-6.200z", filled = true),
}

@Composable
fun Glyph(icon: Icon, color: Color, size: Dp = 22.dp, weight: Float = 2.2f, modifier: Modifier = Modifier) {
    Spacer(modifier.size(size).drawWithCache {
        val path: Path = PathParser().parsePathString(icon.data).toPath()
        val stroke = Stroke(weight, cap = StrokeCap.Round, join = StrokeJoin.Round)
        onDrawBehind {
            scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                if (icon.filled) drawPath(path, color) else drawPath(path, color, style = stroke)
            }
        }
    })
}
