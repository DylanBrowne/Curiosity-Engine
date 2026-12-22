package com.curiosityengine.pipeline.enrich;

import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Converts the HTML snippets Commons returns for {@code Artist} and {@code Credit} to plain text. */
public final class AttributionText {

    /** Elements whose body is code or markup, never attribution text, plus HTML comments. */
    private static final Pattern NON_TEXT = Pattern.compile(
            "<(script|style)\\b[^>]*>.*?</\\1\\s*>|<!--.*?-->", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    /** A tag; a quoted attribute value may contain {@code >} without ending it. */
    private static final Pattern TAG = Pattern.compile("<(?:[^>\"']|\"[^\"]*\"|'[^']*')*>");
    private static final Pattern ENTITY = Pattern.compile("&(?:#(\\d{1,7})|#[xX]([0-9a-fA-F]{1,6})|(amp|lt|gt|quot|nbsp));");
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u00A0]+");
    private static final Map<String, String> NAMED =
            Map.of("amp", "&", "lt", "<", "gt", ">", "quot", "\"", "nbsp", " ");

    private AttributionText() {}

    /**
     * Drops {@code script} and {@code style} elements and comments with their bodies, replaces each
     * remaining tag with a space (so {@code <br>} and list items do not run words together), decodes
     * named ({@code &amp; &lt; &gt; &quot; &nbsp;}) and numeric entities, collapses whitespace
     * (including the no-break space U+00A0, which {@code \s} and {@link String#isBlank()} do not treat
     * as whitespace) and trims, so NBSP-only input becomes empty. Tags go before entities, so an
     * encoded {@code &lt;b&gt;} survives as text. Returns null for null input.
     */
    public static String toPlainText(String html) {
        if (html == null) {
            return null;
        }
        String noTags = TAG.matcher(NON_TEXT.matcher(html).replaceAll(" ")).replaceAll(" ");
        String decoded = ENTITY.matcher(noTags).replaceAll(AttributionText::decode);
        return WHITESPACE.matcher(decoded).replaceAll(" ").strip();
    }

    /** Valid, and neither NUL (rejected by PostgreSQL text) nor a lone surrogate. */
    private static boolean isSafeCodePoint(int cp) {
        return cp > 0 && Character.isValidCodePoint(cp) && !(cp >= 0xD800 && cp <= 0xDFFF);
    }

    private static String decode(MatchResult m) {
        String text;
        if (m.group(3) != null) {
            text = NAMED.get(m.group(3));
        } else {
            int codePoint = m.group(1) != null ? Integer.parseInt(m.group(1)) : Integer.parseInt(m.group(2), 16);
            text = isSafeCodePoint(codePoint) ? Character.toString(codePoint) : m.group(0);
        }
        return Matcher.quoteReplacement(text);
    }
}
