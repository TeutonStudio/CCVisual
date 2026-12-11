package dev.teutonstudio.ccvisual.graph

import kotlin.math.min

data class GraphRect(val x: Double, val y: Double, val width: Double, val height: Double)
data class GraphViewportTransform(val zoom: Double, val panX: Double, val panY: Double)

/** Pure viewport calculation shared by the client and layout tests. */
object GraphViewportFitter {
    fun fit(
        rectangles: List<GraphRect>,
        viewportWidth: Double,
        viewportHeight: Double,
        padding: Double = 24.0,
        minZoom: Double = 0.08,
        maxZoom: Double = 1.25,
    ): GraphViewportTransform {
        if (rectangles.isEmpty()) return GraphViewportTransform(1.0, 0.0, 0.0)
        val minX = rectangles.minOf { it.x }
        val minY = rectangles.minOf { it.y }
        val maxX = rectangles.maxOf { it.x + it.width }
        val maxY = rectangles.maxOf { it.y + it.height }
        val contentWidth = (maxX - minX).coerceAtLeast(1.0)
        val contentHeight = (maxY - minY).coerceAtLeast(1.0)
        val usableWidth = (viewportWidth - padding * 2.0).coerceAtLeast(1.0)
        val usableHeight = (viewportHeight - padding * 2.0).coerceAtLeast(1.0)
        val zoom = min(usableWidth / contentWidth, usableHeight / contentHeight).coerceIn(minZoom, maxZoom)
        val panX = viewportWidth / 2.0 - zoom * (minX + maxX) / 2.0
        val panY = viewportHeight / 2.0 - zoom * (minY + maxY) / 2.0
        return GraphViewportTransform(zoom, panX, panY)
    }
}
