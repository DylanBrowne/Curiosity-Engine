package com.curiosityengine.pipeline.osm;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Decides for each main link whether its visit info may be shown. A linked feature can be a neighbour or a successor
 * business, and a wrong address is worse than none. So only names that fit, or a person, make it trusted. That both
 * sides name each other and that the two are close never does: it is only told to the person who reviews. And if a
 * person hid the place as another feature, names that fit are not enough either. No database and no files of its own.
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
     * @param features    the features by ID; must contain the feature of every link
     * @param ourNames    the names of each place by QID, its label first
     * @param regionWords words of the region's names that do not tell one place from another
     */
    LinkResult check(LinkResult linked, Map<String, OsmFeature> features, Map<String, List<String>> ourNames,
            Set<String> regionWords) {
        List<OsmLink> links = new ArrayList<>();
        List<OsmFinding> findings = new ArrayList<>(linked.findings());
        for (OsmLink link : linked.links()) {
            Map<String, String> tags = features.get(link.key().featureId()).tags();
            OsmTagFields fields = OsmTagFields.from(tags);
            if (!link.main() || !fields.hasVisitInfo()) {
                links.add(link.withVisitCheck(null));
                continue;
            }
            List<String> names = ourNames.getOrDefault(link.key().qid(), List.of());
            Optional<NameReview.Decision> decision = review.decision(link.key());
            // A decision about this very pair settles it, so then no hide for another feature matters.
            List<String> hiddenAs = decision.isPresent() ? List.of() : review.hiddenAsOtherFeatures(link.key());
            VisitCheck check = decision.map(made -> check(made, fields.name()))
                    .orElseGet(() -> hiddenAs.isEmpty()
                            && nameCheck.fits(names, OsmTagFields.currentNames(tags), regionWords)
                                    ? VisitCheck.NAMES_FIT
                                    : VisitCheck.TO_REVIEW);
            links.add(link.withVisitCheck(check));
            if (check == VisitCheck.TO_REVIEW) {
                boolean oldNameFits = nameCheck.fits(names, OsmTagFields.oldNames(tags), regionWords);
                findings.add(new OsmFinding(link.key(), FindingKind.NAME_MISMATCH,
                        detail(link, names, fields.name(), oldNameFits, decision, hiddenAs)));
            }
        }
        findings.sort(OsmFinding.BY_KEY_AND_KIND);
        return new LinkResult(links, findings);
    }

    /**
     * How many decisions are about no main link of these. Such a decision does nothing, such as after OpenStreetMap
     * gave the place another feature.
     */
    long unmatchedDecisions(List<OsmLink> links) {
        return review.countNotAmong(links.stream().filter(OsmLink::main).map(OsmLink::key)
                .collect(Collectors.toSet()));
    }

    /** A decision comes before the names. One about another name is void, so the names do not count either. */
    private static VisitCheck check(NameReview.Decision decision, String currentName) {
        if (!decision.isAbout(currentName)) {
            return VisitCheck.TO_REVIEW;
        }
        return decision.show() ? VisitCheck.CONFIRMED : VisitCheck.REJECTED;
    }

    /** What a person needs to decide, such as {@code ours "A", OpenStreetMap "B"; named by both; 1 m apart}. */
    private static String detail(OsmLink link, List<String> ourNames, String currentName, boolean oldNameFits,
            Optional<NameReview.Decision> decision, List<String> hiddenAs) {
        StringBuilder detail = new StringBuilder()
                .append("ours ").append(quoted(ourNames.isEmpty() ? null : ourNames.getFirst()))
                .append(", OpenStreetMap ").append(quoted(currentName))
                .append("; named by ").append(namedBy(link))
                .append("; ").append(link.distanceM() == null
                        ? "distance unknown"
                        : Math.round(link.distanceM()) + " m apart");
        if (oldNameFits) {
            detail.append("; the old name fits");
        }
        decision.ifPresent(made -> detail.append("; decided before for ")
                .append(quoted(made.osmName().isEmpty() ? null : made.osmName())));
        if (!hiddenAs.isEmpty()) {
            detail.append("; hidden before as ").append(String.join(", ", hiddenAs));
        }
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
