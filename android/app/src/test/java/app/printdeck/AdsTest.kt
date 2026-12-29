import app.printdeck.Ads
import app.printdeck.Ads.Kind.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AdsTest {
    private fun ads(vararg l: String) = Ads(listOf(l.joinToString("\n").reader().buffered()))
    private val page = "https://www.three-drop.com/models"

    @Test fun rules() {
        val a = ads("! note", "||bad.com^", "||cdn.net/ads/*.js^\$script,third-party", "/banner/*/img^", "|https://start.org/x|", "||own.com^\$~third-party", "&ad_box_", "||only.com^\$domain=three-drop.com|~www.three-drop.com", "||here.com^\$domain=three-drop.com", "@@||bad.com/good.js\$script", "x.com##.ad", "||pop.com^\$popup", "/re[0-9]/", "@@||shop.com^\$document", "*\$image", "||pic.com^\$~image")
        assertTrue(a.blocks("https://bad.com/", page, Image)); assertTrue(a.blocks("https://x.y.BAD.com:8080/a?b", page, Xhr)); assertFalse(a.blocks("https://notbad.com/", page, Image)); assertFalse(a.blocks("https://bad.com.org/", page, Image)); assertFalse(a.blocks("https://fine.com/?u=https://bad.com/", page, Image))
        assertFalse(a.blocks("https://bad.com/good.js", page, Script)); assertTrue(a.blocks("https://bad.com/good.js", page, Image))
        assertTrue(a.blocks("https://a.cdn.net/ads/1/x.js?q", page, Script)); assertFalse(a.blocks("https://a.cdn.net/ads/1/x.js", page, Image)); assertFalse(a.blocks("https://a.cdn.net/ads/1/x.js", "https://cdn.net/", Script)); assertFalse(a.blocks("https://a.cdn.net/ads/1/x.jsx", page, Script))
        assertTrue(a.blocks("https://q.com/banner/3/4/img", page, Image)); assertFalse(a.blocks("https://q.com/banner/3/4/imgs", page, Image))
        assertTrue(a.blocks("https://start.org/x", page, Other)); assertFalse(a.blocks("https://start.org/xy", page, Other))
        assertTrue(a.blocks("https://a.own.com/", "https://b.own.com/", Image)); assertFalse(a.blocks("https://own.com/", page, Image)); assertTrue(a.blocks("https://q.com/?a&ad_box_7", page, Image))
        assertTrue(a.blocks("https://here.com/", page, Image)); assertFalse(a.blocks("https://here.com/", "https://else.com/", Image)); assertFalse(a.blocks("https://only.com/", page, Image))
        assertFalse(a.blocks("https://bad.com/", "https://shop.com/", Image)); assertFalse(a.blocks("https://pop.com/", page, Image)); assertFalse(a.blocks("https://q.com/re7", page, Image))
        assertFalse(a.blocks("https://pic.com/", page, Image)); assertTrue(a.blocks("https://pic.com/", page, Script)); assertFalse(a.blocks("blob:https://bad.com/1", page, Image))
    }

    @Test fun hiding() {
        val a = ads("cults3d.com,~en.cults3d.com##.zone", "cults3d.com##a[href^=\"https://x.com/\"]", "##.every", "cults3d.com#?#.x:has-text(ad)", "shop.com##.ad", "shop.com#@#.ad", "@@||plain.com^\$elemhide", "plain.com##.ad", "bad.com##.a{color:red}")
        assertEquals(".zone{display:none!important}\na[href^=\"https://x.com/\"]{display:none!important}\n", a.hides("www.Cults3d.com")); assertFalse(".zone" in a.hides("en.cults3d.com")); assertEquals("", a.hides("notcults3d.com"))
        for (h in listOf("shop.com", "plain.com", "www.plain.com", "bad.com", "", "com")) assertEquals(h, "", a.hides(h)); assertFalse(a.blocks("https://plain.com/x", page, Image))
        val all = Ads.load(File("/nowhere")); assertTrue(".cultszone{" in all.hides("cults3d.com")); assertTrue("jlc3dp" in all.hides("cults3d.com")); assertEquals("", all.hides("www.three-drop.com"))
    }

    /** A web view only says what it accepts. */
    @Test fun kinds() {
        val a = ads("||bad.com^\$script", "||both.com^", "@@||both.com/api^\$xmlhttprequest"); fun on(accept: String, u: String) = a.blocks(u, page, *Ads.kinds(accept, u))
        assertTrue(on("*/*", "https://bad.com/tag?x=a.png")); assertTrue(on("*/*", "https://bad.com/a.js?v=1")); assertFalse(on("image/avif,image/webp,*/*;q=0.8", "https://bad.com/a")); assertFalse(on("text/html,application/xhtml+xml,*/*;q=0.8", "https://bad.com/a"))
        assertTrue(on("*/*", "https://both.com/x")); assertFalse(on("*/*", "https://both.com/api/x")); assertTrue(on("", "https://both.com/x")); assertTrue(on("application/json", "https://both.com/x"))
    }

    /** With the lists that come with the app: adverts go, and the sites with models keep working. */
    @Test fun lists() {
        val t = System.nanoTime(); val a = Ads.load(File("/nowhere")); val ms = (System.nanoTime() - t) / 1_000_000; assertTrue("${a.size}", a.size > 100_000)
        for (u in listOf("https://securepubads.g.doubleclick.net/tag/js/gpt.js", "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", "https://www.google-analytics.com/analytics.js", "https://static.criteo.net/js/ld/publishertag.js")) assertTrue(u, a.blocks(u, page, Script))
        val good = listOf("https://www.three-drop.com/app.js", "https://three-drop.com/api/search?q=ad", "https://accounts.google.com/gsi/client", "https://cdn.thingiverse.com/assets/a.stl", "https://media.printables.com/media/prints/1/x.webp", "https://api.printables.com/graphql/", "https://makerworld.bblmw.com/makerworld/model/x.3mf", "https://www.gstatic.com/recaptcha/releases/x/recaptcha__en.js", "https://challenges.cloudflare.com/turnstile/v0/api.js", "https://fonts.googleapis.com/css2?family=Inter", "https://cdnjs.cloudflare.com/ajax/libs/three.js/r128/three.min.js", "https://js.stripe.com/v3/")
        for (u in good) assertFalse(u, a.blocks(u, page, if (u.endsWith("js")) Script else Xhr))
        val t2 = System.nanoTime(); repeat(2000) { a.blocks(good[it % good.size] + "?n=$it", page, Script) }; println("    ADS ${a.size} rules in $ms ms, ${(System.nanoTime() - t2) / 2_000_000} us each")
    }
}
