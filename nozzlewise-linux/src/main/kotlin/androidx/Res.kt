// Fonts and drawings by the names the phone app uses.
package app.printdeck

object R {
    object font { const val atkinson = 1; const val barlow_bold = 2; const val barlow_medium = 3; const val barlow_regular = 4; const val barlow_semibold = 5; const val bitter = 6; const val caprasimo = 7; const val cinzel = 8
        const val fredoka = 9; const val jersey = 10; const val jetbrains_mono = 11; const val nunito = 12; const val oxanium = 13; const val space_grotesk = 14 }
    object drawable { const val ic_mark = 50; const val ic_owl = 51; const val ic_stat = 52; const val bean = 53 }
    private val names = (listOf("", "atkinson", "barlow_bold", "barlow_medium", "barlow_regular", "barlow_semibold", "bitter", "caprasimo", "cinzel", "fredoka", "jersey", "jetbrains_mono", "nunito", "oxanium", "space_grotesk").mapIndexed { i, n -> i to "font/$n.ttf" }
        + listOf(50 to "drawable/ic_mark.xml", 51 to "drawable/ic_owl.xml", 52 to "drawable/ic_stat.xml", 53 to "drawable/bean.webp")).toMap()
    fun name(id: Int) = names.getValue(id)
    fun bytes(id: Int): ByteArray = (R::class.java.getResourceAsStream("/res/${name(id)}") ?: error("${name(id)} is missing")).use { it.readBytes() }
}
