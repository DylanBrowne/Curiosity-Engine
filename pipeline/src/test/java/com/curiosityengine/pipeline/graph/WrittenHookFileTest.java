package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;

class WrittenHookFileTest {

    private static final String HEADER = "qid\tplace\trevision_id\thook\tbased_on\tno_hook_because\tsuggest\twritten_by";
    private static final String HOOK = "Q1\tA Place\t42\tSee “it”.\tit\t\tyes\ttest";
    private static final String NO_HOOK = "Q2\tA Street\t43\t\t\tonly a street\tno\ttest";

    @Test
    void readsHooksAndPlacesWithoutOne() {
        WrittenHookFile file = file(HEADER, HOOK, NO_HOOK);

        assertThat(file.line("Q1")).contains(new WrittenHook("Q1", "See “it”.", "it", true));
        assertThat(file.line("Q2")).contains(new WrittenHook("Q2", "", "", false));
        assertThat(file.line("Q3")).isEmpty();
        assertThat(file.size()).isEqualTo(2);
    }

    /** Git may check the file out with Windows line endings. */
    @Test
    void windowsLineEndingsAndBlankLinesAtTheEndAreRead() {
        assertThat(read(HEADER + "\r\n" + HOOK + "\r\n\r\n").line("Q1")).isPresent();
    }

    @Test
    void mistakesStopTheProgramAndNameTheLine() {
        assertStops("line 1", "qid\thook", HOOK);
        assertStops("line 2", HEADER, "Q1\tA Place\t42\tSee it.\tit\t");
        assertStops("line 2", HEADER, "P1\tA Place\t42\tSee it.\tit\t\tyes\ttest");
        assertStops("line 3: the same place as line 2", HEADER, HOOK, HOOK);
        assertStops("line 2", HEADER, "Q1\tA Place\tnew\tSee it.\tit\t\tyes\ttest");
        assertStops("line 2: either a hook or a reason", HEADER, "Q1\tA Place\t42\tSee it.\tit\ta street\tyes\ttest");
        assertStops("line 2: either a hook or a reason", HEADER, "Q1\tA Place\t42\t\t\t\tyes\ttest");
        assertStops("line 2: a hook needs the words it is based on", HEADER, "Q1\tA Place\t42\tSee it.\t \t\tyes\ttest");
        assertStops("line 2: 161 characters", HEADER, "Q1\tA Place\t42\t" + "x".repeat(161) + "\tit\t\tyes\ttest");
        assertStops("line 2", HEADER, "Q1\tA Place\t42\tSee it.\tit\t\tyes\t");
    }

    @Test
    void suggestIsYesOrNoAndAHookIsAlwaysYes() {
        assertThat(file(HEADER, "Q1\tA Bar\t42\t\t\tthe text says little\tyes\ttest").line("Q1"))
                .contains(new WrittenHook("Q1", "", "", true));
        assertStops("line 2: suggest must be yes or no", HEADER, "Q1\tA Place\t42\tSee it.\tit\t\t\ttest");
        assertStops("line 2: suggest must be yes or no", HEADER, "Q1\tA Place\t42\t\t\ta street\tNo\ttest");
        assertStops("line 2: a place with a hook must be suggested", HEADER, "Q1\tA Place\t42\tSee it.\tit\t\tno\ttest");
    }

    @Test
    void exactly160CharactersAreFine() {
        assertThat(file(HEADER, "Q1\tA Place\t42\t" + "x".repeat(160) + "\tit\t\tyes\ttest").size()).isEqualTo(1);
    }

    @Test
    void missingFileStopsTheProgram() {
        assertThatThrownBy(() -> new WrittenHookFile(props(null)))
                .hasMessage("curiosity.graph.written-hooks is not set");
        assertThatThrownBy(() -> new WrittenHookFile(props(new ClassPathResource("hooks/nowhere.tsv"))))
                .hasMessageContaining("cannot read");
    }

    /** An editor may save the file in another encoding. A hook with a broken letter must not be published. */
    @Test
    void bytesThatAreNotUtf8StopTheProgram() {
        byte[] latin1 = (HEADER + "\nQ1\tA Place\t42\tSee the café.\tcafé\t\tyes\ttest\n").getBytes(StandardCharsets.ISO_8859_1);

        assertThatThrownBy(() -> new WrittenHookFile(props(new ByteArrayResource(latin1))))
                .hasMessageContaining("cannot read");
    }

    /** The real one. Whether its hooks fit the summaries is for the build to say. */
    @Test
    void theRealFileCanBeRead() {
        assertThat(new WrittenHookFile(props(new ClassPathResource("hooks/written-hooks.tsv"))).size()).isPositive();
    }

    private static void assertStops(String message, String... lines) {
        assertThatThrownBy(() -> file(lines))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("curiosity.graph.written-hooks, ")
                .hasMessageContaining(message);
    }

    private static WrittenHookFile file(String... lines) {
        return read(String.join("\n", lines) + "\n");
    }

    private static WrittenHookFile read(String content) {
        return new WrittenHookFile(props(new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8))));
    }

    private static GraphProperties props(Resource file) {
        return new GraphProperties(8, 1500, List.of(), file);
    }
}
