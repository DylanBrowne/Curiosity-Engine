package com.curiosityengine.pipeline.music;

import com.curiosityengine.pipeline.wikidata.ArtistItem;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Picks the few moments of one place that give the best reasons to visit it. */
@Component
class MomentSelector {

    private static final Logger log = LoggerFactory.getLogger(MomentSelector.class);
    private static final int MAX_MOMENTS = 3;

    /** Nobody recorded music for release before this, so it stands in for the date of an undated moment. */
    private static final int FIRST_RECORDINGS = 1890;

    /** By year; within a year a known day comes before an unknown one. */
    private static final Comparator<MomentDate> EARLIER = Comparator.comparingInt(MomentDate::year)
            .thenComparing(MomentDate::day, Comparator.nullsLast(Comparator.<LocalDate>naturalOrder()));

    /**
     * @param candidates every moment of one place
     * @param artists    the Wikidata items of their artists by MusicBrainz ID; an artist may be missing
     * @return at most {@value #MAX_MOMENTS}, the best first, whatever the order of the candidates
     */
    List<Moment> select(List<Moment> candidates, Map<String, ArtistItem> artists) {
        List<Moment> possible = candidates.stream().filter(moment -> isPossible(moment, artists)).toList();
        // An event has no artist to draw anyone, so it is only shown where there is nothing else.
        boolean recordings = possible.stream().anyMatch(moment -> moment.kind() != MomentKind.EVENT);
        List<Moment> ranked = possible.stream()
                .filter(moment -> !recordings || moment.kind() != MomentKind.EVENT)
                .sorted(bestFirst(artists))
                .toList();

        List<Moment> chosen = new ArrayList<>();
        Set<String> shownArtists = new HashSet<>();
        Set<String> shownTexts = new HashSet<>();
        boolean shownReleaseWithoutArtist = false;
        for (Moment moment : ranked) {
            boolean releaseWithoutArtist = moment.kind() == MomentKind.RELEASE && moment.credit() == null;
            String artist = moment.credit() == null ? null : moment.credit().artistMbid();
            // Two editions of a compilation give the same sentence with different links.
            if (shownTexts.contains(moment.text()) || (artist != null && shownArtists.contains(artist))
                    || (releaseWithoutArtist && shownReleaseWithoutArtist)) {
                continue;
            }
            chosen.add(moment);
            shownTexts.add(moment.text());
            if (artist != null) {
                shownArtists.add(artist);
            }
            shownReleaseWithoutArtist |= releaseWithoutArtist;
            if (chosen.size() == MAX_MOMENTS) {
                break;
            }
        }
        return chosen;
    }

    /**
     * False if the artist had already died, which is logged. MusicBrainz credits some recordings to composers who
     * were dead long before.
     */
    private static boolean isPossible(Moment moment, Map<String, ArtistItem> artists) {
        ArtistItem artist = item(moment, artists);
        if (artist == null || artist.diedYear() == null
                || artist.diedYear() >= (moment.date() == null ? FIRST_RECORDINGS : moment.date().year())) {
            return true;
        }
        log.info("Artist {} died in {}, so this is left out: {}", artist.qid(), artist.diedYear(), moment.text());
        return false;
    }

    /**
     * Also decides which of two moments to keep, so the one kept is always the one that would come first. The
     * ID, link and text only make the order complete.
     */
    private static Comparator<Moment> bestFirst(Map<String, ArtistItem> artists) {
        Comparator<Moment> betterKnown = Comparator.comparingInt((Moment moment) -> {
            ArtistItem artist = item(moment, artists);
            return artist == null ? 0 : artist.sitelinks();
        }).reversed();
        return Comparator.comparing(Moment::kind)
                .thenComparing(betterKnown)
                .thenComparing(Moment::date, Comparator.nullsLast(EARLIER))
                .thenComparing(Moment::stableId)
                .thenComparing(Moment::sourceUrl)
                .thenComparing(Moment::text);
    }

    /** The Wikidata item of the moment's artist, or null if it has no artist or the artist has no item. */
    private static ArtistItem item(Moment moment, Map<String, ArtistItem> artists) {
        return moment.credit() == null ? null : artists.get(moment.credit().artistMbid());
    }
}
