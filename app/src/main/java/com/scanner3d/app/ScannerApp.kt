package com.scanner3d.app

import android.app.Application
import android.os.Build
import java.io.File

/**
 * Se o app fechar por erro, guarda o motivo num arquivo.
 * Na próxima abertura, a tela principal mostra o erro para o usuário copiar e enviar.
 */
class ScannerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                crashFile(this).writeText(
                    "Scanner 3D ${BuildConfig.VERSION_NAME} | ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE}\n" +
                        "Thread: ${thread.name}\n\n" + error.stackTraceToString().take(6000)
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    companion object {
        fun crashFile(app: Application) = File(app.filesDir, "last_crash.txt")
    }
}
