package com.curiosityengine.api.page;

import com.curiosityengine.api.ReadsOneGraph;
import com.curiosityengine.api.error.ItemNotFoundException;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Puts the page of an item together, or the cards of places. All parts come from the same build of the graph. */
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
        NearbyPlaces around = nearby.nearby(qid, List.of());
        return new Page(
                item.qid(),
                item.kind(),
                item.label(),
                item.description(),
                item.suggested(),
                content.hook(qid).orElse(null),
                content.summary(qid).orElse(null),
                content.image(qid).orElse(null),
                content.music(qid),
                content.books(qid),
                item.location(),
                visits.visit(qid).orElse(null),
                connected.links(),
                connected.total(),
                around.places(),
                around.total(),
                trails.trails(qid),
                item.source());
    }

    /**
     * Other places near an item than those in {@code exclude}.
     *
     * @throws ItemNotFoundException if the graph has no item with this ID
     */
    @ReadsOneGraph
    public NearbyPlaces nearby(String qid, List<String> exclude) {
        content.item(qid).orElseThrow(ItemNotFoundException::new);
        return nearby.nearby(qid, exclude);
    }

    /** The cards of these places, in the order of the IDs. Each must be a place that the graph has. */
    @ReadsOneGraph
    public List<PlaceCard> cards(List<String> qids) {
        Map<String, ContentRepository.Item> items = content.items(qids);
        Map<String, Hook> hooks = content.hooks(qids);
        Map<String, Image> images = content.images(qids);
        return qids.stream()
                .map(qid -> {
                    ContentRepository.Item item = items.get(qid);
                    return new PlaceCard(qid, item.label(), item.description(), item.location(), hooks.get(qid),
                            images.get(qid), item.source());
                })
                .toList();
    }
}
