package dev.abdus.apps.shimmer.p3

import kotlin.math.abs

/** One asset and decoder; smart 1–2 draws or 1–3 extra copies, never another queue item. */
object AutoCopyLayout {
    fun matrices(transform: ImageTransform, width: Int, height: Int, viewWidth: Int, viewHeight: Int,
                 enabled: Boolean, extraCopies: Int = 0): List<FloatArray> {
        val original = TransformMath.foregroundMvp(transform, width, height, viewWidth, viewHeight)
        if (!enabled || width <= 0 || height <= 0 || viewWidth <= 0 || viewHeight <= 0) return listOf(original)
        val rotation = normalizeDegrees(transform.rotationDegrees)
        val quarter = (rotation / 90f).toInt()
        if (abs(rotation - quarter * 90f) > .01f) return listOf(original)
        val orientedWidth = if (abs(quarter) % 2 == 0) width else height
        val orientedHeight = if (abs(quarter) % 2 == 0) height else width
        if (extraCopies > 0) {
            val count = extraCopies.coerceIn(1, 3) + 1
            val vertical = orientedWidth.toFloat() / orientedHeight >= viewWidth.toFloat() / viewHeight
            val matrix = TransformMath.foregroundMvp(transform.copy(fitMode = FitMode.CONTAIN, userScale = 1f),
                width, height, viewWidth, viewHeight)
            val halfX = abs(matrix[0]) + abs(matrix[4])
            val halfY = abs(matrix[1]) + abs(matrix[5])
            val scale = minOf(1f / (halfX * if (vertical) 1 else count),
                1f / (halfY * if (vertical) count else 1)) * transform.userScale
            for (index in listOf(0, 1, 4, 5)) matrix[index] *= scale
            val half = if (vertical) halfY * scale else halfX * scale
            val translation = if (vertical) 13 else 12
            return List(count) { index -> matrix.copyOf().apply { this[translation] += (count - 1 - index * 2) * half } }
        }
        val mode = SmartFit.choose(orientedWidth, orientedHeight, viewWidth, viewHeight)
        val matrix = TransformMath.foregroundMvp(transform.copy(fitMode = mode), width, height, viewWidth, viewHeight)
        val vertical = orientedWidth >= orientedHeight
        val half = if (vertical) abs(matrix[1]) + abs(matrix[5]) else abs(matrix[0]) + abs(matrix[4])
        if (!half.isFinite() || half >= .995f || half <= 0f) return listOf(matrix)
        val first = matrix.copyOf(); val second = matrix.copyOf()
        val translation = if (vertical) 13 else 12
        first[translation] += half
        second[translation] -= half
        return listOf(first, second)
    }

    fun coversViewport(matrices: List<FloatArray>): Boolean {
        val maps = matrices.mapNotNull(TransformMath::clipToQuad)
        return listOf(-1f to -1f, -1f to 1f, 1f to -1f, 1f to 1f).all { (x, y) ->
            maps.any { m -> abs(m[0] * x + m[3] * y + m[6]) <= 1.001f && abs(m[1] * x + m[4] * y + m[7]) <= 1.001f }
        }
    }
}
