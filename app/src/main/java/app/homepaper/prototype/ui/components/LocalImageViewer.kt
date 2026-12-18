package app.homepaper.prototype.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.homepaper.prototype.data.media.InternalImageStorage
import app.homepaper.prototype.domain.parser.OcrBox
import app.homepaper.prototype.domain.parser.OcrLineToken
import kotlin.math.hypot

@Composable
fun LocalDocumentImage(
    filePath: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    maxDimensionPx: Int = 900,
    contentScale: ContentScale = ContentScale.Crop,
) {
    var bitmap by remember(filePath, maxDimensionPx) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(filePath, maxDimensionPx) {
        bitmap = InternalImageStorage.loadBitmap(filePath, maxDimensionPx)
    }

    val current = bitmap
    if (current != null && !current.isRecycled) {
        Image(
            bitmap = current.asImageBitmap(),
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale,
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Image,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Displays an original document page fitted cleanly inside its container with:
 * - High-contrast highlight box for the currently inspected candidate
 * - Optional interactive OCR line overlays allowing the user to tap any text span on the paper
 *   to assign it to a category/date/value when auto-extraction missed or misclassified it.
 */
@Composable
fun HighlightedDocumentImage(
    filePath: String,
    contentDescription: String,
    highlightBox: OcrBox?,
    ocrLines: List<OcrLineToken>,
    showAllTokens: Boolean,
    onTokenTapped: (OcrLineToken) -> Unit,
    onImageTapped: () -> Unit,
    modifier: Modifier = Modifier,
    maxDimensionPx: Int = 1400,
) {
    var bitmap by remember(filePath, maxDimensionPx) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(filePath, maxDimensionPx) {
        bitmap = InternalImageStorage.loadBitmap(filePath, maxDimensionPx)
    }

    val current = bitmap
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val containerW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val containerH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        if (current != null && !current.isRecycled) {
            val bmpW = current.width.toFloat().coerceAtLeast(1f)
            val bmpH = current.height.toFloat().coerceAtLeast(1f)
            val scale = minOf(containerW / bmpW, containerH / bmpH)
            val drawnW = bmpW * scale
            val drawnH = bmpH * scale
            val offsetX = (containerW - drawnW) / 2f
            val offsetY = (containerH - drawnH) / 2f

            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(ocrLines, showAllTokens, offsetX, offsetY, drawnW, drawnH) {
                        detectTapGestures { tapOffset ->
                            if (!showAllTokens || ocrLines.isEmpty()) {
                                onImageTapped()
                                return@detectTapGestures
                            }
                            val nx = ((tapOffset.x - offsetX) / drawnW)
                            val ny = ((tapOffset.y - offsetY) / drawnH)
                            if (nx !in -0.02f..1.02f || ny !in -0.02f..1.02f) {
                                onImageTapped()
                                return@detectTapGestures
                            }
                            val hit = findTappedToken(nx, ny, ocrLines)
                            if (hit != null) {
                                onTokenTapped(hit)
                            } else {
                                onImageTapped()
                            }
                        }
                    },
            ) {
                val tokenStrokeWidth = 1.2.dp.toPx()
                val activeStrokeWidth = 2.6.dp.toPx()

                if (showAllTokens) {
                    for (line in ocrLines) {
                        val b = line.box ?: continue
                        if (!b.isValid) continue
                        val rectLeft = offsetX + b.left * drawnW
                        val rectTop = offsetY + b.top * drawnH
                        val rectW = b.width * drawnW
                        val rectH = b.height * drawnH
                        drawRect(
                            color = Color(0x2200796B),
                            topLeft = Offset(rectLeft, rectTop),
                            size = Size(rectW, rectH),
                        )
                        drawRect(
                            color = Color(0xAA00695C),
                            topLeft = Offset(rectLeft, rectTop),
                            size = Size(rectW, rectH),
                            style = Stroke(width = tokenStrokeWidth),
                        )
                    }
                }

                if (highlightBox != null && highlightBox.isValid) {
                    val pad = 4.dp.toPx()
                    val rectLeft = (offsetX + highlightBox.left * drawnW - pad).coerceAtLeast(offsetX)
                    val rectTop = (offsetY + highlightBox.top * drawnH - pad).coerceAtLeast(offsetY)
                    val rectRight = (offsetX + highlightBox.right * drawnW + pad).coerceAtMost(offsetX + drawnW)
                    val rectBottom = (offsetY + highlightBox.bottom * drawnH + pad).coerceAtMost(offsetY + drawnH)
                    val rectW = (rectRight - rectLeft).coerceAtLeast(4f)
                    val rectH = (rectBottom - rectTop).coerceAtLeast(4f)

                    drawRect(
                        color = Color(0x4DFFAB00),
                        topLeft = Offset(rectLeft, rectTop),
                        size = Size(rectW, rectH),
                    )
                    drawRect(
                        color = Color(0xFFE65100),
                        topLeft = Offset(rectLeft, rectTop),
                        size = Size(rectW, rectH),
                        style = Stroke(width = activeStrokeWidth),
                    )
                }
            }
        } else {
            Icon(
                imageVector = Icons.Default.Image,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun findTappedToken(nx: Float, ny: Float, lines: List<OcrLineToken>): OcrLineToken? {
    val withBox = lines.filter { it.box?.isValid == true }
    if (withBox.isEmpty()) return null

    // 1. Direct hit (prefer smallest box if overlapping)
    val direct = withBox
        .filter { line ->
            val b = line.box!!
            nx in (b.left - 0.015f)..(b.right + 0.015f) &&
                ny in (b.top - 0.015f)..(b.bottom + 0.015f)
        }
        .minByOrNull { it.box!!.width * it.box!!.height }
    if (direct != null) return direct

    // 2. Nearest token within reasonable finger tolerance (6% normalized distance)
    val nearest = withBox.minByOrNull { line ->
        val b = line.box!!
        val cx = nx.coerceIn(b.left, b.right)
        val cy = ny.coerceIn(b.top, b.bottom)
        hypot((nx - cx).toDouble(), (ny - cy).toDouble())
    }
    if (nearest != null) {
        val b = nearest.box!!
        val cx = nx.coerceIn(b.left, b.right)
        val cy = ny.coerceIn(b.top, b.bottom)
        if (hypot((nx - cx).toDouble(), (ny - cy).toDouble()) <= 0.065) {
            return nearest
        }
    }
    return null
}

@Composable
fun ZoomableImageDialog(
    imagePaths: List<String>,
    initialIndex: Int = 0,
    highlightBox: OcrBox? = null,
    highlightPageIndex: Int = -1,
    onDismiss: () -> Unit,
) {
    if (imagePaths.isEmpty()) {
        onDismiss()
        return
    }
    var currentIndex by remember(imagePaths, initialIndex) {
        mutableIntStateOf(initialIndex.coerceIn(0, imagePaths.lastIndex))
    }
    var scale by remember(currentIndex) { mutableFloatStateOf(1f) }
    var offset by remember(currentIndex) { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF0E1413),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "原本拡大表示 (${currentIndex + 1} / ${imagePaths.size})",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            scale = 1f
                            offset = Offset.Zero
                        }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "倍率リセット",
                                tint = Color.White,
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "閉じる",
                                tint = Color.White,
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(currentIndex) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newScale = (scale * zoom).coerceIn(1f, 5f)
                                scale = newScale
                                offset = if (newScale > 1f) {
                                    Offset(
                                        x = (offset.x + pan.x).coerceIn(-1200f, 1200f),
                                        y = (offset.y + pan.y).coerceIn(-1200f, 1200f),
                                    )
                                } else {
                                    Offset.Zero
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val activeBox = if (currentIndex == highlightPageIndex) highlightBox else null
                    HighlightedDocumentImage(
                        filePath = imagePaths[currentIndex],
                        contentDescription = "原本ページ ${currentIndex + 1}",
                        highlightBox = activeBox,
                        ocrLines = emptyList(),
                        showAllTokens = false,
                        onTokenTapped = {},
                        onImageTapped = {},
                        maxDimensionPx = 2200,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y,
                            ),
                    )
                }

                if (imagePaths.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF182220))
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = { if (currentIndex > 0) currentIndex-- },
                            enabled = currentIndex > 0,
                        ) {
                            Text("前のページ", color = if (currentIndex > 0) Color.White else Color.Gray)
                        }
                        Surface(
                            shape = androidx.compose.ui.graphics.RectangleShape,
                            color = Color(0xFF283834),
                        ) {
                            Text(
                                text = "ピンチで拡大縮小できます",
                                color = Color.LightGray,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                        TextButton(
                            onClick = { if (currentIndex < imagePaths.lastIndex) currentIndex++ },
                            enabled = currentIndex < imagePaths.lastIndex,
                        ) {
                            Text(
                                "次のページ",
                                color = if (currentIndex < imagePaths.lastIndex) Color.White else Color.Gray,
                            )
                        }
                    }
                }
            }
        }
    }
}
