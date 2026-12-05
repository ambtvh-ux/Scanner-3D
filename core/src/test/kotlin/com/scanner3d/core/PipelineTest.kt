package com.scanner3d.core

import com.scanner3d.core.export.ExportFormat
import com.scanner3d.core.fusion.DepthFrame
import com.scanner3d.core.fusion.Intrinsics
import com.scanner3d.core.fusion.Reconstruction
import com.scanner3d.core.fusion.SurfaceNets
import com.scanner3d.core.fusion.TsdfVolume
import com.scanner3d.core.mesh.Mesh
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Simula um celular girando em volta de uma esfera e verifica a malha resultante. */
class PipelineTest {
    private val radius = 0.1f
    private val center = floatArrayOf(0f, 0.15f, 0f)
    private val floorY = 0.05f // mesa: esfera "pousada" cortada no fundo

    private fun lookAt(pos: FloatArray, target: FloatArray): FloatArray {
        var fx = target[0] - pos[0]; var fy = target[1] - pos[1]; var fz = target[2] - pos[2]
        var l = sqrt(fx * fx + fy * fy + fz * fz); fx /= l; fy /= l; fz /= l
        // x = f × up
        var xx = -fz; var xy = 0f; var xz = fx
        l = sqrt(xx * xx + xy * xy + xz * xz); xx /= l; xy /= l; xz /= l
        val zx = -fx; val zy = -fy; val zz = -fz
        // y = z × x
        val yx = zy * xz - zz * xy; val yy = zz * xx - zx * xz; val yz = zx * xy - zy * xx
        return floatArrayOf(xx, xy, xz, 0f, yx, yy, yz, 0f, zx, zy, zz, 0f, pos[0], pos[1], pos[2], 1f)
    }

    /** Renderiza profundidade de esfera + plano da mesa. */
    private fun render(m: FloatArray, k: Intrinsics, w: Int, h: Int): DepthFrame {
        val out = ShortArray(w * h)
        for (v in 0 until h) for (u in 0 until w) {
            val dx = (u - k.cx) / k.fx; val dy = -(v - k.cy) / k.fy; val dz = -1f
            val rx = m[0] * dx + m[4] * dy + m[8] * dz
            val ry = m[1] * dx + m[5] * dy + m[9] * dz
            val rz = m[2] * dx + m[6] * dy + m[10] * dz
            val ox = m[12] - center[0]; val oy = m[13] - center[1]; val oz = m[14] - center[2]
            val a = rx * rx + ry * ry + rz * rz
            val b = 2 * (ox * rx + oy * ry + oz * rz)
            val c = ox * ox + oy * oy + oz * oz - radius * radius
            val disc = b * b - 4 * a * c
            var t = Float.MAX_VALUE
            if (disc >= 0) {
                val t0 = (-b - sqrt(disc)) / (2 * a)
                if (t0 > 0 && m[13] + t0 * ry >= floorY) t = t0
            }
            if (ry < 0) {
                val tp = (floorY - m[13]) / ry
                if (tp > 0 && tp < t) t = tp
            }
            if (t < 5f) out[v * w + u] = (t * 1000f).toInt().toShort()
        }
        return DepthFrame(w, h, out)
    }

    private fun scan(): Pair<TsdfVolume, Mesh> = scan(listOf(0.15f, 0.3f, 0.5f), 24, 2 * PI.toFloat())

    /** @param arc ângulo percorrido em volta do objeto (2π = volta completa) */
    private fun scan(elevations: List<Float>, views: Int, arc: Float, smart: Boolean = true, focal: Float = 110f): Pair<TsdfVolume, Mesh> {
        val n = 64; val size = 0.32f; val vs = size / n
        val vol = TsdfVolume(n, n, n, vs, center[0] - size / 2, floorY - 2 * vs, center[2] - size / 2)
        val w = 160; val h = 120
        val k = Intrinsics(focal, focal, w / 2f, h / 2f)
        for (elev in elevations) for (s in 0 until views) {
            val ang = arc * s / views
            val pos = floatArrayOf(0.5f * cos(ang), center[1] + elev, 0.5f * sin(ang))
            val m = lookAt(pos, center)
            vol.integrate(render(m, k, w, h), k, m)
        }
        val mesh = if (smart) Reconstruction.build(vol, Reconstruction.Settings(floorY = floorY))
        else SurfaceNets.extract(vol, SurfaceNets.Options(floorY = floorY + vs))
        return vol to mesh
    }

    private fun expectedVolume(): Double {
        val cut = floorY + 0.32f / 64
        val hCap = (cut - (center[1] - radius)).toDouble().coerceAtLeast(0.0)
        return 4.0 / 3 * PI * radius * radius * radius - PI * hCap * hCap * (3 * radius - hCap) / 3
    }

    @Test fun fewPassesStillGivesClosedPlausibleShape() {
        // só meia volta, uma altura, 8 quadros, lente mais fechada:
        // as costas da esfera e cantos do volume nunca entram na câmera
        val few = listOf(0.25f)
        val smart = scan(few, 8, PI.toFloat(), focal = 180f).second
        val naive = scan(few, 8, PI.toFloat(), smart = false, focal = 180f).second
        assertWatertight(smart)
        val exp = expectedVolume()
        val errSmart = abs(smart.signedVolume() - exp) / exp
        val errNaive = abs(naive.signedVolume() - exp) / exp
        println("meia volta: erro inteligente=${"%.1f".format(errSmart * 100)}% ingênuo=${"%.1f".format(errNaive * 100)}%")
        assertTrue(errSmart < 0.35, "erro de volume alto: $errSmart")
        assertTrue(errSmart < errNaive, "o modo inteligente deveria ganhar do ingênuo")
    }

    private fun assertWatertight(mesh: Mesh) {
        assertTrue(mesh.triangleCount > 1000, "poucos triângulos: ${mesh.triangleCount}")
        // cada aresta deve ser usada exatamente 2 vezes, com orientações opostas
        val edges = HashMap<Long, Int>()
        for (t in 0 until mesh.triangleCount) for (e in 0 until 3) {
            val a = mesh.indices[3 * t + e].toLong(); val b = mesh.indices[3 * t + (e + 1) % 3].toLong()
            edges.merge((a shl 32) or b, 1, Int::plus)
        }
        val bad = edges.count { (key, cnt) -> cnt != 1 || edges[((key and 0xFFFFFFFFL) shl 32) or (key ushr 32)] != 1 }
        assertTrue(bad.toDouble() / edges.size < 0.01, "arestas não-manifold: $bad de ${edges.size}")
    }

    @Test fun sphereIsWatertightWithCorrectVolume() {
        val (_, mesh) = scan()
        assertWatertight(mesh)
        // esfera cortada pela "mesa" em y = floorY + 1 voxel: calota cortada h
        val expected = expectedVolume()
        val vol = mesh.signedVolume()
        println("triângulos=${mesh.triangleCount} volume=${vol * 1e6} cm³ esperado=${expected * 1e6} cm³")
        assertTrue(abs(vol - expected) / expected < 0.1, "volume $vol vs $expected")
    }

    @Test fun printSpaceIsMillimetersZUp() {
        val (_, mesh) = scan()
        val p = mesh.toPrintSpace()
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (i in 0 until p.vertexCount) { minZ = minOf(minZ, p.vertices[3 * i + 2]); maxZ = maxOf(maxZ, p.vertices[3 * i + 2]) }
        assertEquals(0f, minZ, 1e-3f)
        assertTrue(maxZ in 185f..205f, "altura $maxZ mm")
        assertTrue(p.signedVolume() > 0, "a rotação não pode inverter as normais")
    }

    @Test fun exportersProduceValidFiles() {
        val mesh = scan().second.toPrintSpace()
        for (fmt in ExportFormat.values()) {
            val bos = ByteArrayOutputStream()
            fmt.write(mesh, bos, "teste")
            val bytes = bos.toByteArray()
            when (fmt) {
                ExportFormat.STL -> {
                    val n = ByteBuffer.wrap(bytes, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    assertEquals(mesh.triangleCount, n)
                    assertEquals(84 + 50 * n, bytes.size)
                }
                ExportFormat.OBJ -> {
                    val lines = String(bytes).lines()
                    assertEquals(mesh.vertexCount, lines.count { it.startsWith("v ") })
                    assertEquals(mesh.triangleCount, lines.count { it.startsWith("f ") })
                }
                ExportFormat.PLY -> {
                    val s = String(bytes, Charsets.US_ASCII)
                    val end = s.indexOf("end_header\n") + "end_header\n".length
                    assertEquals(end + mesh.vertexCount * 12 + mesh.triangleCount * 13, bytes.size)
                }
                ExportFormat.THREE_MF -> {
                    val names = mutableMapOf<String, String>()
                    ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                        while (true) { val e = z.nextEntry ?: break; names[e.name] = String(z.readBytes()) }
                    }
                    assertTrue(names.keys.containsAll(listOf("[Content_Types].xml", "_rels/.rels", "3D/3dmodel.model")))
                    val model = names["3D/3dmodel.model"]!!
                    val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                        .parse(model.byteInputStream())
                    assertEquals(mesh.triangleCount, doc.getElementsByTagName("triangle").length)
                }
            }
        }
    }
}
