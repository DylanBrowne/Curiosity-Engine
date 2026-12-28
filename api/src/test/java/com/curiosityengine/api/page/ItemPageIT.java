package com.curiosityengine.api.page;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.curiosityengine.api.support.ApiTestBase;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class ItemPageIT extends ApiTestBase {

    @MockitoSpyBean
    private ContentRepository content;

    @Autowired
    private PageService pages;

    @Autowired
    private PlatformTransactionManager transactions;

    @BeforeEach
    void emptyTheGraph() {
        graph.clear();
    }

    @Test
    void fullPlace() throws Exception {
        graph.place("Q1", "A hall", 47.6, -122.3);
        graph.description("Q1", "music hall in Seattle");
        graph.topic("Q2", "An artist");
        graph.placeHook("Q1", "music", "An artist played here.");
        graph.summary("Q1", "A hall is a hall.");
        graph.image("Q1");
        graph.musicMoment("Q1", 2, null);
        graph.musicMoment("Q1", 1, "Q2");
        graph.musicMomentDate("Q1", 1, LocalDate.of(1990, 3, 4), 1990);
        graph.musicMoment("Q1", 3, null);
        graph.musicMomentDate("Q1", 3, null, null);
        graph.book("OL1W", "A book");
        graph.bookLink("Q1", "OL1W", "about_place", 1);
        graph.osmFeature("n1", "https://hall.example/");
        graph.osmLink("Q1", "n1", true, true);
        graph.osmExtract("test", Instant.parse("2026-12-01T20:00:00Z"));
        graph.edge("Q1", "Q2", "recorded_here", null, null);
        graph.place("Q3", "A house", 47.601, -122.3);
        graph.suggestion("Q3", true);
        graph.placeHook("Q3", "written", "A house with a slide.");

        mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "qid": "Q1",
                          "kind": "place",
                          "label": "A hall",
                          "description": "music hall in Seattle",
                          "suggested": false,
                          "hook": {
                            "kind": "music",
                            "text": "An artist played here.",
                            "source": {
                              "name": "MusicBrainz",
                              "url": "https://example.org/Q1",
                              "license": "CC0-1.0",
                              "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/"
                            }
                          },
                          "summary": {
                            "text": "A hall is a hall.",
                            "source": {
                              "name": "Wikipedia",
                              "url": "https://en.wikipedia.org/wiki/Q1",
                              "license": "CC-BY-SA-4.0",
                              "licenseUrl": "https://creativecommons.org/licenses/by-sa/4.0/"
                            }
                          },
                          "image": {
                            "thumbUrl": "https://upload.wikimedia.org/thumb/Q1.jpg",
                            "originalUrl": "https://upload.wikimedia.org/Q1.jpg",
                            "artist": "A photographer",
                            "credit": "Own work",
                            "attributionRequired": true,
                            "source": {
                              "name": "Wikimedia Commons",
                              "url": "https://commons.wikimedia.org/wiki/File:Q1.jpg",
                              "license": "CC BY-SA 4.0",
                              "licenseUrl": "https://creativecommons.org/licenses/by-sa/4.0/"
                            }
                          },
                          "music": [
                            {
                              "kind": "release",
                              "text": "An artist made A record here.",
                              "artistName": "An artist",
                              "artistQid": "Q2",
                              "title": "A record",
                              "on": "1990-03-04",
                              "source": {
                                "name": "MusicBrainz",
                                "url": "https://musicbrainz.org/place/Q1",
                                "license": "CC0-1.0",
                                "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/"
                              }
                            },
                            {
                              "kind": "release",
                              "text": "An artist made A record here.",
                              "artistName": "An artist",
                              "artistQid": null,
                              "title": "A record",
                              "on": "1990",
                              "source": {
                                "name": "MusicBrainz",
                                "url": "https://musicbrainz.org/place/Q1",
                                "license": "CC0-1.0",
                                "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/"
                              }
                            },
                            {
                              "kind": "release",
                              "text": "An artist made A record here.",
                              "artistName": "An artist",
                              "artistQid": null,
                              "title": "A record",
                              "on": null,
                              "source": {
                                "name": "MusicBrainz",
                                "url": "https://musicbrainz.org/place/Q1",
                                "license": "CC0-1.0",
                                "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/"
                              }
                            }
                          ],
                          "books": [
                            {
                              "title": "A book",
                              "authors": ["An author"],
                              "firstPublishYear": 1990,
                              "relation": "about_place",
                              "source": {
                                "name": "Open Library",
                                "url": "https://openlibrary.org/works/OL1W",
                                "license": "none-named",
                                "licenseUrl": null
                              }
                            }
                          ],
                          "location": {"lat": 47.6, "lon": -122.3},
                          "visit": {
                            "name": "A name",
                            "address": {
                              "houseNumber": "1",
                              "street": "Main Street",
                              "unit": null,
                              "city": "Seattle",
                              "state": "WA",
                              "postcode": "98101"
                            },
                            "website": "https://hall.example/",
                            "wheelchair": "yes",
                            "snapshotAt": "2026-12-01T20:00:00Z",
                            "source": {
                              "name": "© OpenStreetMap contributors",
                              "url": "https://www.openstreetmap.org/node/1",
                              "license": "ODbL-1.0",
                              "licenseUrl": "https://www.openstreetmap.org/copyright"
                            }
                          },
                          "connected": [
                            {
                              "relation": "recorded_here",
                              "direction": "out",
                              "item": {
                                "qid": "Q2",
                                "kind": "topic",
                                "label": "An artist",
                                "description": null,
                                "hasContent": false
                              },
                              "source": {
                                "name": "MusicBrainz",
                                "url": "https://musicbrainz.org/place/Q1",
                                "license": "CC0-1.0",
                                "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/"
                              }
                            }
                          ],
                          "connectedTotal": 1,
                          "nearby": [
                            {
                              "item": {
                                "qid": "Q3",
                                "kind": "place",
                                "label": "A house",
                                "description": null,
                                "hasContent": false
                              },
                              "location": {"lat": 47.601, "lon": -122.3},
                              "distanceMeters": 111,
                              "hook": {
                                "kind": "written",
                                "text": "A house with a slide.",
                                "source": {
                                  "name": "Wikipedia",
                                  "url": "https://example.org/Q3",
                                  "license": "CC-BY-SA-4.0",
                                  "licenseUrl": "https://creativecommons.org/licenses/by-sa/4.0/"
                                }
                              }
                            }
                          ],
                          "nearbyTotal": 1,
                          "trails": [],
                          "source": {
                            "name": "Wikidata",
                            "url": "https://www.wikidata.org/wiki/Q1",
                            "license": "CC0-1.0",
                            "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/"
                          }
                        }
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void emptyPlace() throws Exception {
        graph.place("Q1", "A hill", 47.6, -122.3);

        mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "qid": "Q1",
                          "kind": "place",
                          "label": "A hill",
                          "description": null,
                          "suggested": false,
                          "hook": null,
                          "summary": null,
                          "image": null,
                          "music": [],
                          "books": [],
                          "location": {"lat": 47.6, "lon": -122.3},
                          "visit": null,
                          "connected": [],
                          "connectedTotal": 0,
                          "nearby": [],
                          "nearbyTotal": 0,
                          "trails": [],
                          "source": {
                            "name": "Wikidata",
                            "url": "https://www.wikidata.org/wiki/Q1",
                            "license": "CC0-1.0",
                            "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/"
                          }
                        }
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void fieldsComeInTheOrderAPageShowsThem() throws Exception {
        graph.place("Q1", "A hill", 47.6, -122.3);

        String body = mvc.perform(get("/api/v1/items/Q1")).andReturn().getResponse().getContentAsString();

        assertThat(JsonMapper.shared().readTree(body).propertyNames()).containsExactly("qid", "kind", "label",
                "description", "suggested", "hook", "summary", "image", "music", "books", "location", "visit",
                "connected", "connectedTotal", "nearby", "nearbyTotal", "trails", "source");
    }

    @Test
    void topicHasNoLocation() throws Exception {
        graph.topic("Q2", "An architect");
        graph.book("OL1W", "A book");
        graph.bookLink("Q2", "OL1W", "written_by", 1);

        mvc.perform(get("/api/v1/items/Q2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("topic"))
                .andExpect(jsonPath("$.location").value((Object) null))
                .andExpect(jsonPath("$.suggested").value(false))
                .andExpect(jsonPath("$.nearbyTotal").value(0))
                .andExpect(jsonPath("$.books[0].relation").value("written_by"));
    }

    /** What AI wrote from an article has the article's license, and the reader can compare it with the article. */
    @Test
    void writtenHookNamesWikipedia() throws Exception {
        graph.place("Q1", "A fort", 47.6, -122.3);
        graph.placeHook("Q1", "written", "Something happened here.");

        mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(jsonPath("$.hook.kind").value("written"))
                .andExpect(jsonPath("$.hook.source.name").value("Wikipedia"))
                .andExpect(jsonPath("$.hook.source.url").value("https://example.org/Q1"))
                .andExpect(jsonPath("$.hook.source.license").value("CC-BY-SA-4.0"));
    }

    @Test
    void atMostThreeMomentsAndFiveBooks() throws Exception {
        graph.place("Q1", "A hall", 47.6, -122.3);
        // The table itself allows no fourth moment.
        graph.musicMoment("Q1", 3, null);
        graph.musicMoment("Q1", 1, null);
        graph.musicMoment("Q1", 2, null);
        // It does allow two books at one position, and so a sixth.
        for (int position : new int[] {5, 3, 1, 4, 2}) {
            graph.book("OL" + position + "W", "Book " + position);
            graph.bookLink("Q1", "OL" + position + "W", "about_place", position);
        }
        graph.book("OL6W", "Book 6");
        graph.bookLink("Q1", "OL6W", "about_place", 5);

        mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(jsonPath("$.music.length()").value(3))
                .andExpect(jsonPath("$.books[*].title")
                        .value(org.hamcrest.Matchers.contains("Book 1", "Book 2", "Book 3", "Book 4", "Book 5")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"q5317", "Q0", "Q05", "5317"})
    void malformedIdIs400(String id) throws Exception {
        mvc.perform(get("/api/v1/items/{qid}", id))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.detail").value("An item ID is a Q and a number, for example Q5317."));
    }

    @Test
    void unknownItemIs404() throws Exception {
        mvc.perform(get("/api/v1/items/Q404"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.detail").value("There is no item with this ID. It may have left with a newer "
                        + "build of the data. Check the ID, or follow a link from another page."));
    }

    @Test
    void pageNeverMixesTwoBuilds() throws Exception {
        writeBuild("old");
        // A build commits between the first query of the page and the second.
        doAnswer(invocation -> {
            Object item = invocation.callRealMethod();
            graph.inOneTransaction(() -> {
                graph.clear();
                writeBuild("new");
            });
            return item;
        }).doCallRealMethod().when(content).item(anyString());

        mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(jsonPath("$.label").value("old label"))
                .andExpect(jsonPath("$.summary.text").value("old summary"))
                .andExpect(jsonPath("$.books[0].title").value("old book"));
        mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(jsonPath("$.label").value("new label"))
                .andExpect(jsonPath("$.summary.text").value("new summary"))
                .andExpect(jsonPath("$.books[0].title").value("new book"));
    }

    @Test
    void weakerOuterTransactionIsRefused() {
        graph.place("Q1", "A hill", 47.6, -122.3);
        // The default isolation, READ COMMITTED, would give each query a snapshot of its own.
        var weaker = new TransactionTemplate(transactions);

        assertThatThrownBy(() -> weaker.execute(status -> pages.page("Q1")))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private static void writeBuild(String build) {
        graph.place("Q1", build + " label", 47.6, -122.3);
        graph.summary("Q1", build + " summary");
        graph.book("OL1W", build + " book");
        graph.bookLink("Q1", "OL1W", "about_place", 1);
    }
}
