package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AttributionTextTest {

    @Test
    void stripsNestedTags() {
        assertThat(AttributionText.toPlainText("<a href=\"//x/User:X\" title=\"User:X\"><b>Jane</b> <i>Doe</i></a>"))
                .isEqualTo("Jane Doe");
    }

    @Test
    void decodesNamedEntities() {
        assertThat(AttributionText.toPlainText("A &amp; B &lt;c&gt; &quot;d&quot; &#39;e&#39;&nbsp;f"))
                .isEqualTo("A & B <c> \"d\" 'e' f");
    }

    @Test
    void decodesNumericEntities() {
        assertThat(AttributionText.toPlainText("Children&#8217;s &#x41;")).isEqualTo("Children’s A");
    }

    @Test
    void collapsesWhitespaceAndTrims() {
        assertThat(AttributionText.toPlainText("  Own \n\n  work\t here \n")).isEqualTo("Own work here");
    }

    @Test
    void encodedMarkupIsNotStrippedAsATag() {
        assertThat(AttributionText.toPlainText("&lt;b&gt; &amp;amp;")).isEqualTo("<b> &amp;");
    }

    @Test
    void invalidNumericEntityLeftAsIs() {
        assertThat(AttributionText.toPlainText("x &#9999999; y")).isEqualTo("x &#9999999; y");
    }

    @Test
    void nullStaysNull() {
        assertThat(AttributionText.toPlainText(null)).isNull();
    }

    @Test
    void tagsBecomeWordBreaks() {
        assertThat(AttributionText.toPlainText("Jane<br>Doe")).isEqualTo("Jane Doe");
        assertThat(AttributionText.toPlainText("<ul><li>A</li><li>B</li></ul>")).isEqualTo("A B");
    }

    @Test
    void nulAndSurrogateEntitiesLeftAsIs() {
        assertThat(AttributionText.toPlainText("a &#0; b")).isEqualTo("a &#0; b");
        assertThat(AttributionText.toPlainText("a &#xD800; b")).isEqualTo("a &#xD800; b");
    }

    @Test
    void greaterThanInsideQuotedAttributeDoesNotEndTheTag() {
        assertThat(AttributionText.toPlainText("<a title=\"a > b\" href='x>y'>Jane Doe</a>")).isEqualTo("Jane Doe");
    }

    @Test
    void scriptStyleAndCommentBodiesAreDropped() {
        assertThat(AttributionText.toPlainText(
                "<style>.x{color:red}</style>Jane<SCRIPT type=\"text/javascript\">if (a > b) go();</script> Doe<!-- a > b -->"))
                .isEqualTo("Jane Doe");
    }

    @Test
    void literalNoBreakSpaceCollapsesLikeWhitespace() {
        assertThat(AttributionText.toPlainText("Jane\u00A0\u00A0Doe")).isEqualTo("Jane Doe");
        assertThat(AttributionText.toPlainText("\u00A0")).isEmpty();
        assertThat(AttributionText.toPlainText(" \u00A0&nbsp;&#160;<br>\u00A0")).isEmpty();
    }
}
