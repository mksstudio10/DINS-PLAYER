package com.dinsplayer.app.core.network

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPlaylistExtractorTest {

    @Test
    fun extractsXtgemStyleWebHiddenM3uAfterLargeHtmlHeaderAndStripsAdFooter() = runBlocking {
        val headerBlock = buildString {
            append("<!DOCTYPE html><html><head><title>XtGem.com</title><style>")
            repeat(1400) { append(".cls$it{color:#fff;margin:0;padding:0;}") }
            append("</style><script>var a='https://example.com/ad.js';</script></head>")
            append("<body><div class=\"box\">Decoy page</div></body></html>\n")
        }
        assertTrue(headerBlock.length > 45_000)

        val embeddedHtml = buildString {
            append(headerBlock)
            append("""<noscript><div data-xtcontainer="container" class="xt_container"></div>#EXTM3U url-tvg="https://beetv.my.id/epg.php"""")
            append("\n\n")
            append("""#EXTINF:-1 tvg-name="tvOne" group-title="Nasional",tvOne""")
            append("\n")
            append("https://op-flashcon.example.test/h/h40/01.m3u8?app_type=web&amp;userid=abc&amp;chname=tvOne\n")
            append("""#EXTINF:-1 group-title="SPORTS",SPORT 2""")
            append("\n")
            append("#EXTVLCOPT:http-user-agent=CustomUA\n")
            append("#EXTVLCOPT:http-referer=https://webtv.example.test/\n")
            append("#KODIPROP:inputstream.adaptive.manifest_type=dash\n")
            append("#KODIPROP:inputstream.adaptive.license_type=clearkey\n")
            append("#KODIPROP:inputstream.adaptive.license_key=11223344556677889900112233445566:4b80724d0ef86bcb2c21f7999d67739d\n")
            append("https://dash2.example.test/stream/sport2/playlist_cenc.mpd\n\n")
            append(
                """<style type="text/css">html{padding-top:26px;}</style>""" +
                    """<iframe src="https://xtgem.com/__xt_authbar"></iframe>""" +
                    """<div><a href="http://xtgem.com/click?a=1&amp;b=2">Snack's 1967&#187;</a></div>""" +
                    """<script type="text/javascript">(function(){var x='https://ad.example.test/js';})();</script>""" +
                    """</body></html>"""
            )
        }

        assertEquals(WebPlaylistExtractor.PeekKind.WEB_EMBEDDED_M3U, WebPlaylistExtractor.classifyPeek(embeddedHtml))
        assertTrue(WebPlaylistExtractor.isPlaylistContent(embeddedHtml))

        val extracted = WebPlaylistExtractor.extractM3u(embeddedHtml)!!
        assertTrue(extracted.startsWith("#EXTM3U url-tvg=\"https://beetv.my.id/epg.php\""))
        assertTrue(extracted.contains("https://op-flashcon.example.test/h/h40/01.m3u8?app_type=web&userid=abc&chname=tvOne"))
        assertFalse(extracted.contains("&amp;"))
        assertFalse(extracted.contains("xt_authbar"))
        assertFalse(extracted.contains("Snack's 1967"))

        val channels = M3uParser.parseM3uString(playlistId = 1L, m3u = embeddedHtml)
        assertEquals(2, channels.size)
        assertEquals("tvOne", channels[0].name)
        assertEquals(
            "https://op-flashcon.example.test/h/h40/01.m3u8?app_type=web&userid=abc&chname=tvOne",
            channels[0].url,
        )
        assertEquals(1, channels[0].resolvedSources().size)

        val sport2 = channels[1]
        assertEquals("SPORT 2", sport2.name)
        assertEquals("https://dash2.example.test/stream/sport2/playlist_cenc.mpd", sport2.url)
        assertEquals("CustomUA", sport2.userAgent)
        assertEquals("https://webtv.example.test/", sport2.referer)
        assertEquals("clearkey", sport2.drmScheme)
        assertEquals(1, sport2.resolvedSources().size)
    }

    @Test
    fun extractsM3uHiddenInsideHtmlCommentAndBrTagsAndContainers() = runBlocking {
        val commented = """
            <html><body>
            <!--#EXTM3U
            #EXTINF:-1,CH1
            https://a.test/1.m3u8-->
            </body></html>
        """.trimIndent()

        val commentedChannels = M3uParser.parseM3uString(playlistId = 2L, m3u = commented)
        assertEquals(1, commentedChannels.size)
        assertEquals("CH1", commentedChannels[0].name)
        assertEquals("https://a.test/1.m3u8", commentedChannels[0].url)

        val brContainer = """
            <html><body>
            <div style="display:none">#EXTM3U<br>#EXTINF:-1 group-title=&quot;News &amp; Info&quot;,TV &lt;3<br/>https://a.test/live.m3u8?a=1&amp;b=2</div>
            </body></html>
        """.trimIndent()

        val brChannels = M3uParser.parseM3uString(playlistId = 3L, m3u = brContainer)
        assertEquals(1, brChannels.size)
        assertEquals("TV <3", brChannels[0].name)
        assertEquals("News & Info", brChannels[0].groupTitle)
        assertEquals("https://a.test/live.m3u8?a=1&b=2", brChannels[0].url)
    }

    @Test
    fun ignoresExtm3uMentionInHtmlTitleAndStartsAtRealPlaylist() = runBlocking {
        val html = """
            <html>
            <head><title>Free #EXTM3U List</title></head>
            <body>
            <p>Welcome</p>
            <pre>#EXTM3U
            #EXTINF:-1,CH1
            https://a.test/1.m3u8</pre>
            </body>
            </html>
        """.trimIndent()

        val startIdx = WebPlaylistExtractor.findM3uStart(html)
        assertTrue(startIdx > html.indexOf("<pre>"))

        val channels = M3uParser.parseM3uString(playlistId = 4L, m3u = html)
        assertEquals(1, channels.size)
        assertEquals("CH1", channels[0].name)
        assertEquals("https://a.test/1.m3u8", channels[0].url)
    }

    @Test
    fun rejectsNormalHtmlPagesAndTutorialPagesMentioningExtm3u() {
        val regularHtml = """
            <!DOCTYPE html>
            <html>
            <head>
                <link rel="stylesheet" href="https://cdn.example.test/style.css">
                <script src="https://cdn.example.test/app.js"></script>
            </head>
            <body>
                <a href="https://example.test/about">About</a>
            </body>
            </html>
        """.trimIndent()

        assertEquals(WebPlaylistExtractor.PeekKind.HTML_NEED_MORE, WebPlaylistExtractor.classifyPeek(regularHtml))
        assertFalse(WebPlaylistExtractor.isPlaylistContent(regularHtml))
        assertNull(WebPlaylistExtractor.extractM3u(regularHtml))

        val tutorialHtml = """
            <html><body>
            <h1>M3U Format Guide</h1>
            <p>An M3U file starts with #EXTM3U.</p>
            </body></html>
        """.trimIndent()

        assertFalse(WebPlaylistExtractor.isPlaylistContent(tutorialHtml))
        assertNull(WebPlaylistExtractor.extractM3u(tutorialHtml))
    }

    @Test
    fun leavesPlainM3uAndPlainUrlListsUntouched() {
        val plainM3u = """
            #EXTM3U
            #EXTINF:-1 group-title="News",CNN
            https://cdn1.example.com/cnn.m3u8
        """.trimIndent()

        assertEquals(WebPlaylistExtractor.PeekKind.M3U, WebPlaylistExtractor.classifyPeek(plainM3u))
        assertTrue(WebPlaylistExtractor.isPlaylistContent(plainM3u))
        assertSame(plainM3u, WebPlaylistExtractor.normalizeIfEmbedded(plainM3u))

        val urlList = """
            https://a.test/1.m3u8
            https://a.test/2.m3u8
        """.trimIndent()

        assertEquals(WebPlaylistExtractor.PeekKind.URL_LIST, WebPlaylistExtractor.classifyPeek(urlList))
        assertTrue(WebPlaylistExtractor.isPlaylistContent(urlList))
        assertSame(urlList, WebPlaylistExtractor.normalizeIfEmbedded(urlList))
    }

    @Test
    fun stripsInjectedHtmlFooterFromPlainM3u() = runBlocking {
        val plainWithFooter = """
            #EXTM3U
            #EXTINF:-1,Channel One
            https://cdn.example.test/one.m3u8
            <script>var tracking = "https://ad.example.test/track.js";</script></body></html>
        """.trimIndent()

        val channels = M3uParser.parseM3uString(playlistId = 5L, m3u = plainWithFooter)
        assertEquals(1, channels.size)
        assertEquals("Channel One", channels[0].name)
        assertEquals(1, channels[0].resolvedSources().size)
        assertEquals("https://cdn.example.test/one.m3u8", channels[0].url)
    }

    @Test
    fun mediumPlainM3uIn16To32KbWindowDoesNotThrowAndParsesCleanly() = runBlocking {
        val mediumM3u = buildString {
            append("#EXTM3U\n")
            var i = 1
            while (length < 20_000) {
                append("#EXTINF:-1 group-title=\"Semua\",Channel $i\n")
                append("https://stream.example.test/ch$i/playlist.m3u8\n")
                i++
            }
        }
        assertTrue(mediumM3u.length in 16_384..32_767)
        assertSame(mediumM3u, WebPlaylistExtractor.normalizeIfEmbedded(mediumM3u))
        val channels = M3uParser.parseM3uString(playlistId = 6L, m3u = mediumM3u)
        assertTrue(channels.isNotEmpty())
    }

    @Test
    fun skipsExtinfInsideScriptAndRejectsHtmlWithNoUrls() = runBlocking {
        val proseOnlyHtml = """
            <html><body>
            <p>Sample line: #EXTINF:-1,Example Channel</p>
            </body></html>
        """.trimIndent()
        assertFalse(WebPlaylistExtractor.isPlaylistContent(proseOnlyHtml))
        assertNull(WebPlaylistExtractor.extractM3u(proseOnlyHtml))

        val scriptBeforeReal = """
            <html><head><script>var sample = "#EXTINF:-1,Fake";</script></head>
            <body>
            <pre>#EXTM3U
            #EXTINF:-1,Real TV
            https://real.example.test/live.m3u8</pre>
            </body></html>
        """.trimIndent()
        val channels = M3uParser.parseM3uString(playlistId = 7L, m3u = scriptBeforeReal)
        assertEquals(1, channels.size)
        assertEquals("Real TV", channels[0].name)
        assertEquals("https://real.example.test/live.m3u8", channels[0].url)
    }

    @Test
    fun parsesInlineClearKeyJsonDataUriAndQueryStreamHeaders() = runBlocking {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,JSON DRM
            #KODIPROP:inputstream.adaptive.license_type=org.w3.clearkey
            #KODIPROP:inputstream.adaptive.license_key={"keys":[{"kty":"oct","k":"AAA","kid":"BBB"}],"type":"temporary"}
            #KODIPROP:inputstream.adaptive.stream_headers=Referer=https://site.test/p?a=1&b=2&User-Agent=My%20Agent+1
            https://cdn.example.test/stream1.mpd
            #EXTINF:-1,Data URI DRM
            #KODIPROP:inputstream.adaptive.license_key=data:application/json,{"keys":[]}
            https://cdn.example.test/stream2.mpd
        """.trimIndent()

        val channels = M3uParser.parseM3uString(playlistId = 8L, m3u = m3u)
        assertEquals(2, channels.size)

        assertEquals("clearkey", channels[0].drmScheme)
        assertEquals("""{"keys":[{"kty":"oct","k":"AAA","kid":"BBB"}],"type":"temporary"}""", channels[0].drmLicenseUri)
        assertEquals("https://site.test/p?a=1&b=2", channels[0].referer)
        assertEquals("My Agent+1", channels[0].userAgent)

        assertEquals("clearkey", channels[1].drmScheme)
        assertEquals("data:application/json,{\"keys\":[]}", channels[1].drmLicenseUri)
    }
}
