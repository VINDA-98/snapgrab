package com.vinda98.ytdlp.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Lucide 风格线性图标,统一 stroke 2 / 24dp。
 * 路径数据与设计稿 SVG symbol 同源,经 PathParser 解析为矢量节点;
 * polyline/line 折算为 M/L 指令,circle 折算为双圆弧。
 */
object AppIcons {

    private fun icon(name: String, vararg data: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp, defaultHeight = 24.dp,
            viewportWidth = 24f, viewportHeight = 24f,
        ).apply {
            data.forEach { d ->
                addPath(
                    pathData = PathParser().parsePathString(d).toNodes(),
                    fill = null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r} $cy a$r $r 0 1 0 ${2 * r} 0 a$r $r 0 1 0 ${-2 * r} 0"

    private fun rect(x: Float, y: Float, w: Float, h: Float) =
        "M$x $y H${x + w} V${y + h} H$x Z"

    val Download by lazy {
        icon(
            "Download",
            "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4",
            "M7 10 L12 15 L17 10",
            "M12 15 L12 3",
        )
    }

    val Tasks by lazy {
        icon(
            "Tasks",
            "m3 17 2 2 4-4", "m3 12 2 2 4-4",
            "M13 6h8", "M13 12h8", "M13 17h8",
        )
    }

    val Folder by lazy {
        icon(
            "Folder",
            "M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z",
        )
    }

    val Settings by lazy {
        icon(
            "Settings",
            "M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z",
            circle(12f, 12f, 3f),
        )
    }

    val Chevron by lazy { icon("Chevron", "m9 18 6-6-6-6") }

    val Link by lazy {
        icon(
            "Link",
            "M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71",
            "M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71",
        )
    }

    val Play by lazy { icon("Play", "M6 3 L20 12 L6 21 Z") }

    val Music by lazy {
        icon("Music", "M9 18V5l12-2v13", circle(6f, 18f, 3f), circle(18f, 16f, 3f))
    }

    val Share by lazy {
        icon(
            "Share",
            "M4 12v8a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-8",
            "M16 6 L12 2 L8 6",
            "M12 2 L12 15",
        )
    }

    val Trash by lazy {
        icon("Trash", "M3 6h18", "M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6", rect(8f, 2f, 8f, 4f))
    }

    val X by lazy { icon("X", "M18 6 6 18", "m6 6 12 12") }

    val Check by lazy { icon("Check", "M20 6 9 17 4 12") }

    val Refresh by lazy {
        icon("Refresh", "M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8", "M21 3v5h-5")
    }

    val Plus by lazy { icon("Plus", "M5 12h14", "M12 5v14") }

    val Pause by lazy { icon("Pause", rect(6f, 4f, 4f, 16f), rect(14f, 4f, 4f, 16f)) }

    val More by lazy {
        icon("More", circle(5f, 12f, 1.6f), circle(12f, 12f, 1.6f), circle(19f, 12f, 1.6f))
    }
}
