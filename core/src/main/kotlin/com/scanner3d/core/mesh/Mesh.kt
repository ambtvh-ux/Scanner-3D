package com.scanner3d.core.mesh

import kotlin.math.sqrt

/**
 * Malha triangular simples.
 * vertices: x,y,z intercalados (unidade definida por quem cria: o app usa metros).
 * indices: 3 índices por triângulo, ordem anti-horária vista de fora (normal para fora).
 */
class Mesh(val vertices: FloatArray, val indices: IntArray) {
    val vertexCount: Int get() = vertices.size / 3
    val triangleCount: Int get() = indices.size / 3

    fun faceNormal(t: Int): FloatArray {
        val a = indices[3 * t] * 3; val b = indices[3 * t + 1] * 3; val c = indices[3 * t + 2] * 3
        val ux = vertices[b] - vertices[a]; val uy = vertices[b + 1] - vertices[a + 1]; val uz = vertices[b + 2] - vertices[a + 2]
        val vx = vertices[c] - vertices[a]; val vy = vertices[c + 1] - vertices[a + 1]; val vz = vertices[c + 2] - vertices[a + 2]
        val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        return if (len > 0f) floatArrayOf(nx / len, ny / len, nz / len) else floatArrayOf(0f, 0f, 0f)
    }

    /** Volume com sinal (positivo se as normais apontam para fora e a malha é fechada). */
    fun signedVolume(): Double {
        var v = 0.0
        for (t in 0 until triangleCount) {
            val a = indices[3 * t] * 3; val b = indices[3 * t + 1] * 3; val c = indices[3 * t + 2] * 3
            val ax = vertices[a].toDouble(); val ay = vertices[a + 1].toDouble(); val az = vertices[a + 2].toDouble()
            val bx = vertices[b].toDouble(); val by = vertices[b + 1].toDouble(); val bz = vertices[b + 2].toDouble()
            val cx = vertices[c].toDouble(); val cy = vertices[c + 1].toDouble(); val cz = vertices[c + 2].toDouble()
            v += ax * (by * cz - bz * cy) - ay * (bx * cz - bz * cx) + az * (bx * cy - by * cx)
        }
        return v / 6.0
    }

    /**
     * Prepara a malha para impressão 3D:
     * - converte de metros para milímetros
     * - converte Y-para-cima (ARCore) em Z-para-cima (fatiadores)
     * - centraliza em X/Y e apoia a peça em Z = 0
     */
    fun toPrintSpace(metersToMm: Float = 1000f): Mesh {
        val out = FloatArray(vertices.size)
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        for (i in 0 until vertexCount) {
            val x = vertices[3 * i] * metersToMm
            val y = -vertices[3 * i + 2] * metersToMm // rotação de +90° em X: (x,y,z) -> (x,-z,y)
            val z = vertices[3 * i + 1] * metersToMm
            out[3 * i] = x; out[3 * i + 1] = y; out[3 * i + 2] = z
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z
        }
        if (vertexCount == 0) return Mesh(out, indices)
        val cx = (minX + maxX) / 2f; val cy = (minY + maxY) / 2f
        for (i in 0 until vertexCount) {
            out[3 * i] -= cx; out[3 * i + 1] -= cy; out[3 * i + 2] -= minZ
        }
        return Mesh(out, indices)
    }
}
