package com.scanner3d.app

import com.scanner3d.core.fusion.DepthFrame
import com.scanner3d.core.fusion.Intrinsics
import com.scanner3d.core.fusion.Reconstruction
import com.scanner3d.core.fusion.TsdfVolume
import com.scanner3d.core.mesh.Mesh
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Guarda o volume de escaneamento e faz a fusão numa thread separada,
 * para não travar a câmera. Quadros que chegam com a fusão ocupada são descartados.
 *
 * Palpite inicial: cubo de 40 cm com 128 voxels por lado (~3 mm por voxel).
 * Bom para objetos do tamanho de uma caneca a um vaso pequeno.
 */
class ScanController(
    private val sizeMeters: Float = 0.40f,
    private val resolution: Int = 128,
) {
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)

    @Volatile var volume: TsdfVolume? = null; private set
    @Volatile var framesIntegrated = 0; private set
    private var floorY = 0f

    val isPlaced get() = volume != null

    /** Posiciona o cubo de escaneamento apoiado na mesa, centrado no ponto tocado. */
    fun placeAt(x: Float, y: Float, z: Float) {
        val voxel = sizeMeters / resolution
        worker.execute {
            volume = TsdfVolume(
                resolution, resolution, resolution, voxel,
                x - sizeMeters / 2, y - 2 * voxel, z - sizeMeters / 2,
            )
            floorY = y
            framesIntegrated = 0
        }
    }

    fun reset() = worker.execute { volume = null; framesIntegrated = 0 }

    /** Retorna false se o quadro foi descartado. */
    fun submit(depth: DepthFrame, intrinsics: Intrinsics, cameraToWorld: FloatArray): Boolean {
        val vol = volume ?: return false
        if (!busy.compareAndSet(false, true)) return false
        worker.execute {
            try {
                vol.integrate(depth, intrinsics, cameraToWorld)
                framesIntegrated++
            } finally {
                busy.set(false)
            }
        }
        return true
    }

    /** Gera a malha pronta para impressão (mm, Z para cima). Bloqueia: chame fora da thread de UI. */
    fun buildPrintableMesh(): Mesh? = worker.submit(Callable {
        val vol = volume ?: return@Callable null
        Reconstruction.build(vol, Reconstruction.Settings(floorY = floorY)).toPrintSpace()
    }).get()
}
