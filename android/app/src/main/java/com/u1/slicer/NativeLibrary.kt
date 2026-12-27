package com.u1.slicer

import com.u1.slicer.data.ModelInfo
import com.u1.slicer.data.SliceConfig
import com.u1.slicer.data.SliceResult

/**
 * The slicing engine: Snapmaker Orca 2.2.4 as packaged by taylormadearmy/u1-slicer-for-android (AGPL-3.0, see licenses/).
 * Cut down from that project's file to the calls Nozzlewise makes. The library looks these classes up by name, so this
 * package, the method names and every field in `data/` must stay as they are.
 *
 * Load it only in the slicing process (see [app.printdeck.SliceService]).
 */
class NativeLibrary {
    companion object {
        val isLoaded: Boolean by lazy { runCatching { System.loadLibrary("prusaslicer-jni") }.isSuccess }
    }

    external fun getCoreVersion(): String
    external fun loadModel(path: String): Boolean
    external fun getModelInfo(): ModelInfo?
    /** Where the lower left corner of each copy goes on the bed, in mm: x, y, x, y... */
    external fun setModelInstances(positions: FloatArray): Boolean
    /** A complete Orca profile as JSON. Used only when [SliceConfig.machineTarget] is a GENERIC one. */
    external fun loadProfile(path: String): Boolean
    /** Prints one part of a model with a nozzle, counted from 1. An STL is one object with one part, both 0. */
    external fun nativeSetVolumeExtruder(objIdx: Int, volIdx: Int, slot: Int): Boolean
    external fun nativeGetVolumeExtruder(objIdx: Int, volIdx: Int): Int
    /** Writes output.gcode next to the model. */
    external fun slice(config: SliceConfig): SliceResult?

    var progressListener: ((Int, String) -> Unit)? = null
    /** Called by the engine. */
    fun onSliceProgress(percentage: Int, stage: String) { progressListener?.invoke(percentage, stage) }
}
