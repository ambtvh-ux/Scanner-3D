package com.scanner3d.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.MotionEvent
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.NotYetAvailableException
import com.google.ar.core.exceptions.UnavailableApkTooOldException
import com.google.ar.core.exceptions.UnavailableArcoreNotInstalledException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableSdkTooOldException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import android.content.ClipData
import android.content.ClipboardManager
import com.scanner3d.core.export.ExportFormat
import com.scanner3d.core.fusion.DepthFrame
import com.scanner3d.core.fusion.Intrinsics
import java.io.File
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class MainActivity : AppCompatActivity(), GLSurfaceView.Renderer {

    private lateinit var surface: GLSurfaceView
    private lateinit var status: TextView
    private lateinit var btnScan: Button
    private lateinit var btnExport: Button

    private var session: Session? = null
    private var installRequested = false
    private val background = BackgroundRenderer()
    private val scan = ScanController()
    private val taps = ArrayBlockingQueue<MotionEvent>(4)

    @Volatile private var scanning = false
    private var viewW = 0
    private var viewH = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        surface = findViewById(R.id.surface)
        status = findViewById(R.id.status)
        btnScan = findViewById(R.id.btnScan)
        btnExport = findViewById(R.id.btnExport)

        surface.preserveEGLContextOnPause = true
        surface.setEGLContextClientVersion(2)
        surface.setRenderer(this)
        surface.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        surface.setOnTouchListener { _, ev ->
            if (ev.action == MotionEvent.ACTION_UP && !scanning) taps.offer(MotionEvent.obtain(ev))
            true
        }

        btnScan.setOnClickListener {
            scanning = !scanning
            btnScan.setText(if (scanning) R.string.pause else R.string.start)
            btnExport.isEnabled = !scanning && scan.framesIntegrated > 0
        }
        btnExport.setOnClickListener { chooseFormatsAndExport() }
        showLastCrashIfAny()
        findViewById<Button>(R.id.btnReset).setOnClickListener {
            scanning = false
            scan.reset()
            btnScan.setText(R.string.start)
            btnScan.isEnabled = false
            btnExport.isEnabled = false
        }
    }

    override fun onResume() {
        super.onResume()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 0)
            return
        }
        if (session == null) {
            try {
                when (ArCoreApk.getInstance().requestInstall(this, !installRequested)) {
                    ArCoreApk.InstallStatus.INSTALL_REQUESTED -> {
                        // O Android abre a Play Store para instalar o "Google Play Services para RA" (ARCore).
                        installRequested = true
                        return
                    }
                    else -> Unit
                }
                val s = Session(this)
                if (!s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                    status.setText(R.string.no_depth)
                    s.close()
                    return
                }
                val config = Config(s).apply {
                    depthMode = Config.DepthMode.AUTOMATIC
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                    focusMode = Config.FocusMode.AUTO
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                }
                s.configure(config)
                session = s
            } catch (e: Exception) {
                status.text = arcoreErrorMessage(e)
                return
            }
        }
        try {
            session?.resume()
        } catch (e: CameraNotAvailableException) {
            status.text = "A câmera está ocupada por outro app. Feche os outros apps de câmera e abra de novo."
            session = null
            return
        } catch (e: Exception) {
            status.text = "Não consegui iniciar a câmera: ${e.message}"
            return
        }
        surface.onResume()
    }

    private fun arcoreErrorMessage(e: Exception): String = when (e) {
        is UnavailableDeviceNotCompatibleException ->
            "Este celular não é compatível com o ARCore do Google, que o app usa para medir profundidade. " +
                "Veja a lista em developers.google.com/ar/devices"
        is UnavailableUserDeclinedInstallationException, is UnavailableArcoreNotInstalledException ->
            "O app precisa do \"Google Play Services para RA\" (ARCore). Instale pela Play Store e abra o app de novo."
        is UnavailableApkTooOldException ->
            "Atualize o \"Google Play Services para RA\" na Play Store e abra o app de novo."
        is UnavailableSdkTooOldException -> "Esta versão do app está desatualizada para o seu ARCore."
        else -> "ARCore indisponível: ${e.javaClass.simpleName} ${e.message ?: ""}"
    }

    private fun showLastCrashIfAny() {
        val file = ScannerApp.crashFile(application)
        if (!file.exists()) return
        val text = file.readText()
        file.delete()
        AlertDialog.Builder(this)
            .setTitle("O app fechou da última vez")
            .setMessage("Copie este erro e envie para correção:\n\n" + text.take(1500))
            .setPositiveButton("Copiar erro") { _, _ ->
                val cm = getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("erro", text))
                Toast.makeText(this, "Erro copiado", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    override fun onPause() {
        super.onPause()
        surface.onPause()
        session?.pause()
    }

    override fun onDestroy() {
        session?.close()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "O app precisa da câmera para escanear.", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    // ---------- OpenGL / ARCore ----------

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        background.createOnGlThread()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewW = width; viewH = height
        @Suppress("DEPRECATION")
        session?.setDisplayGeometry(windowManager.defaultDisplay.rotation, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        if (viewW > 0) {
            @Suppress("DEPRECATION")
            s.setDisplayGeometry(windowManager.defaultDisplay.rotation, viewW, viewH)
        }
        s.setCameraTextureName(background.textureId)
        val frame = try { s.update() } catch (e: Exception) { return }
        background.draw(frame)

        val camera = frame.camera
        if (camera.trackingState != TrackingState.TRACKING) {
            setStatus(getString(R.string.hint_find_surface))
            return
        }
        try {
            handleTap(frame)
            if (scanning) integrateDepth(frame)
            updateStatus(s)
        } catch (e: Exception) {
            setStatus("Erro: ${e.javaClass.simpleName} ${e.message ?: ""}")
        }
    }

    private fun handleTap(frame: Frame) {
        val tap = taps.poll() ?: return
        val hit = frame.hitTest(tap).firstOrNull {
            val t = it.trackable
            t is Plane && t.type == Plane.Type.HORIZONTAL_UPWARD_FACING && t.isPoseInPolygon(it.hitPose)
        } ?: return
        val p = hit.hitPose
        scan.placeAt(p.tx(), p.ty(), p.tz())
        runOnUiThread { btnScan.isEnabled = true }
    }

    private fun integrateDepth(frame: Frame) {
        val image = try { frame.acquireDepthImage16Bits() } catch (e: NotYetAvailableException) { return }
        val depth = image.use { img ->
            val plane = img.planes[0]
            val w = img.width; val h = img.height
            val buf = plane.buffer.order(ByteOrder.LITTLE_ENDIAN)
            val out = ShortArray(w * h)
            for (v in 0 until h) {
                buf.position(v * plane.rowStride)
                buf.asShortBuffer().get(out, v * w, w)
            }
            DepthFrame(w, h, out)
        }
        // Intrínsecos da imagem da CPU, reescalados para a resolução da profundidade.
        val ci = frame.camera.imageIntrinsics
        val dims = ci.imageDimensions
        val sx = depth.width.toFloat() / dims[0]
        val sy = depth.height.toFloat() / dims[1]
        val f = ci.focalLength; val c = ci.principalPoint
        val intr = Intrinsics(f[0] * sx, f[1] * sy, c[0] * sx, c[1] * sy)
        // Camera.getPose() é alinhada ao sensor (mesma orientação da imagem de profundidade).
        val m = FloatArray(16)
        frame.camera.pose.toMatrix(m, 0)
        scan.submit(depth, intr, m)
    }

    private var lastStatus = ""
    private fun updateStatus(s: Session) {
        val text = when {
            !scan.isPlaced -> {
                val hasPlane = s.getAllTrackables(Plane::class.java).any { it.trackingState == TrackingState.TRACKING }
                getString(if (hasPlane) R.string.hint_tap else R.string.hint_find_surface)
            }
            scanning -> getString(R.string.hint_scanning, scan.framesIntegrated)
            else -> getString(R.string.hint_paused, scan.framesIntegrated)
        }
        setStatus(text)
    }

    private fun setStatus(text: String) {
        if (text == lastStatus) return
        lastStatus = text
        runOnUiThread {
            status.text = text
            if (!scanning) btnExport.isEnabled = scan.framesIntegrated > 0
        }
    }

    // ---------- Exportação ----------

    private fun chooseFormatsAndExport() {
        val formats = ExportFormat.values()
        val checked = BooleanArray(formats.size) { formats[it] == ExportFormat.STL || formats[it] == ExportFormat.THREE_MF }
        AlertDialog.Builder(this)
            .setTitle(R.string.export_title)
            .setMultiChoiceItems(formats.map { it.label }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton(R.string.export) { _, _ ->
                val chosen = formats.filterIndexed { i, _ -> checked[i] }
                if (chosen.isNotEmpty()) exportAndShare(chosen)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun exportAndShare(formats: List<ExportFormat>) {
        status.setText(R.string.processing)
        btnExport.isEnabled = false
        Thread {
            val result = runCatching {
                val mesh = scan.buildPrintableMesh()
                if (mesh == null || mesh.triangleCount == 0) return@runCatching emptyList<Uri>()
                val dir = File(cacheDir, "exports").apply { mkdirs() }
                val name = "scan_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                formats.map { fmt ->
                    val file = File(dir, "$name.${fmt.extension}")
                    file.outputStream().buffered().use { fmt.write(mesh, it, name) }
                    FileProvider.getUriForFile(this, "$packageName.files", file)
                }
            }
            runOnUiThread {
                btnExport.isEnabled = true
                lastStatus = ""
                result.onFailure { Toast.makeText(this, "Erro: ${it.message}", Toast.LENGTH_LONG).show() }
                result.onSuccess { uris ->
                    if (uris.isEmpty()) Toast.makeText(this, R.string.empty_mesh, Toast.LENGTH_LONG).show()
                    else share(uris)
                }
            }
        }.start()
    }

    /** Abre o menu "Compartilhar": Drive, WhatsApp, e-mail, app da impressora, "Salvar em arquivos"… */
    private fun share(uris: List<Uri>) {
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.type = "*/*"
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(intent, getString(R.string.export)))
    }
}
