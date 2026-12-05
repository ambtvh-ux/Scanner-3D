package com.scanner3d.core.fusion

/** Imagem de profundidade em milímetros (formato DEPTH16 do ARCore), 0 = sem dado. */
class DepthFrame(val width: Int, val height: Int, val depthMm: ShortArray) {
    init { require(depthMm.size == width * height) }
    fun depthMetersAt(u: Int, v: Int): Float = (depthMm[v * width + u].toInt() and 0xFFFF) / 1000f
}

/** Intrínsecos pinhole em pixels, já na resolução da imagem de profundidade. */
data class Intrinsics(val fx: Float, val fy: Float, val cx: Float, val cy: Float)
