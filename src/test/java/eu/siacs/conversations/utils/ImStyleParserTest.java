package eu.siacs.conversations.utils;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** Tatrak: XEP-0393 1.1.1 examples and block rules. A style is "keyword:its text with markers". */
public class ImStyleParserTest {

    private static List<String> styles(final String text) {
        return ImStyleParser.parse(text).stream()
                .map(s -> s.getKeyword() + ":" + text.substring(s.getStart(), s.getEnd() + 1))
                .toList();
    }

    private static void assertStyles(final String text, final String... expected) {
        assertEquals(text, Arrays.asList(expected), styles(text));
    }

    @Test
    public void spanExamplesOfTheSpec() {
        assertStyles("plain span");
        assertStyles("*strong span*", "*:*strong span*");
        assertStyles("plain _emphasis_ plain", "_:_emphasis_");
        assertStyles("`pre` plain *strong*", "`:`pre`", "*:*strong*");
        // preformatted contents are not styled further
        assertStyles("`pre` plain `*strong*`", "`:`pre`", "`:`*strong*`");
        // lazy: the first valid closing directive ends the span
        assertStyles("*strong*plain*", "*:*strong*");
        assertStyles("* plain *strong*", "*:*strong*");
        assertStyles("*`monospace and bold`*", "*:*`monospace and bold`*", "`:`monospace and bold`");
    }

    @Test
    public void notStyled() {
        for (final String text :
                List.of("not strong*", "*not strong", "*not \n strong*", "*not *strong", "**", "***", "****")) {
            assertStyles(text);
        }
    }

    @Test
    public void openingDirectiveAfterADifferentOne() {
        assertStyles("_*both*_", "_:_*both*_", "*:*both*");
        // the '_' never closes, the '*' right after it still opens
        assertStyles("_*strong* plain", "*:*strong*");
        assertStyles("a_*not*");
        // a closing directive is no opener for the next one
        assertStyles("*_*~two~", "*:*_*");
    }

    @Test
    public void blockStartsOnlyAtALineStart() {
        assertStyles("say ```code``` here");
        assertStyles("```\ncode *x*\n```", "```:```\ncode *x*\n```");
        assertStyles("text\n```\ncode\n```\nafter *b*", "```:```\ncode\n```", "*:*b*");
    }

    @Test
    public void crlfClosingLine() {
        assertStyles("```\r\ncode\r\n```\r\nafter *b*", "```:```\r\ncode\r\n```", "*:*b*");
    }

    @Test
    public void restOfTheOpeningLineIsAMarker() {
        final String text = "```ignored\ncode\n```";
        final var block = ImStyleParser.parse(text).get(0);
        assertEquals(0, block.getStart());
        assertEquals(text.length() - 1, block.getEnd());
        assertEquals("```ignored".length(), block.getStartKeywordLength());
        assertEquals(3, block.getEndKeywordLength());
    }

    @Test
    public void unclosedBlockRunsToTheEnd() {
        final String text = "```\ncode *x*";
        assertStyles(text, "```:" + text);
        assertEquals(0, ImStyleParser.parse(text).get(0).getEndKeywordLength());
        // a closing line with more text does not close
        final String extra = "```\ncode\n``` not\nmore";
        assertStyles(extra, "```:" + extra);
        assertEquals(0, ImStyleParser.parse(extra).get(0).getEndKeywordLength());
        // only the opening line
        assertStyles("```kotlin", "```:```kotlin");
    }

    @Test
    public void quoteMarkersInsidePreformattedTextAreLiteral() {
        final var parsed = ImStyleParser.parseMessage("```lang\r\n> *literal*\r\n```\r\n> *quote*", 7);
        assertEquals("```lang\n> *literal*\n```\n*quote*", parsed.text());
        assertEquals(List.of(new ImStyleParser.Quote(24, 31, 1)), parsed.quotes());
        assertEquals(List.of("```", "*"), parsed.styles().stream().map(ImStyleParser.Style::getKeyword).toList());
    }

    @Test
    public void nestedFenceEndsWithItsParentQuote() {
        final var parsed = ImStyleParser.parseMessage(
                "> > ```\n> > > literal\n> *parent*\n*outside*", 7);
        assertEquals("```\n> literal\n*parent*\n*outside*", parsed.text());
        assertEquals(List.of(new ImStyleParser.Quote(0, 13, 2), new ImStyleParser.Quote(0, 22, 1)), parsed.quotes());
        final var block = parsed.styles().get(0);
        assertEquals("```\n> literal", parsed.text().substring(block.getStart(), block.getEnd() + 1));
        assertEquals(0, block.getEndKeywordLength());
        assertEquals(List.of("```", "*", "*"), parsed.styles().stream().map(ImStyleParser.Style::getKeyword).toList());
    }

    @Test
    public void removesOnlyOneWhitespaceAndRecognizesEveryGreaterThanPrefix() {
        final var parsed = ImStyleParser.parseMessage(
                ">  ```\n>5\n>_<\n>\tu\n>\u00a0v\n>\n» literal", 7);
        assertEquals(" ```\n5\n_<\nu\nv\n \n» literal", parsed.text());
        assertEquals(List.of(new ImStyleParser.Quote(0, 15, 1)), parsed.quotes());
        assertEquals(List.of(), parsed.styles());
    }

    @Test
    public void spanBoundariesUseUnicodeWhitespace() {
        assertStyles("x\u00a0*yes*\u0085_no_", "*:*yes*", "_:_no_");
        assertStyles("*\u00a0no* *no\u00a0*");
    }
}
