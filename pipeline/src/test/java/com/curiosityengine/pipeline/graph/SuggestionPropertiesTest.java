package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.io.ClassPathResource;

class SuggestionPropertiesTest {

    private static final List<String> TYPES = List.of("Q9826");

    @Test
    void missingListsOfExceptionsAreEmpty() {
        SuggestionProperties props = new SuggestionProperties(TYPES, null, null, null);
        assertThat(props.openSchools()).isEmpty();
        assertThat(props.stillThere()).isEmpty();
        assertThat(props.never()).isEmpty();
    }

    @Test
    void schoolTypesMustBeGiven() {
        assertThatThrownBy(() -> new SuggestionProperties(null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("curiosity.suggestions.school-types");
        assertThatThrownBy(() -> new SuggestionProperties(List.of(), null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("curiosity.suggestions.school-types");
    }

    @Test
    void malformedIdIsRejected() {
        for (String id : Arrays.asList("q1", "Q0", "Q1 ", "P31", "Fort Casey", "")) {
            Map<String, String> list = Map.of(id, "A name: a reason");
            assertRejected("school-types", id,
                    () -> new SuggestionProperties(List.of(id), null, null, null));
            assertRejected("open-schools", id, () -> new SuggestionProperties(TYPES, list, null, null));
            assertRejected("still-there", id, () -> new SuggestionProperties(TYPES, null, list, null));
            assertRejected("never", id, () -> new SuggestionProperties(TYPES, null, null, list));
        }
    }

    @Test
    void blankReasonIsRejected() {
        for (String reason : List.of("", "  ")) {
            Map<String, String> list = Map.of("Q1", reason);
            assertRejected("open-schools", "Q1", () -> new SuggestionProperties(TYPES, list, null, null));
            assertRejected("still-there", "Q1", () -> new SuggestionProperties(TYPES, null, list, null));
            assertRejected("never", "Q1", () -> new SuggestionProperties(TYPES, null, null, list));
        }
    }

    @Test
    void idOnTwoListsIsRejected() {
        Map<String, String> list = Map.of("Q1", "A name: a reason");
        assertRejected("open-schools", "Q1", () -> new SuggestionProperties(TYPES, list, null, list));
        assertRejected("still-there", "Q1", () -> new SuggestionProperties(TYPES, null, list, list));
    }

    /** The two lists beat different rules, so one place may be on both. */
    @Test
    void idMayBeAnOpenSchoolThatStillStands() {
        Map<String, String> list = Map.of("Q1", "A name: a reason");
        assertThat(new SuggestionProperties(TYPES, list, list, null).stillThere()).containsKey("Q1");
    }

    @Test
    void shippedConfigurationBinds() throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                .forEach(sources::addLast);

        SuggestionProperties props = new Binder(ConfigurationPropertySources.from(sources))
                .bind("curiosity.suggestions", SuggestionProperties.class).get();

        assertThat(props.schoolTypes()).hasSize(13).doesNotHaveDuplicates();
        assertThat(props.openSchools()).hasSize(5).containsKey("Q85812269");
        assertThat(props.stillThere()).containsOnlyKeys("Q261208", "Q7587814", "Q7749676");
        // The appendix names 35 places, the final review added 40 homes and places the public cannot use, and M4
        // added 18 sites on active military bases, three Navy ships, 43 places found by reading the summaries (closed,
        // private, a service for people in need, or a danger), and two recording studios and a radio station. Sorting every
        // place by the definition in ADR 0012 added 83 and took the Egyptian Theater off, which is open again.
        // Reading the full articles (ADR 0013) added 3.
        // "Q400" in it is the aircraft of the incident, not an ID.
        assertThat(props.never()).hasSize(227).containsKeys("Q2616580", "Q56050557", "Q65085828")
                .containsKeys("Q61725817", "Q371973", "Q4972252")
                .containsKeys("Q579941", "Q587557", "Q7866689", "Q11334753")
                .containsKeys("Q4883914", "Q2392507", "Q28125020")
                .containsKeys("Q14713593", "Q3435656", "Q6334221")
                .containsKeys("Q124420133", "Q127665950", "Q3475430")
                .containsKeys("Q7971664", "Q118538982", "Q140722250", "Q58030582")
                .doesNotContainKeys("Q400", "Q131038502");
    }

    private static void assertRejected(String setting, String id, Runnable build) {
        assertThatThrownBy(build::run)
                .as("%s '%s'", setting, id)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("curiosity.suggestions." + setting)
                .hasMessageContaining(id);
    }
}
