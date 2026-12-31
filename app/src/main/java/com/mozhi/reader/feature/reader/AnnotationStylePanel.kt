package com.mozhi.reader.feature.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mozhi.reader.core.database.entity.AnnotationColors
import com.mozhi.reader.core.database.entity.AnnotationStyle
import com.mozhi.reader.feature.reader.render.AnnotationInk
import com.mozhi.reader.ui.components.NoteStyleColorPalette
import java.util.Locale


/** 划线本色 → Compose Color；面板与正文渲染共用 AnnotationInk，保证所见即所得。 */
internal fun annotationSolidColor(colorTag: String, palette: ReaderPalette): Color =
    Color(AnnotationInk.solidColor(colorTag, palette.isDark, palette.accent.toArgb()))

/**
 * 样式微调条：上排三样式、下排四预设色 + 自定义调色。即划即改浮条与讨论串头部共用；
 * 点击即回调，由调用方实时写库。自定义色以 "#RRGGBB" 存进 colorTag。
 */
@Composable
internal fun AnnotationStylePanel(
    selectedStyle: AnnotationStyle,
    selectedColor: String,
    palette: ReaderPalette,
    onChange: (AnnotationStyle, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var pickerOpen by remember { mutableStateOf(false) }
    val customActive = selectedColor.startsWith("#")
    Column(
        modifier = modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnnotationStyle.entries.forEach { style ->
                StyleSample(
                    style = style,
                    colorTag = selectedColor,
                    selected = style == selectedStyle,
                    palette = palette,
                    onClick = { onChange(style, selectedColor) }
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnnotationColors.ALL.forEach { tag ->
                val color = annotationSolidColor(tag, palette)
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(color.copy(alpha = 0.9f))
                        .border(
                            width = if (tag == selectedColor) 2.dp else 0.dp,
                            color = if (tag == selectedColor) palette.onBackground else Color.Transparent,
                            shape = CircleShape
                        )
                        .clickable { onChange(selectedStyle, tag) }
                )
            }
            // 自定义调色：未启用时是描边取色器图标，启用后显示当前自定义色
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(
                        if (customActive) {
                            annotationSolidColor(selectedColor, palette).copy(alpha = 0.9f)
                        } else {
                            Color.Transparent
                        }
                    )
                    .border(
                        width = if (customActive) 2.dp else 1.dp,
                        color = if (customActive) palette.onBackground else palette.glassBorder,
                        shape = CircleShape
                    )
                    .clickable { pickerOpen = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.Colorize,
                    contentDescription = "自定义划线颜色",
                    tint = if (customActive) palette.background else palette.muted,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
    if (pickerOpen) {
        InkColorPickerDialog(
            initial = annotationSolidColor(selectedColor, palette),
            onDismiss = { pickerOpen = false },
            onConfirm = { hex ->
                pickerOpen = false
                onChange(selectedStyle, hex)
            }
        )
    }
}

/** 与外观、排版页共用笔记软件式色板；确认回调 "#RRGGBB"。 */
@Composable
private fun InkColorPickerDialog(
    initial: Color,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var preview by remember { mutableStateOf(initial) }
    val hex = String.format(Locale.ROOT, "#%06X", preview.toArgb() and 0x00FFFFFF)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义划线颜色") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NoteStyleColorPalette(
                    color = preview,
                    onColorChange = { preview = it }
                )
                Text(
                    "荧光会自动降透明度垫在文字下方，直线与波浪使用原色。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(hex) }) { Text("使用") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 单个样式示例：以「文字」实绘该样式，选中态加边框。 */
@Composable
private fun StyleSample(
    style: AnnotationStyle,
    colorTag: String,
    selected: Boolean,
    palette: ReaderPalette,
    onClick: () -> Unit
) {
    val solid = annotationSolidColor(colorTag, palette)
    val label = when (style) {
        AnnotationStyle.HIGHLIGHT -> "荧光"
        AnnotationStyle.UNDERLINE -> "直线"
        AnnotationStyle.WAVY -> "波浪"
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) palette.accentContainer.copy(alpha = 0.5f) else Color.Transparent,
        contentColor = palette.onBackground,
        border = BorderStroke(1.dp, if (selected) palette.accent else palette.glassBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = "文字",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.drawBehind {
                    when (style) {
                        AnnotationStyle.HIGHLIGHT -> drawRoundRect(
                            color = solid.copy(alpha = if (palette.isDark) 0.20f else 0.28f),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
                        )
                        AnnotationStyle.UNDERLINE -> drawLine(
                            color = solid,
                            start = Offset(0f, size.height - 1.dp.toPx()),
                            end = Offset(size.width, size.height - 1.dp.toPx()),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        AnnotationStyle.WAVY -> {
                            val amplitude = 1.6.dp.toPx()
                            val baseY = size.height - amplitude
                            val segments = AnnotationInk.wavySegments(size.width, 8.dp.toPx())
                            if (segments > 0) {
                                val path = Path()
                                val step = size.width / segments
                                path.moveTo(0f, baseY)
                                var up = true
                                var x = 0f
                                repeat(segments) {
                                    val controlY = if (up) baseY - amplitude else baseY + amplitude
                                    path.quadraticTo(x + step / 2f, controlY, x + step, baseY)
                                    x += step
                                    up = !up
                                }
                                drawPath(path, solid, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
                            }
                        }
                    }
                }
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = palette.muted
            )
        }
    }
}
