package com.curiosityengine.pipeline.music;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.wikidata.ArtistItem;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class MomentSelectorTest {

    private final MomentSelector selector = new MomentSelector();

    @Test
    void eventsOnlyWithoutOtherMoments() {
        Moment event = event("e1", day("1970-05-01"));
        Moment session = session("a", day("1963-06-20"));
        Moment release = release("b", "r1", year(1965));

        assertThat(select(event)).containsExactly(event);
        assertThat(select(event, session)).containsExactly(session);
        assertThat(select(event, release)).containsExactly(release);
    }

    @Test
    void oneMomentPerArtist() {
        // The later release has the smaller ID, so only the date can put the earlier one first.
        Moment release = release("a", "r2", year(1970));
        Moment laterRelease = release("a", "r1", year(1971));
        Moment earlierSession = session("a", day("1963-06-20"));
        Moment session = session("b", day("1964-01-01"));
        Moment laterSession = session("b", day("1965-01-01"));

        // A release before a session, even an earlier one; then the earlier of the same kind.
        assertThat(select(earlierSession, laterSession, laterRelease, session, release))
                .containsExactly(release, session);
    }

    @Test
    void betterKnownArtistComesFirst() {
        Moment unknown = session("a", day("1960-01-01"));
        Moment lesser = session("b", day("1961-01-01"));
        Moment famous = session("c", day("1962-01-01"));
        Moment release = release("d", "r1", year(1990));
        Map<String, ArtistItem> artists = Map.of(
                "b", new ArtistItem("Q2", 5, null),
                "c", new ArtistItem("Q3", 100, null));

        assertThat(selector.select(List.of(unknown, lesser, famous), artists))
                .containsExactly(famous, lesser, unknown);
        // The kind still counts before the fame.
        assertThat(selector.select(List.of(famous, release), artists)).containsExactly(release, famous);
    }

    @Test
    void earlierDateComesFirst() {
        Moment dayIn1963 = session("e", day("1963-06-20"));
        Moment laterDayIn1963 = session("d", day("1963-07-01"));
        Moment sometimeIn1963 = session("c", year(1963));

        assertThat(select(sometimeIn1963, laterDayIn1963, dayIn1963))
                .containsExactly(dayIn1963, laterDayIn1963, sometimeIn1963);

        Moment undated = release("a", "r1", null);
        Moment dated = release("b", "r2", year(2001));

        assertThat(select(undated, dated)).containsExactly(dated, undated);
    }

    @Test
    void atMostThree() {
        Moment first = session("a", day("1961-01-01"));
        Moment second = session("b", day("1962-01-01"));
        Moment third = session("c", day("1963-01-01"));
        Moment fourth = session("d", day("1964-01-01"));

        assertThat(select(fourth, second, third, first)).containsExactly(first, second, third);
    }

    @Test
    void inputOrderDoesNotMatter() {
        // Ties all the way down to the link and the text.
        List<Moment> candidates = new ArrayList<>(List.of(
                release("a", "r2", year(1970)),
                release("a", "r1", year(1970)),
                release(null, "r3", null),
                release(null, "r4", null),
                session("b", day("1963-06-20")),
                new Moment(MomentKind.SESSION, credit("b"), null, day("1963-06-20"), "Another wording.",
                        "https://musicbrainz.org/place/p", "b")));
        List<Moment> expected = selector.select(candidates, Map.of());

        Random random = new Random(1);
        for (int i = 0; i < 50; i++) {
            Collections.shuffle(candidates, random);
            assertThat(selector.select(candidates, Map.of())).isEqualTo(expected);
        }
    }

    @Test
    void artistWhoDiedBeforeTheDateIsDropped() {
        Moment impossible = release("tchaikovsky", "r1", year(1992));
        Moment lastYear = session("b", day("1992-03-01"));
        Map<String, ArtistItem> artists = Map.of(
                "tchaikovsky", new ArtistItem("Q7315", 200, 1893),
                "b", new ArtistItem("Q2", 5, 1992));

        assertThat(selector.select(List.of(impossible, lastYear), artists)).containsExactly(lastYear);
    }

    @Test
    void momentDroppedForItsDeadArtistIsLogged(CapturedOutput output) {
        Moment impossible = release("tchaikovsky", "r1", year(1992));
        Moment kept = session("b", day("1992-03-01"));
        Map<String, ArtistItem> artists = Map.of(
                "tchaikovsky", new ArtistItem("Q7315", 200, 1893),
                "b", new ArtistItem("Q2", 5, 1992));

        selector.select(List.of(impossible, kept), artists);

        assertThat(output.getOut().lines().filter(line -> line.contains(impossible.text())))
                .singleElement().asString().contains("INFO").contains("Q7315").contains("1893");
        assertThat(output).doesNotContain(kept.text());
    }

    @Test
    void undatedMomentOfALongDeadArtistIsDropped() {
        Moment longDead = release("a", "r1", null);
        Moment diedIn1890 = release("b", "r2", null);
        Map<String, ArtistItem> artists = Map.of(
                "a", new ArtistItem("Q1", 200, 1889),
                "b", new ArtistItem("Q2", 5, 1890));

        assertThat(selector.select(List.of(longDead, diedIn1890), artists)).containsExactly(diedIn1890);
    }

    @Test
    void sameSentenceIsShownOnce() {
        Moment edition = release("a", "r1", year(1970));
        Moment otherEdition = new Moment(MomentKind.RELEASE, credit("b"), "Title", year(1970), edition.text(),
                "https://musicbrainz.org/release/r2", "b");

        assertThat(select(otherEdition, edition)).containsExactly(edition);
    }

    @Test
    void onlyOneReleaseWithoutAnArtist() {
        Moment compilation = release(null, "r1", year(1970));
        Moment otherCompilation = release(null, "r2", year(1980));
        Moment session = session("a", day("1963-06-20"));

        assertThat(select(otherCompilation, session, compilation)).containsExactly(compilation, session);
    }

    @Test
    void eventsReturnWhenEveryRecordingIsImpossible() {
        Moment event = event("e1", day("1990-05-01"));
        Moment impossible = session("a", day("1990-05-01"));
        Map<String, ArtistItem> artists = Map.of("a", new ArtistItem("Q1", 10, 1950));

        assertThat(selector.select(List.of(event, impossible), artists)).containsExactly(event);
    }

    private List<Moment> select(Moment... candidates) {
        return selector.select(List.of(candidates), Map.of());
    }

    private static Credit credit(String artist) {
        return new Credit("Artist " + artist, "Artist " + artist, artist);
    }

    /** @param artist null for a release without one, such as a compilation */
    private static Moment release(String artist, String id, MomentDate date) {
        return new Moment(MomentKind.RELEASE, artist == null ? null : credit(artist), "Title " + id, date,
                "Release " + id + " was recorded here.", "https://musicbrainz.org/release/" + id,
                artist == null ? id : artist);
    }

    private static Moment session(String artist, MomentDate date) {
        return new Moment(MomentKind.SESSION, credit(artist), null, date,
                "Artist " + artist + " recorded here " + date.phrase() + ".", "https://musicbrainz.org/place/p",
                artist);
    }

    private static Moment event(String id, MomentDate date) {
        return new Moment(MomentKind.EVENT, null, "Event " + id, date, "Event " + id,
                "https://musicbrainz.org/event/" + id, id);
    }

    private static MomentDate day(String day) {
        LocalDate date = LocalDate.parse(day);
        return new MomentDate(date.getYear(), date.getYear(), date);
    }

    private static MomentDate year(int year) {
        return new MomentDate(year, year, null);
    }
}
