package com.curiosityengine.pipeline.graph;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for which places may be suggested ({@code curiosity.suggestions.*}). The lists are a person's decisions, so
 * each entry carries its reason. Set in {@code application.yml}.
 *
 * @param schoolTypes Wikidata types (P31) that are schools below college level
 * @param openSchools schools that stay, because anyone of any age can go to their events or classes: QID to reason
 * @param stillThere  places that stay although their summary reads as gone: QID to reason
 * @param never       places that are never suggested: QID to reason
 */
@ConfigurationProperties("curiosity.suggestions")
public record SuggestionProperties(
        List<String> schoolTypes,
        Map<String, String> openSchools,
        Map<String, String> stillThere,
        Map<String, String> never) {

    private static final Pattern QID = Pattern.compile("Q[1-9][0-9]*");

    public SuggestionProperties {
        if (schoolTypes == null || schoolTypes.isEmpty()) {
            throw new IllegalArgumentException("curiosity.suggestions.school-types must not be empty");
        }
        schoolTypes.forEach(type -> requireQid("school-types", type));
        schoolTypes = List.copyOf(schoolTypes);
        openSchools = reasons("open-schools", openSchools);
        stillThere = reasons("still-there", stillThere);
        never = reasons("never", never);
        // A place on both would be a contradiction that the order of the rules would settle without anyone knowing.
        requireApart("open-schools", openSchools, never);
        requireApart("still-there", stillThere, never);
    }

    private static Map<String, String> reasons(String setting, Map<String, String> list) {
        if (list == null) {
            return Map.of();
        }
        list.forEach((qid, reason) -> {
            requireQid(setting, qid);
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException(
                        "curiosity.suggestions." + setting + "." + qid + " needs a reason");
            }
        });
        return Map.copyOf(list);
    }

    private static void requireQid(String setting, String id) {
        if (id == null || !QID.matcher(id).matches()) {
            throw new IllegalArgumentException(
                    "curiosity.suggestions." + setting + " entries must be Wikidata QIDs: '" + id + "'");
        }
    }

    private static void requireApart(String setting, Map<String, String> stays, Map<String, String> never) {
        for (String qid : stays.keySet()) {
            if (never.containsKey(qid)) {
                throw new IllegalArgumentException(
                        "curiosity.suggestions." + setting + " and curiosity.suggestions.never both list " + qid);
            }
        }
    }
}
