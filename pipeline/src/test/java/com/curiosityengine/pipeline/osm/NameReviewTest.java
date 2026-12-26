package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;

class NameReviewTest {

    private static final String HEADER =
            "qid\tfeature_id\tour_name\tosm_name\twhy_doubtful\tnamed_by\tdistance_m\tdecision\treason";

    @Test
    void readsAnswers() {
        NameReview review = review(HEADER,
                row("Q1", "w1", "Old Name", "show", "same building"),
                row("Q1", "n2", "Café", "hide", "private home"));

        assertThat(review.decision(new LinkKey("Q1", "w1"))).contains(new NameReview.Decision("Old Name", true));
        assertThat(review.decision(new LinkKey("Q1", "n2"))).contains(new NameReview.Decision("Café", false));
        assertThat(review.decision(new LinkKey("Q2", "w1"))).isEmpty();
        assertThat(review.decision(new LinkKey("Q1", "r1"))).isEmpty();
    }

    /** Git may check the file out with Windows line endings. */
    @Test
    void windowsLineEndingsAreRead() {
        NameReview review = read(HEADER + "\r\n" + row("Q1", "w1", "A", "show", "same") + "\r\n");

        assertThat(review.decision(new LinkKey("Q1", "w1"))).contains(new NameReview.Decision("A", true));
    }

    @Test
    void blankLinesAtTheEndAreIgnored() {
        NameReview review = read(HEADER + "\n" + row("Q1", "w1", "A", "show", "same") + "\n\n\r\n");

        assertThat(review.decision(new LinkKey("Q1", "w1"))).isPresent();
    }

    @Test
    void decisionIsVoidWhenTheNameChanged() {
        NameReview.Decision decision = new NameReview.Decision("The Colonial", true);

        assertThat(decision.isAbout("The Colonial")).isTrue();
        assertThat(decision.isAbout("The Colonial Bar")).isFalse();
        assertThat(decision.isAbout("the colonial")).isFalse();
        assertThat(decision.isAbout(null)).isFalse();
        assertThat(decision.isAbout("")).isFalse();
    }

    @Test
    void unnamedFeatureCanBeDecided() {
        NameReview.Decision decision = review(HEADER, row("Q1", "w1", "", "hide", "private home"))
                .decision(new LinkKey("Q1", "w1")).orElseThrow();

        assertThat(decision.isAbout(null)).isTrue();
        assertThat(decision.isAbout("")).isTrue();
        assertThat(decision.isAbout("A Shop")).isFalse();
    }

    @Test
    void wrongHeaderIsRejected() {
        assertBadLine(1, "header", () -> review(row("Q1", "w1", "A", "show", "same")));
        assertBadLine(1, "header", () -> review(HEADER.replace("osm_name", "name")));
        assertBadLine(1, "header", () -> read(""));
    }

    @Test
    void wrongNumberOfFieldsIsRejected() {
        assertBadLine(2, "nine fields", () -> review(HEADER, "Q1\tw1\tSecret Name\tshow"));
        assertBadLine(2, "nine fields", () -> review(HEADER, row("Q1", "w1", "A", "show", "same") + "\textra"));
    }

    @Test
    void blankLineIsRejected() {
        assertBadLine(2, "nine fields", () -> review(HEADER, "", row("Q1", "w1", "A", "show", "same")));
    }

    @Test
    void malformedQidIsRejected() {
        for (String qid : List.of("", "q1", "Q0", "Q1 ", "P31", "Secret Name")) {
            assertBadLine(2, "QID", () -> review(HEADER, row(qid, "w1", "A", "show", "same")));
        }
    }

    @Test
    void malformedFeatureIdIsRejected() {
        for (String featureId : List.of("", "w", "x1", "w0", "1", "way/1", "w1 ", "w1x", "xw1")) {
            assertBadLine(2, "feature ID", () -> review(HEADER, row("Q1", featureId, "A", "show", "same")));
        }
    }

    @Test
    void unknownDecisionIsRejected() {
        for (String decision : List.of("", "Show", "yes")) {
            assertBadLine(2, "show or hide", () -> review(HEADER, row("Q1", "w1", "A", decision, "same")));
        }
    }

    @Test
    void missingReasonIsRejected() {
        assertBadLine(2, "reason", () -> review(HEADER, row("Q1", "w1", "A", "show", "")));
        assertBadLine(2, "reason", () -> review(HEADER, row("Q1", "w1", "A", "show", "  ")));
    }

    @Test
    void pairThatAppearsTwiceIsRejected() {
        assertBadLine(4, "line 2", () -> review(HEADER,
                row("Q1", "w1", "A", "show", "same"),
                row("Q2", "w1", "A", "show", "same"),
                row("Q1", "w1", "B", "hide", "other")));
    }

    @Test
    void missingFileNamesTheSetting() {
        assertThatThrownBy(() -> new NameReview(properties(new ClassPathResource("osm/no-such-file.tsv"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("curiosity.osm.name-review")
                .hasMessageContaining("no-such-file.tsv");
        assertThatThrownBy(() -> new NameReview(properties(null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("curiosity.osm.name-review");
    }

    /** A file saved in another encoding would otherwise be read with other names than the ones decided on. */
    @Test
    void fileThatIsNotUtf8IsRejected() {
        byte[] latin1 = (HEADER + "\n" + row("Q1", "w1", "Café", "show", "same")).getBytes(StandardCharsets.ISO_8859_1);

        assertThatThrownBy(() -> new NameReview(properties(new ByteArrayResource(latin1))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("curiosity.osm.name-review");
    }

    @Test
    void shippedFileIsValid() throws IOException {
        Resource shipped = new ClassPathResource("osm/name-review.tsv");
        NameReview review = new NameReview(properties(shipped));

        List<NameReview.Decision> decisions = shipped.getContentAsString(StandardCharsets.UTF_8).lines()
                .skip(1)
                .map(line -> line.split("\t", -1))
                .map(fields -> review.decision(new LinkKey(fields[0], fields[1])).orElseThrow())
                .toList();

        assertThat(decisions).hasSize(111);
        assertThat(decisions).filteredOn(NameReview.Decision::show).hasSize(74);
    }

    private static String row(String qid, String featureId, String osmName, String decision, String reason) {
        return String.join("\t", qid, featureId, "Our Name", osmName, "names do not fit", "both", "14", decision,
                reason);
    }

    private static NameReview review(String... lines) {
        return read(String.join("\n", lines) + "\n");
    }

    private static NameReview read(String content) {
        return new NameReview(properties(new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8))));
    }

    private static OsmProperties properties(Resource nameReview) {
        return new OsmProperties(Path.of("cache"), Duration.ofMinutes(1), List.of("filter"), Duration.ofMinutes(1),
                10000, 250, Set.of(), nameReview);
    }

    /** The message gives the line but not what is on it, which is OpenStreetMap data. */
    private static void assertBadLine(int number, String wrong, Runnable read) {
        assertThatThrownBy(read::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("curiosity.osm.name-review")
                .hasMessageContaining("line " + number + ":")
                .hasMessageContaining(wrong)
                .message().doesNotContain("Secret Name", "Our Name");
    }
}
