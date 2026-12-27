package app.printdeck

import org.junit.Assert.*
import org.junit.Test
import java.net.URLClassLoader

/** The pieces the app needs on opening must be able to wake up in any order. In 2.1.5 the printer names came first, and that crashed it. */
class StartTest {
    @Test fun `whatever is needed first, the app can start`() {
        val file = if (BuildConfig.U1) "ExtraKt" else "BeanColoursKt"; val parts = listOf(file, "Look", "Repo", "PresetTrouble")
        val urls = System.getProperty("java.class.path").split(java.io.File.pathSeparator).map { java.io.File(it).toURI().toURL() }.toTypedArray()
        for (first in parts) URLClassLoader(urls, ClassLoader.getSystemClassLoader().parent).use { l -> (listOf(first) + parts).forEach { Class.forName("app.printdeck.$it", true, l) } }
    }
}
