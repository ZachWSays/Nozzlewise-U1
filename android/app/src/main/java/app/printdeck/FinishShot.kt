package app.printdeck

/**
 * Keeps the latest camera picture in which the finished print still sits at the nozzle.
 *
 * Klipper goes on reporting "printing" while the end code lowers the bed, so a picture taken when the print is
 * reported finished comes too late. Instead pictures are taken throughout, quicker near the end, and each one counts only if
 * the height read after it arrived still belongs to the print. Klipper plans moves ahead, so that reading errs early.
 */
class FinishShot {
    class Shot(val jpeg: ByteArray, val at: Long, val z: Double)

    var shot: Shot? = null; private set
    private var top = 0.0

    /** @param after a reading requested once the picture had fully arrived. */
    fun offer(jpeg: ByteArray, after: Snapshot, height: Double, now: Long): Boolean {
        if (after.phase != Phase.Printing) return false
        val z = after.pos.getOrElse(2) { 0.0 }
        if (after.fileProgress >= ENDING && z > limit(height, now)) return false
        top = z
        shot = Shot(jpeg, now, z)
        return true
    }

    /**
     * The slicer's object height and the last height seen, whichever is lower, plus room for the nozzle to hop.
     * A gap between pictures allows a millimetre a minute more. Both are needed: some slicers count the end code's own lift as part of the object, and some give no height.
     */
    private fun limit(height: Double, now: Long) =
        minOf(if (height > 0) height else Double.MAX_VALUE, forFinish(now)?.let { top + (now - it.at) / 60_000.0 } ?: Double.MAX_VALUE) + HOP

    /** A picture from hours ago would mislead, so it only counts if it is from the very end. */
    fun forFinish(now: Long) = shot?.takeIf { now - it.at < 5 * 60_000 }
    fun clear() { shot = null; top = 0.0 }

    companion object {
        private const val ENDING = 0.9
        private const val HOP = 3.0
        /** The last couple of minutes, when pictures are taken every few seconds. */
        fun closing(s: Snapshot) = s.phase == Phase.Printing && s.progress > 0.5 && (s.fileProgress >= 0.999 || (s.remaining ?: Double.MAX_VALUE) <= 120)
    }
}
