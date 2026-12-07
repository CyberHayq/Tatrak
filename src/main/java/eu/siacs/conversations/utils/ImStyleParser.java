/*
 * Copyright (c) 2017, Daniel Gultsch All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without modification,
 * are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation and/or
 * other materials provided with the distribution.
 *
 * 3. Neither the name of the copyright holder nor the names of its contributors
 * may be used to endorse or promote products derived from this software without
 * specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
 * ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

package eu.siacs.conversations.utils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ImStyleParser {

    private static final List<Character> KEYWORDS = Arrays.asList('*', '_', '~', '`');
    private static final List<Character> NO_SUB_PARSING_KEYWORDS = List.of('`');

    public static List<Style> parse(CharSequence text) {
        return parse(text, 0, text.length() - 1);
    }

    public static List<Style> parse(CharSequence text, int start, int end) {
        final List<Style> styles = new ArrayList<>();
        for (int line = start; line <= end; ) {
            final int lineEnd = seekLineEnd(text, line, end);
            if ((line == 0 || text.charAt(line - 1) == '\n') && isFence(text, line, lineEnd)) {
                final int close = seekEndBlock(text, lineEnd + 1, end);
                styles.add(
                        new Style(
                                "```", line, close < 0 ? end : close, lineEnd - line,
                                close < 0 ? 0 : 3));
                line = close < 0 ? end + 1 : seekLineEnd(text, close, end) + 1;
            } else {
                parseSpans(text, line, lineEnd - 1, styles);
                line = lineEnd + 1;
            }
        }
        return styles;
    }

    // Tatrak: the active fence belongs to the deepest open quote (or the message itself).
    public static StyledMessage parseMessage(final CharSequence text, final int maxQuoteDepth) {
        final var body = new StringBuilder(text.length());
        final List<Style> styles = new ArrayList<>();
        final List<Quote> quotes = new ArrayList<>();
        final int[] quoteStarts = new int[maxQuoteDepth];
        int quoteDepth = 0;
        int fence = -1;
        int openingLength = 0;
        for (int line = 0; line <= text.length(); ) {
            final int next = seekLineEnd(text, line, text.length() - 1);
            final int end =
                    next > line && next < text.length() && text.charAt(next - 1) == '\r'
                            ? next - 1
                            : next;
            int content = line;
            int depth = 0;
            while (content < end
                    && text.charAt(content) == '>'
                    && (fence < 0 || depth < quoteDepth)) {
                if (depth >= quoteDepth && depth < maxQuoteDepth) {
                    quoteStarts[depth] = body.length();
                }
                ++depth;
                ++content;
                if (content < end && isWhitespace(text.charAt(content))) {
                    ++content;
                }
            }
            if (depth < quoteDepth) {
                final int previousEnd = body.length() - 1;
                if (fence >= 0) {
                    styles.add(new Style("```", fence, previousEnd - 1, openingLength, 0));
                    fence = -1;
                }
                closeQuotes(quotes, quoteStarts, quoteDepth, depth, previousEnd);
            }
            quoteDepth = depth;
            final int start = body.length();
            body.append(text, content, end);
            if (depth > 0 && content == end) {
                body.append(' '); // A quote bar needs a span even on an empty line.
            }
            if (isFence(text, content, end)) {
                if (fence < 0) {
                    fence = start;
                    openingLength = end - content;
                } else if (end == content + 3) {
                    styles.add(new Style("```", fence, body.length() - 1, openingLength, 3));
                    fence = -1;
                }
            } else if (fence < 0) {
                parseSpans(body, start, body.length() - 1, styles);
            }
            if (next == text.length()) {
                break;
            }
            body.append('\n');
            line = next + 1;
        }
        if (fence >= 0) {
            styles.add(new Style("```", fence, body.length() - 1, openingLength, 0));
        }
        closeQuotes(quotes, quoteStarts, quoteDepth, 0, body.length());
        return new StyledMessage(body.toString(), styles, quotes, fence >= 0);
    }

    private static void closeQuotes(
            List<Quote> quotes, int[] starts, int depth, int remaining, int end) {
        for (int level = Math.min(depth, starts.length); level > remaining; --level) {
            quotes.add(new Quote(starts[level - 1], end, level));
        }
    }

    public record Quote(int start, int end, int depth) {}

    public record StyledMessage(
            String text, List<Style> styles, List<Quote> quotes, boolean endsInPreformattedBlock) {}

    private static void parseSpans(CharSequence text, int start, int end, List<Style> styles) {
        boolean afterOpener = false; // Tatrak: the previous character is an opening directive
        for (int i = start; i <= end; ++i) {
            char c = text.charAt(i);
            // Tatrak: XEP-0393 1.1.1, an opener is at the start, after whitespace or right after
            // a different opening directive (tracked forward, so a closer never counts)
            final boolean opening =
                    precededByWhiteSpace(text, i, start)
                            || (afterOpener && text.charAt(i - 1) != c);
            afterOpener = false;
            if (KEYWORDS.contains(c)
                    && opening // Tatrak
                    && !followedByWhitespace(text, i, end)) {
                afterOpener = true;
                int to = seekEnd(text, c, i + 1, end);
                if (to > i + 1) {
                    styles.add(new Style(c, i, to));
                    if (!NO_SUB_PARSING_KEYWORDS.contains(c)) {
                        parseSpans(text, i + 1, to - 1, styles);
                    }
                    i = to;
                    afterOpener = false; // Tatrak: a closing directive opens nothing after it
                }
            }
        }
    }

    private static boolean isFence(CharSequence text, int start, int end) {
        return end - start >= 3
                && text.charAt(start) == '`'
                && text.charAt(start + 1) == '`'
                && text.charAt(start + 2) == '`';
    }

    // XEP-0393 includes Unicode White_Space and all separator categories.
    private static boolean isWhitespace(char c) {
        return (c >= '\t' && c <= '\r') || c == '\u0085' || Character.isSpaceChar(c);
    }

    private static boolean precededByWhiteSpace(CharSequence text, int index, int start) {
        return index == start || isWhitespace(text.charAt(index - 1));
    }

    private static boolean followedByWhitespace(CharSequence text, int index, int end) {
        return index >= end || isWhitespace(text.charAt(index + 1));
    }

    private static int seekEnd(CharSequence text, char needle, int start, int end) {
        for (int i = start; i <= end; ++i) {
            if (text.charAt(i) == needle && !isWhitespace(text.charAt(i - 1))) {
                return i;
            }
        }
        return -1;
    }

    // Tatrak: the end of a line of only ``` from start on, or -1 when there is none
    private static int seekEndBlock(CharSequence text, int start, int end) {
        for (int i = start; i <= end; ) {
            final int lineEnd = seekLineEnd(text, i, end);
            if (isFence(text, i, lineEnd) && isFenceLineEnd(text, i + 3, lineEnd)) {
                return i + 2;
            }
            i = lineEnd + 1;
        }
        return -1;
    }

    // Tatrak: nothing but an optional '\r' (a CRLF body) between the fence and the line end
    private static boolean isFenceLineEnd(CharSequence text, int index, int lineEnd) {
        return lineEnd == index || (lineEnd == index + 1 && text.charAt(index) == '\r');
    }

    // Tatrak: the index of the '\n' ending the line at index, or end + 1
    private static int seekLineEnd(CharSequence text, int index, int end) {
        while (index <= end && text.charAt(index) != '\n') {
            ++index;
        }
        return index;
    }

    public static class Style {

        private final String keyword;
        private final int start;
        private final int end;
        // Tatrak: a block's markers are its whole first line and, when closed, its last line
        private final int startKeywordLength;
        private final int endKeywordLength;

        public Style(char character, int start, int end) {
            this(String.valueOf(character), start, end);
        }

        public Style(String keyword, int start, int end) {
            this(keyword, start, end, keyword.length(), keyword.length());
        }

        public Style(
                String keyword,
                int start,
                int end,
                int startKeywordLength,
                int endKeywordLength) {
            this.keyword = keyword;
            this.start = start;
            this.end = end;
            this.startKeywordLength = startKeywordLength;
            this.endKeywordLength = endKeywordLength;
        }

        public int getStartKeywordLength() {
            return startKeywordLength;
        }

        public int getEndKeywordLength() {
            return endKeywordLength;
        }

        public String getKeyword() {
            return keyword;
        }

        public int getStart() {
            return start;
        }

        public int getEnd() {
            return end;
        }
    }
}
