package com.curiosityengine.api.page;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The page of a place or topic, with its fields in the order a page should show them. A part we do not have is null, a
 * list is empty. {@code source} covers all that comes from Wikidata: the names and descriptions, also of the items that
 * the page only names, the positions of the item and of the places nearby, and the distances to those.
 */
public record Page(
        @Schema(requiredMode = REQUIRED, description = "The Wikidata ID of the item, a Q and a number.")
        String qid,
        @Schema(requiredMode = REQUIRED, description = "`place` if it has a location, `topic` if not, such as a "
                + "person or a style.")
        String kind,
        @Schema(requiredMode = REQUIRED, description = "The name.")
        String label,
        @Schema(requiredMode = REQUIRED, description = "A short description from Wikidata. Null if it has none.")
        @Nullable String description,
        @Schema(requiredMode = REQUIRED, description = "Whether we suggest going there. False for a topic, and for a "
                + "place that we do not suggest, such as a closed place, one that may be private, or one we know too "
                + "little about. Please offer no map and no directions then.")
        boolean suggested,
        @Schema(requiredMode = REQUIRED, description = "The one or two sentences that are the reason to go. Null if "
                + "we have none.")
        @Nullable Hook hook,
        @Schema(requiredMode = REQUIRED, description = "The introduction from Wikipedia. Null if we have none.")
        @Nullable Summary summary,
        @Schema(requiredMode = REQUIRED, description = "A picture. Null if we have none whose license allows showing "
                + "it.")
        @Nullable Image image,
        @Schema(requiredMode = REQUIRED, description = "Up to 3 musical things that happened here, best first.")
        List<Moment> music,
        @Schema(requiredMode = REQUIRED, description = "Up to 5 books about the area, or up to 3 by the person, best "
                + "first.")
        List<Book> books,
        @Schema(requiredMode = REQUIRED, description = "Where the place is. Null for a topic.")
        @Nullable Location location,
        @Schema(requiredMode = REQUIRED, description = "Address, website and wheelchair access, from OpenStreetMap "
                + "under the ODbL. Null if we have none to show.")
        @Nullable Visit visit,
        @Schema(requiredMode = REQUIRED, description = "Up to 20 links from and to other items, the most telling "
                + "first. Closeness is in `nearby`.")
        List<Link> connected,
        @Schema(requiredMode = REQUIRED, description = "The number of all such links, also those that `connected` "
                + "leaves out.")
        int connectedTotal,
        @Schema(requiredMode = REQUIRED, description = "Up to 8 places worth going to within 5 km, closest first. "
                + "They are picked anew at each request. Some of them may be lesser known; then their `hook` is null.")
        List<Neighbor> nearby,
        @Schema(requiredMode = REQUIRED, description = "The number of all places worth going to within 5 km, also "
                + "those that `nearby` leaves out. `GET /api/v1/items/{qid}/nearby` answers with others.")
        int nearbyTotal,
        @Schema(requiredMode = REQUIRED, description = "Up to 5 ways of 2 or 3 links to places worth visiting, best "
                + "first.")
        List<Trail> trails,
        @Schema(requiredMode = REQUIRED, description = "Covers all that comes from Wikidata: the names and "
                + "descriptions of this item and of those in `connected`, `nearby` and `trails`, the location of this "
                + "item and of those in `nearby`, and the distances in `nearby`, which are computed from locations.")
        Source source) {
}
