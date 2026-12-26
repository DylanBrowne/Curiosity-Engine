package com.curiosityengine.api.page;

import com.curiosityengine.api.ReadsOneGraph;
import com.curiosityengine.api.error.ItemNotFoundException;
import org.springframework.stereotype.Service;

/** Puts the page of an item together. All its parts come from the same build of the graph. */
@Service
public class PageService {

    private final ContentRepository content;

    private final VisitRepository visits;

    PageService(ContentRepository content, VisitRepository visits) {
        this.content = content;
        this.visits = visits;
    }

    /** @throws ItemNotFoundException if the graph has no item with this ID */
    @ReadsOneGraph
    public Page page(String qid) {
        ContentRepository.Item item = content.item(qid).orElseThrow(ItemNotFoundException::new);
        return new Page(
                item.qid(),
                item.kind(),
                item.label(),
                item.description(),
                content.hook(qid).orElse(null),
                content.summary(qid).orElse(null),
                content.image(qid).orElse(null),
                content.music(qid),
                content.books(qid),
                item.location(),
                visits.visit(qid).orElse(null),
                item.source());
    }
}
