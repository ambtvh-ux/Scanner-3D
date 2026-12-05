package com.scanner3d.core.fusion

/**
 * Fecha buracos de forma "inteligente": voxels que a câmera nunca viu recebem um valor
 * interpolado suavemente a partir dos vizinhos vistos (equação de Laplace, como uma
 * membrana de sabão esticada entre as bordas do buraco).
 *
 * Resultado: com só uma ou duas voltas, as partes não vistas (fundo, costas) são
 * completadas seguindo a forma do objeto, em vez de virar um bloco ou um buraco.
 *
 * Resolvido de forma multigrade (grosso -> fino) para ser rápido no celular.
 * Fora do volume o valor é fixo em +1 (espaço livre).
 */
object HoleFiller {

    /**
     * @param values valores TSDF (só os conhecidos importam)
     * @param known  true onde o valor foi observado
     * @return novo campo, completo
     */
    fun fill(values: FloatArray, known: BooleanArray, nx: Int, ny: Int, nz: Int, smoothIters: Int = 6): FloatArray {
        val out = values.copyOf()
        if (known.all { it }) return out
        if (nx <= 4 || ny <= 4 || nz <= 4) {
            for (i in out.indices) if (!known[i]) out[i] = 0f
            relax(out, known, nx, ny, nz, 200)
            return out
        }
        // nível grosso: média dos filhos conhecidos
        val cx = (nx + 1) / 2; val cy = (ny + 1) / 2; val cz = (nz + 1) / 2
        val cv = FloatArray(cx * cy * cz)
        val ck = BooleanArray(cx * cy * cz)
        val cnt = IntArray(cx * cy * cz)
        for (k in 0 until nz) for (j in 0 until ny) for (i in 0 until nx) {
            val f = (k * ny + j) * nx + i
            if (!known[f]) continue
            val c = ((k / 2) * cy + j / 2) * cx + i / 2
            cv[c] += values[f]; cnt[c]++
        }
        for (c in cv.indices) if (cnt[c] > 0) { cv[c] /= cnt[c]; ck[c] = true }
        val coarse = fill(cv, ck, cx, cy, cz, smoothIters)
        // sobe para a grade fina como chute inicial
        for (k in 0 until nz) for (j in 0 until ny) for (i in 0 until nx) {
            val f = (k * ny + j) * nx + i
            if (!known[f]) out[f] = coarse[((k / 2) * cy + j / 2) * cx + i / 2]
        }
        relax(out, known, nx, ny, nz, smoothIters)
        return out
    }

    /** Gauss-Seidel: cada voxel desconhecido vira a média dos 6 vizinhos (fora da grade = +1). */
    private fun relax(v: FloatArray, known: BooleanArray, nx: Int, ny: Int, nz: Int, iters: Int) {
        repeat(iters) {
            for (k in 0 until nz) for (j in 0 until ny) {
                var idx = (k * ny + j) * nx
                for (i in 0 until nx) {
                    if (!known[idx]) {
                        var s = 0f
                        s += if (i > 0) v[idx - 1] else 1f
                        s += if (i < nx - 1) v[idx + 1] else 1f
                        s += if (j > 0) v[idx - nx] else 1f
                        s += if (j < ny - 1) v[idx + nx] else 1f
                        s += if (k > 0) v[idx - nx * ny] else 1f
                        s += if (k < nz - 1) v[idx + nx * ny] else 1f
                        v[idx] = s / 6f
                    }
                    idx++
                }
            }
        }
    }
}
