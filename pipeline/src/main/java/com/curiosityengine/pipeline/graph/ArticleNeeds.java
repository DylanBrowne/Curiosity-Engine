package com.curiosityengine.pipeline.graph;

import com.curiosityengine.pipeline.graph.SuggestionRules.Candidate;
import com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Which places need their full Wikipedia article (ADR 0013). For most of them the introduction is enough, and
 * {@code enrich} has to fetch every article on its own. Pure rules, no I/O.
 */
@Component
public class ArticleNeeds {

    /** With one of these answers, somebody who reads more may still find that the place is one to go to. */
    private static final Set<DroppedBy> UNDECIDED =
            EnumSet.of(DroppedBy.UNKNOWN, DroppedBy.CLOSED_FOR_NOW, DroppedBy.NOT_READ);

    private final SuggestionRules rules;
    private final WrittenHookFile read;

    ArticleNeeds(SuggestionRules rules, WrittenHookFile read) {
        this.rules = rules;
        this.read = read;
    }

    /**
     * Whether the place is or may become a suggestion, and its introduction does not already carry its hook. Music and
     * closing dates are left out of the question, so a few places get an article that nobody needs.
     *
     * @param types        its Wikidata types (P31)
     * @param introduction the current introduction of its article
     */
    public boolean needsArticle(String qid, List<String> types, String introduction) {
        return maySuggest(qid, types, introduction) && !hasHookIn(introduction, qid);
    }

    private boolean maySuggest(String qid, List<String> types, String introduction) {
        return rules.droppedBy(new Candidate(qid, types, introduction, false, false, read.review(qid)))
                .map(UNDECIDED::contains).orElse(true);
    }

    private boolean hasHookIn(String introduction, String qid) {
        return read.line(qid)
                .filter(line -> !line.isEmpty() && WrittenHookCheck.restsOn(line.basedOn(), introduction))
                .isPresent();
    }
}
