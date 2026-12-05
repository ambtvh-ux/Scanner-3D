package com.scanner3d.core.export

import com.scanner3d.core.mesh.Mesh
import java.io.BufferedWriter
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Formatos suportados. Todas as coordenadas exportadas estão em milímetros. */
enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
    STL("stl", "model/stl", "STL (binário) – universal para fatiadores"),
    OBJ("obj", "model/obj", "OBJ – universal, editável"),
    PLY("ply", "application/octet-stream", "PLY (binário) – nuvem/malha de scanner"),
    THREE_MF("3mf", "model/3mf", "3MF – padrão moderno (Prusa, Bambu, Cura)");

    fun write(mesh: Mesh, out: OutputStream, name: String = "scan") = when (this) {
        STL -> StlExporter.write(mesh, out, name)
        OBJ -> ObjExporter.write(mesh, out, name)
        PLY -> PlyExporter.write(mesh, out)
        THREE_MF -> ThreeMfExporter.write(mesh, out, name)
    }
}

object StlExporter {
    fun write(mesh: Mesh, out: OutputStream, name: String) {
        val header = ByteArray(80)
        val h = "Scanner3D $name (mm)".toByteArray(Charsets.US_ASCII)
        System.arraycopy(h, 0, header, 0, minOf(h.size, 80))
        out.write(header)
        val buf = ByteBuffer.allocate(50).order(ByteOrder.LITTLE_ENDIAN)
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(mesh.triangleCount).array())
        val v = mesh.vertices
        for (t in 0 until mesh.triangleCount) {
            buf.clear()
            val n = mesh.faceNormal(t)
            buf.putFloat(n[0]).putFloat(n[1]).putFloat(n[2])
            for (c in 0 until 3) {
                val i = mesh.indices[3 * t + c] * 3
                buf.putFloat(v[i]).putFloat(v[i + 1]).putFloat(v[i + 2])
            }
            buf.putShort(0)
            out.write(buf.array())
        }
        out.flush()
    }
}

object ObjExporter {
    fun write(mesh: Mesh, out: OutputStream, name: String) {
        val w = BufferedWriter(OutputStreamWriter(out, Charsets.US_ASCII))
        w.write("# Scanner3D - unidades em milímetros\n")
        w.write("o $name\n")
        val v = mesh.vertices
        for (i in 0 until mesh.vertexCount) {
            w.write(String.format(Locale.US, "v %.4f %.4f %.4f\n", v[3 * i], v[3 * i + 1], v[3 * i + 2]))
        }
        val idx = mesh.indices
        for (t in 0 until mesh.triangleCount) {
            w.write("f ${idx[3 * t] + 1} ${idx[3 * t + 1] + 1} ${idx[3 * t + 2] + 1}\n")
        }
        w.flush()
    }
}

object PlyExporter {
    fun write(mesh: Mesh, out: OutputStream) {
        val header = """
            |ply
            |format binary_little_endian 1.0
            |comment Scanner3D - unidades em milimetros
            |element vertex ${mesh.vertexCount}
            |property float x
            |property float y
            |property float z
            |element face ${mesh.triangleCount}
            |property list uchar int vertex_indices
            |end_header
            |""".trimMargin()
        out.write(header.toByteArray(Charsets.US_ASCII))
        val vb = ByteBuffer.allocate(mesh.vertexCount * 12).order(ByteOrder.LITTLE_ENDIAN)
        for (f in mesh.vertices) vb.putFloat(f)
        out.write(vb.array())
        val fb = ByteBuffer.allocate(mesh.triangleCount * 13).order(ByteOrder.LITTLE_ENDIAN)
        for (t in 0 until mesh.triangleCount) {
            fb.put(3.toByte())
            fb.putInt(mesh.indices[3 * t]).putInt(mesh.indices[3 * t + 1]).putInt(mesh.indices[3 * t + 2])
        }
        out.write(fb.array())
        out.flush()
    }
}

/** 3MF = ZIP com XML (especificação 3MF Core). */
object ThreeMfExporter {
    private const val CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="model" ContentType="application/vnd.ms-package.3dmanufacturing-3dmodel+xml"/>
</Types>"""
    private const val RELS = """<?xml version="1.0" encoding="UTF-8"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Target="/3D/3dmodel.model" Id="rel0" Type="http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel"/>
</Relationships>"""

    fun write(mesh: Mesh, out: OutputStream, name: String) {
        val zip = ZipOutputStream(out)
        zip.putNextEntry(ZipEntry("[Content_Types].xml")); zip.write(CONTENT_TYPES.toByteArray()); zip.closeEntry()
        zip.putNextEntry(ZipEntry("_rels/.rels")); zip.write(RELS.toByteArray()); zip.closeEntry()
        zip.putNextEntry(ZipEntry("3D/3dmodel.model"))
        val w = BufferedWriter(OutputStreamWriter(zip, Charsets.UTF_8))
        w.write("""<?xml version="1.0" encoding="UTF-8"?>
<model unit="millimeter" xml:lang="pt-BR" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02">
  <metadata name="Title">${escape(name)}</metadata>
  <metadata name="Application">Scanner3D</metadata>
  <resources>
    <object id="1" type="model">
      <mesh>
        <vertices>
""")
        val v = mesh.vertices
        for (i in 0 until mesh.vertexCount) {
            w.write(String.format(Locale.US, "          <vertex x=\"%.4f\" y=\"%.4f\" z=\"%.4f\"/>\n", v[3 * i], v[3 * i + 1], v[3 * i + 2]))
        }
        w.write("        </vertices>\n        <triangles>\n")
        val idx = mesh.indices
        for (t in 0 until mesh.triangleCount) {
            w.write("          <triangle v1=\"${idx[3 * t]}\" v2=\"${idx[3 * t + 1]}\" v3=\"${idx[3 * t + 2]}\"/>\n")
        }
        w.write("""        </triangles>
      </mesh>
    </object>
  </resources>
  <build>
    <item objectid="1"/>
  </build>
</model>
""")
        w.flush()
        zip.closeEntry()
        zip.finish()
        out.flush()
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
