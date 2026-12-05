package com.scanner3d.core.fusion

import com.scanner3d.core.mesh.Mesh
import com.scanner3d.core.mesh.MeshCleanup

/**
 * Pipeline completo: volume fundido -> malha pronta para imprimir.
 *
 * Modo inteligente (padrão):
 *  1. ignora tudo abaixo da mesa;
 *  2. o que ficou escondido atrás do objeto conta como interior (casco visual);
 *     o que nunca entrou no campo de visão é completado com interpolação suave (HoleFiller);
 *  3. corta reto na altura da mesa -> base plana, peça fechada;
 *  4. extrai a malha, mantém só a peça principal e suaviza o ruído.
 */
object Reconstruction {

    data class Settings(
        val floorY: Float? = null,
        val fillHoles: Boolean = true,
        val smoothIterations: Int = 4,
        val keepLargestPart: Boolean = true,
    )

    fun build(vol: TsdfVolume, s: Settings = Settings()): Mesh {
        val n = vol.nx * vol.ny * vol.nz
        val values = vol.tsdf.copyOf()
        // Três estados por voxel:
        //  - visto (peso > 0): usa o valor medido
        //  - escondido atrás de uma superfície em algum quadro: interior (-1), como num "casco visual"
        //  - nunca esteve na frente da câmera: desconhecido -> interpolado pelo HoleFiller
        val known = BooleanArray(n)
        for (i in 0 until n) {
            if (vol.weight[i] > 0f) known[i] = true
            else if (vol.occluded[i]) { known[i] = true; values[i] = -1f }
        }
        // índice j (altura) a partir do qual estamos acima da mesa (+1 voxel de folga)
        val floorJ = s.floorY?.let { ((it - vol.originY) / vol.voxelSize - 0.5f).toInt() + 1 } ?: -1
        if (floorJ >= 0) forEachBelow(vol, floorJ) { known[it] = false } // a mesa não conta

        val field = if (s.fillHoles) {
            HoleFiller.fill(values, known, vol.nx, vol.ny, vol.nz)
        } else {
            FloatArray(n) { if (known[it]) values[it] else Float.NaN }
        }
        if (floorJ >= 0) forEachBelow(vol, floorJ) { field[it] = 1f } // corte reto na mesa

        var mesh = SurfaceNets.extractField(
            field, vol.nx, vol.ny, vol.nz, vol.voxelSize, vol.originX, vol.originY, vol.originZ, closeBoundary = true,
        )
        if (s.keepLargestPart) mesh = MeshCleanup.largestComponent(mesh)
        if (s.smoothIterations > 0) mesh = MeshCleanup.taubinSmooth(mesh, s.smoothIterations)
        return mesh
    }

    private inline fun forEachBelow(vol: TsdfVolume, floorJ: Int, action: (Int) -> Unit) {
        for (k in 0 until vol.nz) for (j in 0 until minOf(floorJ, vol.ny)) for (i in 0 until vol.nx) action(vol.index(i, j, k))
    }
}
