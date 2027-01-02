import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import types.PreviewAspectRatio
import types.PreviewRotation
import kotlin.math.roundToInt

/** Renders the native preview owned by [scope]. */
@Composable
fun CameraPreviewScreen(
    scope: CameraPreviewScope,
    modifier: Modifier = Modifier,
) {
    val state by scope.state.collectAsStateWithLifecycle()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        CameraPreviewViewport(
            aspectRatio = state.previewAspectRatio,
            rotation = state.previewRotation,
        ) {
            CameraPreviewContent(
                controller = scope.controller,
                modifier = Modifier.fillMaxSize(),
                mirrorPreview = state.mirrorPreview,
                previewScale = state.previewScale,
                previewRotation = state.previewRotation,
            )
        }
    }
}

/**
 * Centers a preview viewport inside the available space.
 *
 * A fixed [PreviewAspectRatio] sizes the viewport to that ratio (swapped for quarter turns of
 * [rotation]), leaving black bars around it. The preview content is measured with swapped
 * dimensions for quarter turns so rotating it clockwise covers the viewport exactly.
 */
@Composable
private fun CameraPreviewViewport(
    aspectRatio: PreviewAspectRatio,
    rotation: PreviewRotation,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(
        modifier = modifier.clipToBounds(),
        content = content,
    ) { measurables, constraints ->
        val availableWidth = (if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth)
            .coerceAtLeast(0)
        val availableHeight = (if (constraints.hasBoundedHeight) constraints.maxHeight else constraints.minHeight)
            .coerceAtLeast(0)

        val ratio = aspectRatio.displayRatio(rotation)
        var viewportWidth = availableWidth
        var viewportHeight = availableHeight
        if (ratio != null && ratio > 0f && availableWidth > 0 && availableHeight > 0) {
            if (availableWidth.toFloat() / availableHeight > ratio) {
                viewportHeight = availableHeight
                viewportWidth = (availableHeight * ratio).roundToInt().coerceIn(1, availableWidth)
            } else {
                viewportWidth = availableWidth
                viewportHeight = (availableWidth / ratio).roundToInt().coerceIn(1, availableHeight)
            }
        }

        val quarterTurn = rotation.isQuarterTurn
        val childWidth = if (quarterTurn) viewportHeight else viewportWidth
        val childHeight = if (quarterTurn) viewportWidth else viewportHeight
        val placeables = measurables.map { measurable ->
            measurable.measure(Constraints.fixed(childWidth, childHeight))
        }

        layout(viewportWidth, viewportHeight) {
            val offsetX = (viewportWidth - childWidth) / 2
            val offsetY = (viewportHeight - childHeight) / 2
            placeables.forEach { placeable -> placeable.place(offsetX, offsetY) }
        }
    }
}
