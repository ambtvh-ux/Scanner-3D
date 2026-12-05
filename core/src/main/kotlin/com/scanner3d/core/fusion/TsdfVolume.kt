package com.scanner3d.core.fusion

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Volume TSDF (Truncated Signed Distance Function) em grade regular.
 * Funde vários quadros de profundidade + pose da câmera numa superfície única.
 *
 * Convenção de câmera do ARCore (Camera.getPose()): +X direita, +Y cima, -Z para frente,
 * alinhada à leitura da imagem do sensor (pixel u para a direita, v para baixo).
 */
class TsdfVolume(
    val nx: Int, val ny: Int, val nz: Int,
    val voxelSize: Float,
    /** canto mínimo do volume no mundo (metros) */
    val originX: Float, val originY: Float, val originZ: Float,
    val truncation: Float = voxelSize * 4f,
    private val maxWeight: Float = 64f,
    private val maxDepth: Float = 2.0f,
) {
    val tsdf = FloatArray(nx * ny * nz) { 1f }
    val weight = FloatArray(nx * ny * nz)
    /** true se o voxel já esteve escondido atrás de uma superfície medida (provável interior). */
    val occluded = BooleanArray(nx * ny * nz)

    fun index(i: Int, j: Int, k: Int) = (k * ny + j) * nx + i

    fun voxelCenter(i: Int, j: Int, k: Int) = floatArrayOf(
        originX + (i + 0.5f) * voxelSize, originY + (j + 0.5f) * voxelSize, originZ + (k + 0.5f) * voxelSize
    )

    /**
     * Integra um quadro.
     * @param cameraToWorld matriz 4x4 coluna-maior (como Pose.toMatrix do ARCore)
     */
    fun integrate(depth: DepthFrame, k: Intrinsics, cameraToWorld: FloatArray) {
        val m = cameraToWorld
        // Inversa de transformação rígida: R^T e -R^T t
        val r00 = m[0]; val r10 = m[1]; val r20 = m[2]
        val r01 = m[4]; val r11 = m[5]; val r21 = m[6]
        val r02 = m[8]; val r12 = m[9]; val r22 = m[10]
        val tx = m[12]; val ty = m[13]; val tz = m[14]
        val w = depth.width; val h = depth.height

        for (kk in 0 until nz) {
            val wz = originZ + (kk + 0.5f) * voxelSize - tz
            for (j in 0 until ny) {
                val wy = originY + (j + 0.5f) * voxelSize - ty
                var idx = index(0, j, kk)
                for (i in 0 until nx) {
                    val wx = originX + (i + 0.5f) * voxelSize - tx
                    // mundo -> câmera
                    val cxp = r00 * wx + r10 * wy + r20 * wz
                    val cyp = r01 * wx + r11 * wy + r21 * wz
                    val czp = r02 * wx + r12 * wy + r22 * wz
                    val d = -czp
                    if (d > 0.05f && d < maxDepth) {
                        val u = (k.fx * cxp / d + k.cx).roundToInt()
                        val v = (k.cy - k.fy * cyp / d).roundToInt()
                        if (u in 0 until w && v in 0 until h) {
                            val meas = depth.depthMetersAt(u, v)
                            if (meas > 0f) {
                                // distância ao longo do raio (aproximada pela profundidade)
                                val sdf = meas - d
                                if (sdf < -truncation) {
                                    occluded[idx] = true
                                } else {
                                    val value = min(1f, sdf / truncation)
                                    // medidas de perto são mais precisas (erro do sensor cresce ~ d²)
                                    val wNew = (0.5f / d).let { it * it }.coerceIn(0.25f, 2f)
                                    val ow = weight[idx]
                                    tsdf[idx] = (tsdf[idx] * ow + value * wNew) / (ow + wNew)
                                    weight[idx] = min(ow + wNew, maxWeight)
                                }
                            }
                        }
                    }
                    idx++
                }
            }
        }
    }

    fun observedVoxelCount(): Int = weight.count { it > 0f }
}
