package com.curiosityengine.pipeline.music;

import com.curiosityengine.pipeline.music.VenueRecord.EventLink;
import com.curiosityengine.pipeline.music.VenueRecord.RecordingLink;
import com.curiosityengine.pipeline.music.VenueRecord.ReleaseLink;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Turns what MusicBrainz records about a place into sentences that can be shown as fact. Whatever cannot be
 * true, or cannot be told, is left out. Choosing the best ones comes later.
 */
@Component
class MomentBuilder {

    private static final Logger log = LoggerFactory.getLogger(MomentBuilder.class);
    private static final String SITE = "https://musicbrainz.org/";

    /** Nothing but a fixed order, so that the order of MusicBrainz's reply never matters. */
    private static final Comparator<Moment> ORDER = Comparator.comparing(Moment::kind)
            .thenComparing(Moment::stableId)
            .thenComparing(Moment::sourceUrl)
            .thenComparing(Moment::text);

    /** What makes recordings one session. */
    private record SessionKey(MomentDate date, String artistMbid) {}

    /** One recording of a session, with the venue whose record lists it. */
    private record SessionRecording(String venueMbid, Credit credit) {}

    /**
     * Every moment of one place, in a fixed order.
     *
     * @param venuesOfOnePlace a place can have several MusicBrainz IDs. What two of them share is one moment.
     * @param releases         the releases' own records by MusicBrainz ID. A release without one is left out.
     * @param today            the run date; what is dated later has not happened
     */
    List<Moment> candidates(List<VenueRecord> venuesOfOnePlace, Map<String, ReleaseRecord> releases,
            LocalDate today) {
        List<Moment> moments = new ArrayList<>(sessions(venuesOfOnePlace, today));
        for (VenueRecord venue : venuesOfOnePlace) {
            moments.addAll(releases(venue, releases, today));
            moments.addAll(events(venue, today));
        }
        return moments.stream().distinct().sorted(ORDER).toList();
    }

    private static List<Moment> sessions(List<VenueRecord> venues, LocalDate today) {
        Map<SessionKey, List<SessionRecording>> sessions = new HashMap<>();
        for (VenueRecord venue : venues) {
            SortedSet<String> afterClosing = new TreeSet<>(); // so that a session is logged once, not per recording
            for (RecordingLink recording : venue.recordings()) {
                Credit credit = recording.credit();
                MomentDate date = MomentDate.of(recording.begin(), recording.end()).orElse(null);
                if (credit == null || credit.isPlaceholder() || date == null
                        || isFuture(recording.begin(), recording.end(), today)) {
                    continue;
                }
                if (isAfterClosing(venue, recording.begin(), recording.end())) {
                    afterClosing.add(sessionText(credit, date));
                    continue;
                }
                sessions.computeIfAbsent(new SessionKey(date, credit.artistMbid()), unused -> new ArrayList<>())
                        .add(new SessionRecording(venue.mbid(), credit));
            }
            afterClosing.forEach(text -> logAfterClosing(venue, text));
        }
        return sessions.entrySet().stream().map(entry -> session(entry.getKey(), entry.getValue())).toList();
    }

    private static Moment session(SessionKey key, List<SessionRecording> recordings) {
        Credit credit = mostFrequent(recordings.stream().map(SessionRecording::credit).toList());
        return new Moment(MomentKind.SESSION, credit, null, key.date(), sessionText(credit, key.date()),
                SITE + "place/" + recordings.getFirst().venueMbid(), key.artistMbid());
    }

    /** Never names a release: a bootleg can prove the date, but is not something to point visitors to. */
    private static String sessionText(Credit credit, MomentDate date) {
        return "%s recorded here %s.".formatted(credit.text(), date.phrase());
    }

    /** Recordings of one evening can credit the same people in different words. */
    private static Credit mostFrequent(List<Credit> credits) {
        Map<String, Long> uses = credits.stream()
                .map(Credit::text)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        return credits.stream()
                .min(Comparator.comparing((Credit credit) -> uses.get(credit.text())).reversed()
                        .thenComparing(Credit::text)
                        .thenComparing(Credit::artistName))
                .orElseThrow();
    }

    private static List<Moment> releases(VenueRecord venue, Map<String, ReleaseRecord> releases, LocalDate today) {
        List<Moment> moments = new ArrayList<>();
        for (ReleaseLink link : venue.releases()) {
            ReleaseRecord release = releases.get(link.mbid());
            if (release == null || !"Official".equals(release.status()) || release.title() == null
                    || isFuture(link.begin(), link.end(), today)) {
                continue;
            }
            Moment moment = release(link, release);
            if (isAfterClosing(venue, link.begin(), link.end())) {
                logAfterClosing(venue, moment.text());
                continue;
            }
            moments.add(moment);
        }
        return moments;
    }

    /**
     * Says "by", not "X recorded", because a classical release credits its composers, who may never have been
     * here. Many albums were made at several studios, so those say "partly". The quotes are curly because titles
     * can contain straight ones.
     */
    private static Moment release(ReleaseLink link, ReleaseRecord release) {
        boolean credited = release.credit() != null && !release.credit().isPlaceholder();
        Credit artist = credited ? release.performer() : null;
        MomentDate date = MomentDate.of(link.begin(), link.end()).orElse(null);
        String by = credited ? " by " + release.credit().text() : "";
        String recorded = release.severalPlaces() ? "partly recorded" : "recorded";
        String when = date == null ? "" : " " + date.phrase();
        return new Moment(MomentKind.RELEASE, artist, release.title(), date,
                "“%s”%s was %s here%s.".formatted(release.title(), by, recorded, when),
                SITE + "release/" + link.mbid(), artist == null ? link.mbid() : artist.artistMbid());
    }

    private static List<Moment> events(VenueRecord venue, LocalDate today) {
        List<Moment> moments = new ArrayList<>();
        for (EventLink event : venue.events()) {
            MomentDate date = MomentDate.of(event.begin(), event.end()).orElse(null);
            if (event.cancelled() || date == null || isFuture(event.begin(), event.end(), today)) {
                continue;
            }
            String text = "%s (%s)".formatted(event.title(), date.label());
            if (isAfterClosing(venue, event.begin(), event.end())) {
                logAfterClosing(venue, text);
                continue;
            }
            moments.add(new Moment(MomentKind.EVENT, null, event.title(), date, text, SITE + "event/" + event.mbid(),
                    event.mbid()));
        }
        return moments;
    }

    /** The current year or month is not the future: part of it is over. */
    private static boolean isFuture(String begin, String end, LocalDate today) {
        return MomentDate.startsAfter(begin, end, today.toString());
    }

    /** Such a date is a mistake in the data, or belongs to another venue. */
    private static boolean isAfterClosing(VenueRecord venue, String begin, String end) {
        return MomentDate.startsAfter(begin, end, venue.endedOn());
    }

    private static void logAfterClosing(VenueRecord venue, String text) {
        log.info("MusicBrainz venue {} closed in {}, so this is left out: {}", venue.mbid(), venue.endedOn(), text);
    }
}
