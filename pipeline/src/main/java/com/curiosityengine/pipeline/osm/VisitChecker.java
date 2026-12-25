package com.curiosityengine.pipeline.osm;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Decides for each main link whether its visit info may be shown. A linked feature can be a neighbour or a successor
 * business, and a wrong address is worse than none. So only names that fit, or a person, make it trusted. That both
 * sides name each other and that the two are close never does: it is only told to the person who reviews. No database
 * and no files of its own.
 */
@Component
class VisitChecker {

    private final NameCheck nameCheck;
    private final NameReview review;

    VisitChecker(NameCheck nameCheck, NameReview review) {
        this.nameCheck = nameCheck;
        this.review = review;
    }

    /**
     * Returns the same links in the same order, each with its check, and the findings with one more for each link
     * that a person has to review. A link that is not main, or whose feature has no visit info, is not checked.
     *
     * @param features    the features by ID, one at least for every link
     * @param ourNames    the names of each place by QID, its label first
     * @param regionWords words of the region's names that do not tell one place from another
     */
    LinkResult check(LinkResult linked, Map<String, OsmFeature> features, Map<String, List<String>> ourNames,
            Set<String> regionWords) {
        List<OsmLink> links = new ArrayList<>();
        List<OsmFinding> findings = new ArrayList<>(linked.findings());
        for (OsmLink link : linked.links()) {
            Map<String, String> tags = features.get(link.key().featureId()).tags();
            if (!link.main() || !OsmTagFields.from(tags).hasVisitInfo()) {
                links.add(link.withVisitCheck(null));
                continue;
            }
            List<String> names = ourNames.getOrDefault(link.key().qid(), List.of());
            VisitCheck check = check(link.key(), tags, names, regionWords);
            links.add(link.withVisitCheck(check));
            if (check == VisitCheck.TO_REVIEW) {
                findings.add(new OsmFinding(link.key(), FindingKind.NAME_MISMATCH,
                        detail(link, tags, names, regionWords)));
            }
        }
        findings.sort(OsmFinding.BY_KEY_AND_KIND);
        return new LinkResult(links, findings);
    }

    /** A decision comes before the names. One about another name is void, so the names do not count either. */
    private VisitCheck check(LinkKey key, Map<String, String> tags, List<String> ourNames, Set<String> regionWords) {
        return review.decision(key)
                .map(decision -> {
                    if (!decision.isAbout(OsmTagFields.from(tags).name())) {
                        return VisitCheck.TO_REVIEW;
                    }
                    return decision.show() ? VisitCheck.CONFIRMED : VisitCheck.REJECTED;
                })
                .orElseGet(() -> nameCheck.fits(ourNames, OsmTagFields.currentNames(tags), regionWords)
                        ? VisitCheck.NAMES_FIT
                        : VisitCheck.TO_REVIEW);
    }

    /** What a person needs to decide, such as {@code ours "A", OpenStreetMap "B"; named by both; 1 m apart}. */
    private String detail(OsmLink link, Map<String, String> tags, List<String> ourNames, Set<String> regionWords) {
        StringBuilder detail = new StringBuilder()
                .append("ours ").append(quoted(ourNames.isEmpty() ? null : ourNames.getFirst()))
                .append(", OpenStreetMap ").append(quoted(OsmTagFields.from(tags).name()))
                .append("; named by ").append(namedBy(link))
                .append("; ").append(link.distanceM() == null
                        ? "distance unknown"
                        : Math.round(link.distanceM()) + " m apart");
        if (nameCheck.fits(ourNames, OsmTagFields.oldNames(tags), regionWords)) {
            detail.append("; the old name fits");
        }
        review.decision(link.key()).ifPresent(decision -> detail.append("; decided before for ")
                .append(quoted(decision.osmName().isEmpty() ? null : decision.osmName())));
        return detail.toString();
    }

    private static String quoted(String name) {
        return name == null ? "no name" : "\"" + name + "\"";
    }

    private static String namedBy(OsmLink link) {
        if (link.foundBy().size() > 1) {
            return "both";
        }
        return link.foundBy().contains(FoundBy.WIKIDATA_CLAIM) ? "Wikidata only" : "OpenStreetMap only";
    }
}
