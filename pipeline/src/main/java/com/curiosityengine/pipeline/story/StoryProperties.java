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
 * @param maxAttempts     total attempts to ask the picker about one place, including the first
 * @param retryDelayMs    sets the pause before another attempt: twice this before the second, and twice as long
 *                        before each one after that, up to 60 seconds
 * @param approvedPicker  the model and prompt version whose picks were reviewed and may be shown, written as
 *                        {@code <model>/<prompt version>}. {@code build-graph} publishes only their hooks. Empty while
 *                        none is approved.
 */
@ConfigurationProperties("curiosity.stories")
public record StoryProperties(
        List<String> notADestination,
        @DefaultValue("2") int maxAttempts,
        @DefaultValue("1000") long retryDelayMs,
        @DefaultValue("") String approvedPicker) {

    private static final Pattern QID = Pattern.compile("Q[1-9][0-9]*");

    /** A model name can hold slashes and colons, so the version is what follows the last slash. */
    private static final Pattern PICKER = Pattern.compile("\\S(.*\\S)?/[1-9][0-9]*");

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
        if (retryDelayMs < 0) {
            throw new IllegalArgumentException("curiosity.stories.retry-delay-ms must be >= 0");
        }
        approvedPicker = approvedPicker == null ? "" : approvedPicker;
        // A typing error would otherwise read as "nothing approved".
        if (!approvedPicker.isEmpty() && !PICKER.matcher(approvedPicker).matches()) {
            throw new IllegalArgumentException("curiosity.stories.approved-picker must be empty or "
                    + "<model>/<prompt version>, such as example-model:14b/1: '" + approvedPicker + "'");
        }
    }
}
