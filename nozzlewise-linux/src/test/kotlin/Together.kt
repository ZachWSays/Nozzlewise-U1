package app.printdeck

/** Not a unit test: run with the Java that goes in the packages, it loads the drawing and the camera check as the app does, in one process. It dies when they don't get along. */
object Together {
    @JvmStatic fun main(a: Array<String>) {
        if ("as-app" in a) loadFirst()
        android.graphics.Bitmap(android.graphics.Bitmap.room(8, 8)).compress(android.graphics.Bitmap.CompressFormat.PNG, 90, java.io.ByteArrayOutputStream())
        ai.onnxruntime.OrtEnvironment.getEnvironment(); VideoTest().`H264 comes out as pictures with color`(); println("fine together")
    }
}
