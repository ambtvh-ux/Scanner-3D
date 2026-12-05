package com.scanner3d.core.mesh

/** Limpeza da malha depois da extração. */
object MeshCleanup {

    /** Mantém só a maior peça conectada (remove "sujeira" flutuando em volta do objeto). */
    fun largestComponent(mesh: Mesh): Mesh {
        val n = mesh.vertexCount
        if (n == 0) return mesh
        val parent = IntArray(n) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var y = x
            while (parent[y] != r) { val nx = parent[y]; parent[y] = r; y = nx }
            return r
        }
        val idx = mesh.indices
        for (t in 0 until mesh.triangleCount) {
            val a = find(idx[3 * t]); val b = find(idx[3 * t + 1]); val c = find(idx[3 * t + 2])
            parent[b] = a; parent[find(c)] = a
        }
        val triCount = HashMap<Int, Int>()
        for (t in 0 until mesh.triangleCount) triCount.merge(find(idx[3 * t]), 1, Int::plus)
        val best = triCount.maxByOrNull { it.value }?.key ?: return mesh
        if (triCount.size == 1) return mesh

        val remap = IntArray(n) { -1 }
        val verts = ArrayList<Float>()
        val tris = ArrayList<Int>()
        for (t in 0 until mesh.triangleCount) {
            if (find(idx[3 * t]) != best) continue
            for (c in 0 until 3) {
                val v = idx[3 * t + c]
                if (remap[v] < 0) {
                    remap[v] = verts.size / 3
                    verts.add(mesh.vertices[3 * v]); verts.add(mesh.vertices[3 * v + 1]); verts.add(mesh.vertices[3 * v + 2])
                }
                tris.add(remap[v])
            }
        }
        return Mesh(verts.toFloatArray(), tris.toIntArray())
    }

    /**
     * Suavização de Taubin: tira o ruído do sensor sem "encolher" a peça
     * (alterna um passo que suaviza com outro que infla).
     */
    fun taubinSmooth(mesh: Mesh, iterations: Int = 4, lambda: Float = 0.5f, mu: Float = -0.53f): Mesh {
        val n = mesh.vertexCount
        val neighbors = Array(n) { HashSet<Int>(8) }
        val idx = mesh.indices
        for (t in 0 until mesh.triangleCount) {
            val a = idx[3 * t]; val b = idx[3 * t + 1]; val c = idx[3 * t + 2]
            neighbors[a].add(b); neighbors[a].add(c)
            neighbors[b].add(a); neighbors[b].add(c)
            neighbors[c].add(a); neighbors[c].add(b)
        }
        val adj = Array(n) { neighbors[it].toIntArray() }
        var v = mesh.vertices.copyOf()
        val tmp = FloatArray(v.size)
        fun step(factor: Float) {
            for (i in 0 until n) {
                val nb = adj[i]
                if (nb.isEmpty()) { tmp[3 * i] = v[3 * i]; tmp[3 * i + 1] = v[3 * i + 1]; tmp[3 * i + 2] = v[3 * i + 2]; continue }
                var sx = 0f; var sy = 0f; var sz = 0f
                for (j in nb) { sx += v[3 * j]; sy += v[3 * j + 1]; sz += v[3 * j + 2] }
                val inv = 1f / nb.size
                tmp[3 * i] = v[3 * i] + factor * (sx * inv - v[3 * i])
                tmp[3 * i + 1] = v[3 * i + 1] + factor * (sy * inv - v[3 * i + 1])
                tmp[3 * i + 2] = v[3 * i + 2] + factor * (sz * inv - v[3 * i + 2])
            }
            System.arraycopy(tmp, 0, v, 0, v.size)
        }
        repeat(iterations) { step(lambda); step(mu) }
        return Mesh(v, idx)
    }
}
