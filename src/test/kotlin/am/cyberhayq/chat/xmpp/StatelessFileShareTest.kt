package am.cyberhayq.chat.xmpp

import android.app.Application
import im.conversations.android.xml.XmlElementReader
import im.conversations.android.xmpp.model.stanza.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35])
class StatelessFileShareTest {

    private fun message(inner: String): Message =
        XmlElementReader.read("<message xmlns='jabber:client' type='chat'>$inner</message>", Message::class.java)

    private fun share(inner: String): StatelessFileShare? = StatelessFileShare.all(message(inner)).firstOrNull()

    private fun fileSharing(file: String, sources: String) =
        "<file-sharing xmlns='urn:xmpp:sfs:0' disposition='inline'>" +
            "<file xmlns='urn:xmpp:file:metadata:0'>$file</file><sources>$sources</sources></file-sharing>"

    private fun urlData(target: String) = "<url-data xmlns='http://jabber.org/protocol/url-data' target='$target'/>"

    @Test
    fun readsSourceSizeNameAndDescription() {
        val share =
            share(
                fileSharing(
                    "<name>dir/report.pdf</name><size>1234</size><desc> Q3 numbers </desc>",
                    urlData("ftp://example.org/a") + urlData("https://example.org/a.pdf"),
                )
            )
        assertEquals(StatelessFileShare("https://example.org/a.pdf", 1234, "report.pdf", "Q3 numbers"), share)
        assertEquals("https://example.org/a.pdf|1234", share!!.body)
    }

    @Test
    fun badValuesAreDropped() {
        val share =
            share(
                fileSharing(
                    // a right-to-left override would show "exe.pdf" as "fdp.exe"; a uuid name is noise
                    "<name>a‮fdp.exe</name><size>-5</size><desc> </desc>",
                    urlData("https://example.org/b"),
                )
            )!!
        assertEquals("afdp.exe", share.name)
        assertNull(share.size)
        assertNull(share.desc)
        assertEquals("https://example.org/b", share.body)
        val uuidName =
            share(fileSharing("<name>0b1c2d3e-4f50-4617-8293-a4b5c6d7e8f9.jpg</name>", urlData("https://example.org/c")))
        assertNull(uuidName!!.name)
        assertEquals("ab", StatelessFileShare.cleanName("a\u2028b\u2029"))
        // the 255-char cut never splits an emoji
        assertEquals("a".repeat(254), StatelessFileShare.cleanName("a".repeat(254) + "\uD83D\uDE00"))
    }

    @Test
    fun sizeStaysOutOfABodyWithoutExtension() {
        // without an extension the HEAD request names the file type, so the size is not trusted
        assertEquals("https://example.org/upload/x", StatelessFileShare("https://example.org/upload/x", 9, null, null).body)
        // nor with what only looks like one to a decoded path, as the downloader reads the encoded one
        assertEquals("https://example.org/download.", StatelessFileShare("https://example.org/download.", 9, null, null).body)
        assertEquals("https://example.org/a%2Ejpg", StatelessFileShare("https://example.org/a%2Ejpg", 9, null, null).body)
    }

    @Test
    fun textIsTheBodyWithoutFallbacks() {
        val url = "https://example.org/a.pdf"
        val sfs = fileSharing("", urlData(url))
        fun text(fallbacks: String, body: String, accepted: Boolean = true) =
            StatelessFileShare.text(
                message(sfs + fallbacks),
                body,
                if (accepted) listOf(StatelessFileShare(url, null, null, null)) else emptyList(),
            )
        fun sfsRange(range: String) = "<fallback xmlns='urn:xmpp:fallback:0' for='urn:xmpp:sfs:0'><body $range/></fallback>"
        assertNull(text(sfsRange(""), url))
        assertNull(text("", " $url "))
        assertEquals("Q3 report", text("", "Q3 report"))
        // ranges count code points: the emoji is one
        assertEquals("b", text(sfsRange("start='0' end='2'"), "a\uD83D\uDE00b"))
        assertEquals("see it", text(sfsRange("start='0' end='${url.length + 1}'"), "$url\nsee it"))
        // a reply quote leaves the caption too; a range past the body is ignored
        val reply =
            "<reply xmlns='urn:xmpp:reply:0' id='x'/>" +
                "<fallback xmlns='urn:xmpp:fallback:0' for='urn:xmpp:reply:0'><body start='0' end='5'/></fallback>"
        assertEquals("ok", text(reply, "> hi\nok"))
        assertEquals("long", text(sfsRange("start='0' end='99'"), "long"))
        // a share that OOB overrules hides its URL only through an explicit fallback
        assertEquals(url, text("", url, accepted = false))
        assertNull(text(sfsRange(""), url, accepted = false))
        // every span counts; a malformed or half-given one is ignored
        val two =
            "<fallback xmlns='urn:xmpp:fallback:0' for='urn:xmpp:sfs:0'>" +
                "<body start='0' end='4'/><body start='10' end='15'/></fallback>"
        assertEquals("report", text(two, "old report tail"))
        val overlapping =
            "<fallback xmlns='urn:xmpp:fallback:0' for='urn:xmpp:sfs:0'>" +
                "<body start='0' end='6'/><body start='2' end='4'/><body start='3' end='8'/></fallback>"
        assertEquals("ab", text(overlapping, "12345678ab"))
        assertEquals("old", text(sfsRange("start='bad' end='4'"), "old"))
        assertEquals("old", text(sfsRange("end='4'"), "old"))
    }

    @Test
    fun severalSharesOnePerUrlAtMostTen() {
        val shares =
            StatelessFileShare.all(
                message(
                    fileSharing("<name>a.jpg</name>", urlData("https://example.org/a.jpg")) +
                        fileSharing("<name>skip</name>", urlData("ftp://example.org/x")) +
                        fileSharing("<name>again.jpg</name>", urlData("https://example.org/a.jpg")) +
                        (1..12).joinToString("") { fileSharing("", urlData("https://example.org/$it.png")) }
                )
            )
        assertEquals(13, shares.size)
        // the first of two shares with one URL is kept
        assertEquals("a.jpg", shares[0].name)
        val shown = StatelessFileShare.files(shares, null)
        assertEquals(StatelessFileShare.MAX_FILES, shown.size)
        assertEquals((1..9).map { "https://example.org/$it.png" }, shown.drop(1).map { it.url })
        // the file OOB names stays even past the cap
        val oob = StatelessFileShare.files(shares, "https://example.org/12.png")
        assertEquals(StatelessFileShare.MAX_FILES, oob.size)
        assertEquals("https://example.org/12.png", oob[0].url)
        assertEquals("a.jpg", oob[1].name)
    }

    @Test
    fun oobPicksTheFirstFileOrOverrulesThemAll() {
        val shares = listOf("a", "b", "c").map { StatelessFileShare("https://example.org/$it.jpg", null, null, null) }
        assertEquals(shares, StatelessFileShare.files(shares, null))
        assertEquals(
            listOf("b", "a", "c").map { "https://example.org/$it.jpg" },
            StatelessFileShare.files(shares, "https://example.org/b.jpg").map { it.url },
        )
        assertTrue(StatelessFileShare.files(shares, "https://example.org/other.jpg").isEmpty())
    }

    @Test
    fun aBodyOfOnlyTheFilesUrlsIsNoCaption() {
        val shares = listOf("a", "b").map { StatelessFileShare("https://example.org/$it.jpg", null, null, null) }
        val stanza = message(shares.joinToString("") { fileSharing("", urlData(it.url)) })
        assertNull(StatelessFileShare.text(stanza, "https://example.org/a.jpg\nhttps://example.org/b.jpg ", shares))
        assertEquals(
            "https://example.org/a.jpg look",
            StatelessFileShare.text(stanza, "https://example.org/a.jpg look", shares),
        )
        // the spans of every share count
        val spans =
            "<fallback xmlns='urn:xmpp:fallback:0' for='urn:xmpp:sfs:0'><body start='0' end='26'/></fallback>" +
                "<fallback xmlns='urn:xmpp:fallback:0' for='urn:xmpp:sfs:0'><body start='26' end='51'/></fallback>"
        assertEquals(
            "two",
            StatelessFileShare.text(
                message(spans),
                "https://example.org/a.jpg\nhttps://example.org/b.jpg two",
                shares,
            ),
        )
    }

    @Test
    fun noHttpSourceNoShare() {
        assertNull(share(fileSharing("<name>x</name>", urlData("ftp://example.org/x"))))
        assertNull(share(fileSharing("<name>x</name>", "")))
        assertNull(share(fileSharing("<name>x</name>", urlData("https://example.org:70000/x"))))
        assertNull(share("<body>hi</body>"))
    }

    private fun announce(id: String, file: String) =
        "<file-sharing xmlns='urn:xmpp:sfs:0' id='$id' disposition='inline'>" +
            "<file xmlns='urn:xmpp:file:metadata:0'>$file</file></file-sharing>"

    private fun source(announce: String?, id: String?, target: String) =
        (announce?.let { "<attach-to xmlns='urn:xmpp:message-attaching:1' id='$it'/>" } ?: "") +
            "<sources xmlns='urn:xmpp:sfs:0'${id?.let { " id='$it'" } ?: ""}>${urlData(target)}</sources>"

    @Test
    fun anAnnounceNamesFilesWaitingForTheirSources() {
        val files =
            StatelessFileShare.announced(
                message(
                    announce("f1", "<name>dir/a.jpg</name>") +
                        announce("f1", "<name>again.jpg</name>") + // one row per id
                        announce("", "<name>no-id.jpg</name>") +
                        announce("f2", "<media-type>image/jpeg</media-type>")
                )
            )
        assertEquals(listOf(StatelessFileShare.Announced("f1", "a.jpg"), StatelessFileShare.Announced("f2", null)), files)
        // capped: every file is a row
        assertEquals(
            StatelessFileShare.MAX_FILES,
            StatelessFileShare.announced(message((1..12).joinToString("") { announce("f$it", "<name>$it.jpg</name>") })).size,
        )
        // nothing to show: neither a name nor a media type
        assertTrue(StatelessFileShare.announced(message(announce("f1", "<size>5</size>"))).isEmpty())
        // the single-stanza shape (monocles) keeps its own path
        assertTrue(
            StatelessFileShare.announced(
                message(announce("f1", "<name>a.jpg</name>") + fileSharing("<name>b.jpg</name>", urlData("https://example.org/b.jpg")))
            ).isEmpty()
        )
    }

    @Test
    fun aSourceNamesItsAnnounceAndFile() {
        val source = StatelessFileShare.attachedSource(message(source("a1", "f1", "https://example.org/a.jpg")))!!
        assertEquals("a1", source.announceId)
        assertEquals("f1", source.fileId)
        assertEquals("https://example.org/a.jpg", source.share.url)
        assertNull(StatelessFileShare.attachedSource(message(source(null, "f1", "https://example.org/a.jpg"))))
        assertNull(StatelessFileShare.attachedSource(message(source("a1", null, "https://example.org/a.jpg"))))
        // the URL checks of all()
        assertNull(StatelessFileShare.attachedSource(message(source("a1", "f1", "ftp://example.org/a.jpg"))))
        assertNull(StatelessFileShare.attachedSource(message(source("a1", "f1", "https://example.org:70000/a.jpg"))))
    }
}
