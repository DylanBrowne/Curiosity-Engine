package com.curiosityengine.pipeline.story;

import java.util.List;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for history hooks ({@code curiosity.stories.*}).
 *
 * @param notADestination Wikidata types (P31) that nobody visits. A place whose types are all on the list is not
 *                        asked about. Set in {@code application.yml}, with the name of each type.
 * @param maxAttempts     for the calls to the model, which are not built yet: total attempts per request,
 *                        including the first
 * @param approvedPicker  for publishing hooks, which is not built yet: names the model and prompt version whose
 *                        picks were reviewed and may be shown. Empty while none is approved.
 */
@ConfigurationProperties("curiosity.stories")
public record StoryProperties(
        List<String> notADestination,
        @DefaultValue("2") int maxAttempts,
        @DefaultValue("") String approvedPicker) {

    private static final Pattern QID = Pattern.compile("Q[1-9][0-9]*");

    public StoryProperties {
        if (notADestination == null || notADestination.isEmpty()) {
            throw new IllegalArgumentException("curiosity.stories.not-a-destination must not be empty");
        }
        for (String type : notADestination) {
            if (type == null || !QID.matcher(type).matches()) {
                throw new IllegalArgumentException(
                        "curiosity.stories.not-a-destination entries must be Wikidata QIDs: " + type);
            }
        }
        notADestination = List.copyOf(notADestination);
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("curiosity.stories.max-attempts must be >= 1");
        }
        approvedPicker = approvedPicker == null ? "" : approvedPicker;
    }
}
