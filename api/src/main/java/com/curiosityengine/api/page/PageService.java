package com.curiosityengine.api.page;

import com.curiosityengine.api.ReadsOneGraph;
import com.curiosityengine.api.error.ItemNotFoundException;
import org.springframework.stereotype.Service;

/** Puts the page of an item together. All its parts come from the same build of the graph. */
@Service
public class PageService {

    private final ContentRepository content;

    private final VisitRepository visits;

    private final EdgeRepository edges;

    private final NearbyRepository nearby;

    private final TrailRepository trails;

    PageService(ContentRepository content, VisitRepository visits, EdgeRepository edges, NearbyRepository nearby,
            TrailRepository trails) {
        this.content = content;
        this.visits = visits;
        this.edges = edges;
        this.nearby = nearby;
        this.trails = trails;
    }

    /** @throws ItemNotFoundException if the graph has no item with this ID */
    @ReadsOneGraph
    public Page page(String qid) {
        ContentRepository.Item item = content.item(qid).orElseThrow(ItemNotFoundException::new);
        EdgeRepository.Connected connected = edges.connected(qid);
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
                connected.links(),
                connected.total(),
                nearby.nearby(qid),
                trails.trails(qid),
                item.source());
    }
}
