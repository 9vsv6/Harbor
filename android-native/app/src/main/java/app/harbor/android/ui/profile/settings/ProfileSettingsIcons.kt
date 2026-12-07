package app.harbor.android.ui.profile.settings

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.harbor.android.ui.HarborColors

/** Lucide paths used by PC profile-settings.tsx and customization/about-editor.tsx. */
@Composable
internal fun SettingsIcon(name: String, description: String? = null, size: Dp = 16.dp, tint: Color = HarborColors.InkSubtle) {
    val vector = remember(name) {
        val paths = when (name) {
            "Bold" -> listOf("M6 12h9a4 4 0 0 1 0 8H6z", "M6 4h8a4 4 0 0 1 0 8H6z")
            "Italic" -> listOf("M19 4h-9", "M14 20H5", "M15 4 9 20")
            "Underline" -> listOf("M6 3v7a6 6 0 0 0 12 0V3", "M4 21h16")
            "Strikethrough" -> listOf("M16 4H9a3 3 0 0 0-2.12 5.12", "M4 12h16", "M17.12 14.88A3 3 0 0 1 15 20H8")
            "Quote" -> listOf("M3 21c3 0 7-4 7-11V3H3v7h7", "M14 21c3 0 7-4 7-11V3h-7v7h7")
            "Code" -> listOf("m16 18 6-6-6-6", "m8 6-6 6 6 6")
            "List" -> listOf("M8 6h13", "M8 12h13", "M8 18h13", "M3 6h.01", "M3 12h.01", "M3 18h.01")
            "Link" -> listOf("M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71", "M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71")
            "Image", "Upload photo" -> listOf("M3 3h18v18H3z", "m21 15-5-5L5 21", "M10 8a2 2 0 1 1-4 0a2 2 0 0 1 4 0")
            "YouTube" -> listOf("M2.5 7.1a2.5 2.5 0 0 1 1.7-1.8c2-.6 13.6-.6 15.6 0a2.5 2.5 0 0 1 1.7 1.8c.7 2.4.7 7.4 0 9.8a2.5 2.5 0 0 1-1.7 1.8c-2 .6-13.6.6-15.6 0a2.5 2.5 0 0 1-1.7-1.8c-.7-2.4-.7-7.4 0-9.8Z", "m10 9 5 3-5 3z")
            "Spotify" -> listOf("M9 18V5l12-2v13", "M9 18a3 3 0 1 1-6 0a3 3 0 0 1 6 0", "M21 16a3 3 0 1 1-6 0a3 3 0 0 1 6 0")
            "Preview", "Eye" -> listOf("M2 12s3-7 10-7 10 7 10 7-3 7-10 7S2 12 2 12Z", "M15 12a3 3 0 1 1-6 0a3 3 0 0 1 6 0")
            "Edit" -> listOf("m16 3 5 5-13 13H3v-5Z", "m14 5 5 5")
            "Friends", "Friends only" -> listOf("M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2", "M13 7a4 4 0 1 1-8 0a4 4 0 0 1 8 0", "M22 21v-2a4 4 0 0 0-3-3.87", "M16 3.13a4 4 0 0 1 0 7.75")
            "Only me" -> listOf("M3 11h18v11H3z", "M7 11V7a5 5 0 0 1 10 0v4")
            "Everyone", "Globe" -> listOf("M22 12a10 10 0 1 1-20 0a10 10 0 0 1 20 0", "M2 12h20", "M12 2a17 17 0 0 1 0 20a17 17 0 0 1 0-20")
            "Customize" -> listOf("M12 22a10 10 0 1 1 10-10c0 2-2 3-4 3h-2a2 2 0 0 0-2 2c0 1 1 1.5 1 2.5S14 22 12 22Z", "M7.5 10h.01", "M10 6.5h.01", "M14 6.5h.01", "M17 10h.01")
            "Arrange" -> listOf("M3 3h7v7H3z", "M14 3h7v7h-7z", "M3 14h7v7H3z", "M14 14h7v7h-7z")
            "Upload" -> listOf("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", "m17 8-5-5-5 5", "M12 3v12")
            "Up" -> listOf("m18 15-6-6-6 6")
            "Down" -> listOf("m6 9 6 6 6-6")
            "Back" -> listOf("m12 19-7-7 7-7", "M5 12h14")
            "Close", "Remove", "Cancel" -> listOf("m18 6-12 12", "m6 6 12 12")
            else -> listOf("m20 6-11 11-5-5")
        }
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { addPath(PathParser().parsePathString(it).toNodes(), fill = null,
                stroke = SolidColor(Color.White), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
        }.build()
    }
    Icon(vector, description, Modifier.size(size), tint = tint)
}
