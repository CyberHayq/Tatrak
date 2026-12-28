package am.cyberhayq.chat.ui.microblog

import am.cyberhayq.chat.microblog.BlogMarkdown
import am.cyberhayq.chat.microblog.BlogPublisher
import am.cyberhayq.chat.microblog.BlogXhtml
import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextRange
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode

/** The review findings on the post's text and the visual editor of slice 3b-1 (code review 3b-1). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class RichReviewScreenTest {
    @get:Rule val compose = createComposeRule()

    // Code finding 4: a card kept the link opener of the account it was first drawn for.
    @Test
    fun aCardsPostLinkOpensForTheAccountShownNow() {
        val link = "xmpp:alice@example.com?;node=urn:xmpp:microblog:0;item=other"
        var account by mutableStateOf("first")
        show { PostPreview(PostResult.Content(null, link, rich = "[$link]($link)"), account) }
        account = "second"
        compose.waitForIdle()

        tapLink(link)

        val opened = shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity
        assertEquals("the account the post opens for", "second", opened?.getStringExtra("tatrak_post_account_uuid"))
    }

    // Code finding 13: a link whose text is not its target opened without naming the target.
    @Test
    fun aLinkWhoseTextIsNotItsTargetNamesTheTargetBeforeOpening() {
        val other = "xmpp:alice@example.com?;node=urn:xmpp:microblog:0;item=other"
        show { PostBody(PostResult.Content(null, "", rich = "[https://good.example](https://evil.example) and [the other post]($other)"), "account") }

        for ((label, target) in listOf("https://good.example" to "https://evil.example", "the other post" to other)) {
            tapLink(label)
            assertTrue("no question names $target", compose.onAllNodes(hasText(target, substring = true) and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty())
            assertEquals("$label opened before the question", null, shadowOf(ApplicationProvider.getApplicationContext<Application>()).nextStartedActivity)
            compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        }
    }

    // Code finding 14: a nested numbered list was numbered on with the outer one.
    @Test
    fun aNestedNumberedListCountsEachLevelOnItsOwn() {
        show { PostBody(PostResult.Content(null, "", rich = NESTED), "account") }
        assertEquals(listOf("1.", "1.", "2."), numbers())
    }

    // Code finding 14: the editor numbered flat and drew no indent for a nested item.
    @Test
    fun theEditorCountsEachLevelOnItsOwnAndIndentsTheNestedOne() {
        show { RichEditorView(RichEditor(NESTED), true) { true } }
        assertEquals(listOf("1.", "1.", "2."), numbers())
        val lefts = compose.onAllNodes(hasText("1."), useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot.left }
        assertTrue("the nested item is not indented: $lefts", lefts[1] > lefts[0])
    }

    // Code finding 10: Undo put every caret at the end, so typing went to the wrong place.
    @Test
    fun undoOfASplitPutsTheCaretBackWhereItWas() {
        var now = 0L
        val editor = RichEditor("Hello world") { now }
        show { RichEditorView(editor, true) { true } }
        field("Hello world").performTextInputSelection(TextRange(5))
        compose.waitForIdle()
        now += 1_000
        field("Hello world").performTextInput("\n\n")
        compose.waitForIdle()
        assertEquals("the split", 2, editor.blocks.size)

        compose.onNodeWithContentDescription("Undo").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals("the text after Undo", "Hello world", BlogMarkdown.serialize(editor.doc()))
        field("Hello world").performTextInput("X")

        assertTrue("typing after Undo went elsewhere: ${editor.doc()}", compose.onAllNodes(hasSetTextAction() and hasText("HelloX world")).fetchSemanticsNodes().isNotEmpty())
    }

    // Code finding 9: a style the Markdown cannot hold was applied and lost on the round trip.
    @Test
    fun aStyleTheMarkdownCannotHoldIsRefusedAndTheDocumentRoundTrips() {
        // Italic over "(b" right after a letter: neither `*` nor `_` opens there in CommonMark.
        val editor = RichEditor("a(b)c")
        show { RichEditorView(editor, true) { true } }
        field("a(b)c").performTextInputSelection(TextRange(1, 3))

        // As the screen tests tap: a touch click did not reach the toolbar under Robolectric.
        compose.onNodeWithContentDescription("Italic").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()

        val doc = BlogMarkdown.normalize(editor.doc())
        assertEquals("the document after Italic", doc, BlogMarkdown.parse(BlogMarkdown.serialize(doc)))
        assertTrue("the style the Markdown cannot hold is kept: $doc", doc.blocks.flatMap { it.runs }.all { it.styles.isEmpty() })
    }

    // Review of the 3b-1 fixes, 2: "!" typed right before a link was saved as an image, so the "!" and the link were lost.
    @Test
    fun anExclamationMarkTypedBeforeALinkIsKept() {
        var saved = "[site](https://example.org)"
        val editor = RichEditor(saved)
        show { RichEditorView(editor, true) { saved = it; true } }
        field("site").performTextInputSelection(TextRange(0))
        field("site").performTextInput("Wow!")
        compose.waitForIdle()

        assertEquals("the text saved in $saved", "Wow!site", BlogMarkdown.visibleText(saved))
        assertEquals("outside the subset in $saved", emptyList<String>(), BlogMarkdown.unsupported(saved))
        assertEquals("the text reopened from $saved", BlogMarkdown.normalize(editor.doc()), RichEditor(saved).doc())
        val xhtml = BlogPublisher.xml(BlogXhtml.render(BlogMarkdown.parse(saved)))
        assertTrue("the XHTML of $saved: $xhtml", "Wow!" in xhtml && "https://example.org" in xhtml)
    }

    // Review of the 3b-1 fixes, 2: a typed character a style cannot end on was saved with literal markers around it.
    @Test
    fun aStyleTheMarkdownCannotHoldOnTypedTextComesOffAndTheTextStays() {
        var saved = "*ab*c"
        val editor = RichEditor(saved)
        show { RichEditorView(editor, true) { saved = it; true } }
        field("abc").performTextInputSelection(TextRange(2))
        field("abc").performTextInput("(")
        compose.waitForIdle()

        assertEquals("the text saved in $saved", "ab(c", BlogMarkdown.visibleText(saved))
        assertEquals("the text on screen against $saved", BlogMarkdown.parse(saved), BlogMarkdown.normalize(editor.doc()))
        assertEquals("the notice", "This style cannot be kept here", ShadowToast.getTextOfLatestToast())
    }

    // Review of the 3b-1 fixes, 6: a link the card cut kept opening its whole target from the few letters left of it.
    @Test
    fun aLinkTheCardCutsOpensNothingAndAWholeOneStillOpens() {
        val rich = "https://example.com/a " + "x".repeat(173) + " [the docs](https://example.org/docs) and more text after it"
        show { PostPreview(PostResult.Content(null, BlogMarkdown.visibleText(rich), rich = rich, format = BlogMarkdown.Format.ARTICLE), "account") }
        val links = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
            .flatMap { text -> text.getLinkAnnotations(0, text.length).map { (it.item as LinkAnnotation.Url).url } }
        assertEquals(listOf("https://example.com/a"), links)
    }

    // Review of the 3b-1 fixes, round 3, 1: a character typed beside a link took the link off when a style had to come off.
    @Test
    fun aCharacterTypedBesideALinkKeepsTheLink() {
        var saved = "[x](https://example.org)*(ab*"
        val editor = RichEditor(saved)
        show { RichEditorView(editor, true) { saved = it; true } }
        field("x(ab").performTextInputSelection(TextRange(1))
        field("x(ab").performTextInput("z")
        compose.waitForIdle()

        assertEquals("the text saved in $saved", "xz(ab", BlogMarkdown.visibleText(saved))
        assertTrue("the link saved in $saved", "](https://example.org)" in saved)
        assertTrue("the link reopened from $saved", RichEditor(saved).doc().blocks.flatMap { it.runs }.any { it.url == "https://example.org" })
        val xhtml = BlogPublisher.xml(BlogXhtml.render(BlogMarkdown.parse(saved)))
        assertTrue("the link in the XHTML of $saved: $xhtml", Regex("href=[\"']https://example.org[\"']").containsMatchIn(xhtml))
    }

    // Review of the 3b-1 fixes, round 3, 4: a large post the parse cache did not hold was parsed on the main thread, and
    // "large" counted UTF-16 units: 6,000 characters of "€" are 18,000 bytes.
    @Test
    fun aLargePostIsParsedOffTheMainThread() = assertParsedOffTheMainThread(card = false)

    @Test
    fun aLargePostsCardIsParsedOffTheMainThread() = assertParsedOffTheMainThread(card = true)

    private fun assertParsedOffTheMainThread(card: Boolean) {
        // A text of its own per test: the parse cache would hand the second test the first one's reading.
        val rich = (1..150).joinToString("\n\n") { "€".repeat(40) + " paragraph $it" + if (card) " card" else "" }
        val mains = java.util.Collections.synchronizedList(mutableListOf<Boolean>())
        BlogMarkdown.parsing = { if (it == rich) mains += android.os.Looper.getMainLooper().isCurrentThread }
        try {
            val content = PostResult.Content(null, "", rich = rich, format = BlogMarkdown.Format.ARTICLE)
            show { if (card) PostPreview(content, "account") else PostBody(content, "account") }
            compose.waitUntil(5_000) { compose.onAllNodes(hasText("paragraph 1", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        } finally {
            BlogMarkdown.parsing = {}
        }
        assertTrue("not parsed", mains.isNotEmpty())
        assertEquals("parsed on the main thread", emptyList<Boolean>(), mains.filter { it })
    }

    // Re-review of the 3b-1 merge, 2: after a paste that starts new blocks the caret stood before the pasted text.
    @Test
    fun typingAfterAPasteOfSeveralBlocksGoesOnAfterIt() {
        for ((source, paste, expected) in listOf(
            Triple("", "one\r\n\r\ntwo\r\n\r\nthree", listOf("one", "two", "three!")),
            Triple("", "one\n\ntwo", listOf("one", "two!")),
            Triple("# Title", " one\r\ntwo", listOf("Title one", "two!")),
            Triple("- item", " one\r\ntwo", listOf("item one", "two!")),
        )) {
            val editor = RichEditor(source)
            present { RichEditorView(editor, true) { true } }
            compose.waitForIdle()
            val field = compose.onAllNodes(hasSetTextAction())[0]
            field.performTextInputSelection(TextRange(editor.blocks[0].state.text.length))
            field.performTextInput(paste)
            compose.waitForIdle()
            compose.onAllNodes(hasSetTextAction())[expected.lastIndex].performTextInput("!")
            compose.waitForIdle()

            assertEquals("after a paste of ${paste.replace("\r", "\\r").replace("\n", "\\n")} in '$source'", expected, editor.doc().blocks.map { it.text })
        }
    }

    // Re-review of the 3b-1 merge, residual 1: the bound was checked before the Windows line breaks became shorter.
    @Test
    fun aPasteThatFitsOnceItsLineBreaksAreConvertedIsTaken() {
        val editor = RichEditor("```\na\n```")
        show { RichEditorView(editor, true) { true } }
        compose.waitForIdle()
        val line = "x".repeat(80)
        val paste = List(400) { line }.joinToString("") { "$it\r\n" }
        assertEquals("the paste in UTF-16 units", 32_800, paste.length)
        field("a").performTextInputSelection(TextRange(0, 1))
        field("a").performTextInput(paste)
        compose.waitForIdle()

        assertEquals(paste.replace("\r", ""), editor.blocks[0].state.text.toString())
    }

    // Review of 0.9.0, 3: a carriage return at the end of a paste took the block's own next line break with it.
    @Test
    fun aPasteEndingInACarriageReturnKeepsTheLineBreakAfterIt() {
        for ((selected, paste, expected) in listOf(
            Triple(TextRange(1), "X\r", "AX\n\nB"),
            Triple(TextRange(1), "X\r\n", "AX\n\nB"),
            Triple(TextRange(1), "X\r\nY\rZ", "AX\nY\nZ\nB"),
            Triple(TextRange(1, 2), "X\r\n", "AX\nB"),
            Triple(TextRange(0, 3), "X\r\nY", "X\nY"),
        )) {
            val editor = RichEditor("```\nA\nB\n```")
            present { RichEditorView(editor, true) { true } }
            compose.waitForIdle()
            val field = compose.onAllNodes(hasSetTextAction())[0]
            field.performTextInputSelection(selected)
            field.performTextInput(paste)
            compose.waitForIdle()

            assertEquals("${paste.replace("\r", "\\r").replace("\n", "\\n")} over $selected", expected, editor.blocks[0].state.text.toString())
        }
    }

    private var shown by mutableStateOf<(@Composable () -> Unit)?>(null)

    /** As [show], again for each content in one test. */
    private fun present(content: @Composable () -> Unit) {
        if (shown == null) show { androidx.compose.runtime.key(shown) { shown?.invoke() } }
        shown = content
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent { MaterialTheme { content() } }

    private fun field(text: String) = compose.onNode(hasSetTextAction() and hasText(text))

    private fun numbers(): List<String> =
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }.filter { Regex("\\d+\\.").matches(it) }

    /** Taps the link whose text is exactly [label], as a tap on it does. */
    private fun tapLink(label: String) {
        val link = compose.onAllNodes(hasText(label, substring = true), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
            .firstNotNullOf { text -> text.getLinkAnnotations(0, text.length).firstOrNull { text.substring(it.start, it.end) == label }?.item }
        compose.runOnUiThread { (link as LinkAnnotation).linkInteractionListener!!.onClick(link) }
        compose.waitForIdle()
    }

    private companion object {
        const val NESTED = "1. a\n   1. b\n2. c"
    }
}
