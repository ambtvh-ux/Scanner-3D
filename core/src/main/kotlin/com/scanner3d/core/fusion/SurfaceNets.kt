package com.scanner3d.core.fusion

import com.scanner3d.core.mesh.Mesh

/**
 * Extrai a superfície (nível zero) do TSDF com "Naive Surface Nets":
 * um vértice por célula cruzada pela superfície e um quadrilátero por aresta cruzada.
 * Mais simples que Marching Cubes (sem tabelas) e gera malhas lisas.
 */
object SurfaceNets {

    data class Options(
        /** Fecha a malha nas bordas do volume (necessário para peça "estanque"). */
        val closeBoundary: Boolean = true,
        /**
         * Voxels nunca vistos contam como "dentro" do objeto. Junto com closeBoundary,
         * isso fecha os buracos (ex.: parte de baixo do objeto) -> malha imprimível.
         * Desvantagem: regiões do volume que você não olhou viram sólido.
         */
        val unobservedInside: Boolean = true,
        /** Tudo abaixo desta altura (Y do mundo, metros) é descartado; use a altura da mesa. */
        val floorY: Float? = null,
    )

    fun extract(vol: TsdfVolume, opt: Options = Options()): Mesh {
        val values = FloatArray(vol.nx * vol.ny * vol.nz)
        for (k in 0 until vol.nz) for (j in 0 until vol.ny) for (i in 0 until vol.nx) {
            values[vol.index(i, j, k)] = sample(vol, i, j, k, opt)
        }
        return extractField(values, vol.nx, vol.ny, vol.nz, vol.voxelSize, vol.originX, vol.originY, vol.originZ, opt.closeBoundary)
    }

    /**
     * Extrai a superfície de um campo qualquer (NaN = desconhecido, sem malha ali).
     * O campo é amostrado nos centros dos voxels.
     */
    fun extractField(
        values: FloatArray, nx: Int, ny: Int, nz: Int, voxelSize: Float,
        originX: Float, originY: Float, originZ: Float, closeBoundary: Boolean = true,
    ): Mesh {
        // grade estendida com 1 voxel de margem em cada lado
        val px = nx + 2; val py = ny + 2; val pz = nz + 2
        val outside = if (closeBoundary) 1f else Float.NaN
        val field = FloatArray(px * py * pz)
        for (k in 0 until pz) for (j in 0 until py) for (i in 0 until px) {
            val ii = i - 1; val jj = j - 1; val kk = k - 1
            val v = if (ii in 0 until nx && jj in 0 until ny && kk in 0 until nz) values[(kk * ny + jj) * nx + ii] else outside
            field[(k * py + j) * px + i] = if (v == 0f) 1e-6f else v
        }
        fun f(i: Int, j: Int, k: Int) = field[(k * py + j) * px + i]

        // posição do vértice (no mundo) de cada célula (canto mínimo i,j,k na grade estendida)
        val cx = px - 1; val cy = py - 1; val cz = pz - 1
        val cellVertex = IntArray(cx * cy * cz) { -1 }
        val verts = ArrayList<Float>()
        val corner = FloatArray(8)
        for (k in 0 until cz) for (j in 0 until cy) for (i in 0 until cx) {
            var neg = 0; var pos = 0; var bad = false
            for (c in 0 until 8) {
                val v = f(i + (c and 1), j + ((c shr 1) and 1), k + ((c shr 2) and 1))
                corner[c] = v
                if (v.isNaN()) bad = true else if (v < 0f) neg++ else pos++
            }
            if (bad || neg == 0 || pos == 0) continue
            var sx = 0f; var sy = 0f; var sz = 0f; var n = 0
            for ((a, b) in EDGES) {
                val va = corner[a]; val vb = corner[b]
                if ((va < 0f) != (vb < 0f)) {
                    val t = va / (va - vb)
                    sx += (a and 1) + t * ((b and 1) - (a and 1))
                    sy += ((a shr 1) and 1) + t * (((b shr 1) and 1) - ((a shr 1) and 1))
                    sz += ((a shr 2) and 1) + t * (((b shr 2) and 1) - ((a shr 2) and 1))
                    n++
                }
            }
            cellVertex[(k * cy + j) * cx + i] = verts.size / 3
            // coordenadas da grade estendida -> mundo (centro do voxel 0 em origin + 0.5)
            verts.add(originX + (i - 1 + sx / n + 0.5f) * voxelSize)
            verts.add(originY + (j - 1 + sy / n + 0.5f) * voxelSize)
            verts.add(originZ + (k - 1 + sz / n + 0.5f) * voxelSize)
        }

        fun cell(i: Int, j: Int, k: Int) = cellVertex[(k * cy + j) * cx + i]
        val tris = ArrayList<Int>()
        val p = IntArray(3); val q = IntArray(4)
        for (k in 0 until pz) for (j in 0 until py) for (i in 0 until px) {
            val v0 = f(i, j, k)
            if (v0.isNaN()) continue
            for (axis in 0 until 3) {
                p[0] = i; p[1] = j; p[2] = k
                p[axis]++
                if (p[0] >= px || p[1] >= py || p[2] >= pz) continue
                val v1 = f(p[0], p[1], p[2])
                if (v1.isNaN() || (v0 < 0f) == (v1 < 0f)) continue
                val b = (axis + 1) % 3; val c = (axis + 2) % 3
                // as 4 células que compartilham esta aresta, em volta dela
                var ok = true
                for ((n, uv) in AROUND.withIndex()) {
                    val ci = intArrayOf(i, j, k)
                    ci[b] -= uv.first; ci[c] -= uv.second
                    if (ci[0] < 0 || ci[1] < 0 || ci[2] < 0 || ci[0] >= cx || ci[1] >= cy || ci[2] >= cz) { ok = false; break }
                    val id = cell(ci[0], ci[1], ci[2])
                    if (id < 0) { ok = false; break }
                    q[n] = id
                }
                if (!ok) continue
                if (v0 < 0f) { // dentro -> fora ao longo de +axis
                    tris.add(q[0]); tris.add(q[1]); tris.add(q[2])
                    tris.add(q[0]); tris.add(q[2]); tris.add(q[3])
                } else {
                    tris.add(q[0]); tris.add(q[2]); tris.add(q[1])
                    tris.add(q[0]); tris.add(q[3]); tris.add(q[2])
                }
            }
        }
        return Mesh(verts.toFloatArray(), tris.toIntArray())
    }

    private fun sample(vol: TsdfVolume, i: Int, j: Int, k: Int, opt: Options): Float {
        if (opt.floorY != null) {
            val y = vol.originY + (j + 0.5f) * vol.voxelSize
            if (y < opt.floorY) return 1f
        }
        val idx = vol.index(i, j, k)
        if (vol.weight[idx] <= 0f) return if (opt.unobservedInside) -1f else Float.NaN
        return vol.tsdf[idx]
    }

    private val EDGES = arrayOf(
        0 to 1, 2 to 3, 4 to 5, 6 to 7, // X
        0 to 2, 1 to 3, 4 to 6, 5 to 7, // Y
        0 to 4, 1 to 5, 2 to 6, 3 to 7, // Z
    )
    private val AROUND = arrayOf(1 to 1, 0 to 1, 0 to 0, 1 to 0)
}
