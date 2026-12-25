package com.curiosityengine.pipeline.osm;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Gatherers;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reads the places to link, and writes the result ({@code staging.osm_feature}, {@code staging.osm_link},
 * {@code staging.osm_extract}).
 *
 * <p>Regions are refreshed one at a time but share the features table, because a place in each can link
 * to the same feature. So links are deleted per region, and a feature only once no region links to it.
 */
@Repository
class StagedOsmRepository {

    private static final Logger log = LoggerFactory.getLogger(StagedOsmRepository.class);
    private static final int BATCH_SIZE = 500;
    private static final Pattern LAST_PARENTHESES = Pattern.compile("\\s*\\([^()]*\\)$");

    private final TransactionTemplate tx;
    private final JdbcClient jdbc;

    StagedOsmRepository(PlatformTransactionManager txManager, JdbcClient jdbc) {
        this.tx = new TransactionTemplate(txManager);
        this.jdbc = jdbc;
    }

    /** The region's places that are not retired, each with the feature IDs Wikidata claims for it, if any. */
    SortedMap<String, Set<String>> currentPlaces(String regionCode) {
        SortedMap<String, Set<String>> places = new TreeMap<>();
        jdbc.sql("""
                select p.qid, c.feature_id
                from staging.place p
                left join staging.place_osm_claim c on c.qid = p.qid
                where p.region_code = :region and p.retired_at is null""")
                .param("region", regionCode)
                .query(rs -> {
                    Set<String> claims = places.computeIfAbsent(rs.getString("qid"), qid -> new TreeSet<>());
                    String featureId = rs.getString("feature_id");
                    if (featureId != null) {
                        claims.add(featureId);
                    }
                });
        return places;
    }

    /**
     * The names each current place of the region goes by: its label first, then the title of its English Wikipedia
     * article without the part in parentheses at its end, which only tells articles apart.
     */
    Map<String, List<String>> placeNames(String regionCode) {
        Map<String, List<String>> names = new TreeMap<>();
        jdbc.sql("""
                select qid, label, wikipedia_en_title
                from staging.place
                where region_code = :region and retired_at is null""")
                .param("region", regionCode)
                .query(rs -> {
                    names.put(rs.getString("qid"),
                            names(rs.getString("label"), rs.getString("wikipedia_en_title")));
                });
        return names;
    }

    private static List<String> names(String label, String title) {
        String plain = title == null ? "" : LAST_PARENTHESES.matcher(title).replaceFirst("");
        return Stream.of(label, plain).filter(name -> !name.isBlank()).distinct().toList();
    }

    /** How many of the region's current places have a link that is shown, from the last successful write. */
    int shownPlaceCount(String regionCode) {
        return jdbc.sql("""
                select count(distinct l.qid)
                from staging.osm_link l
                join staging.place p on p.qid = l.qid
                where p.region_code = :region and p.retired_at is null and l.held_back_reason is null""")
                .param("region", regionCode)
                .query(Integer.class)
                .single();
    }

    /**
     * Makes staging hold exactly these links for the region, and the features they name, or changes
     * nothing if any part fails.
     *
     * <p>As in {@code StagedPlaceRepository.upsert}, a row whose data is the same is left alone. It keeps its
     * {@code source_run_id}, {@code updated_at} and {@code extract_id}, even if this snapshot is newer.
     *
     * @param extractId the snapshot the features were read from
     * @param features  features by ID. Those that no link names are ignored.
     * @param links     every link of the region's current places, held back or not
     * @return how many features and links were inserted or changed. Deletions are only logged.
     */
    int replace(String regionCode, long extractId, Map<String, OsmFeature> features, List<OsmLink> links,
            long runId) {
        Collection<OsmFeature> linked = linkedFeatures(features, links);
        Written written = tx.execute(status -> {
            // A link needs its feature to exist, so features are written first and deleted last.
            int changed = 0;
            for (List<OsmFeature> batch : linked.stream().gather(Gatherers.windowFixed(BATCH_SIZE)).toList()) {
                changed += upsertFeatures(batch, extractId, runId);
            }
            for (List<OsmLink> batch : links.stream().gather(Gatherers.windowFixed(BATCH_SIZE)).toList()) {
                changed += upsertLinks(batch, runId);
            }
            int deletedLinks = deleteOtherLinks(regionCode, links);
            int deletedFeatures = deleteUnlinkedFeatures();
            upsertExtract(regionCode, extractId, runId);
            return new Written(changed, deletedLinks, deletedFeatures);
        });
        log.info("Region {}: {} OSM features and links inserted or changed; {} links and {} features deleted",
                regionCode, written.changed(), written.deletedLinks(), written.deletedFeatures());
        return written.changed();
    }

    private record Written(int changed, int deletedLinks, int deletedFeatures) {}

    /** Sorted by ID, so that two runs at the same time lock the features they share in the same order. */
    private static Collection<OsmFeature> linkedFeatures(Map<String, OsmFeature> features, List<OsmLink> links) {
        SortedMap<String, OsmFeature> linked = new TreeMap<>();
        for (OsmLink link : links) {
            String featureId = link.key().featureId();
            OsmFeature feature = features.get(featureId);
            if (feature == null) {
                throw new IllegalArgumentException("no feature given for the link " + link.key());
            }
            linked.put(featureId, feature);
        }
        return linked.values();
    }

    /** PostGIS compares two shapes by their exact coordinates here, so a slightly moved corner is a change. */
    private int upsertFeatures(List<OsmFeature> features, long extractId, long runId) {
        List<OsmTagFields> fields = features.stream().map(f -> OsmTagFields.from(f.tags())).toList();
        return jdbc.sql("""
                insert into staging.osm_feature (feature_id, osm_type, osm_id, version, name, geom, opening_hours,
                                                 website, wheelchair, addr_housenumber, addr_street, addr_unit,
                                                 addr_city, addr_state, addr_postcode,
                                                 extract_id, source_run_id, updated_at)
                select f.feature_id, f.osm_type, f.osm_id, f.version, f.name, ST_GeomFromGeoJSON(f.geojson),
                       f.opening_hours, f.website, f.wheelchair, f.housenumber, f.street, f.unit,
                       f.city, f.state, f.postcode,
                       :extractId, :runId, now()
                from unnest(cast(:ids as text[]), cast(:types as text[]), cast(:osmIds as bigint[]),
                            cast(:versions as int[]), cast(:names as text[]), cast(:geojson as text[]),
                            cast(:openingHours as text[]), cast(:websites as text[]), cast(:wheelchairs as text[]),
                            cast(:housenumbers as text[]), cast(:streets as text[]), cast(:units as text[]),
                            cast(:cities as text[]), cast(:states as text[]), cast(:postcodes as text[]))
                     as f(feature_id, osm_type, osm_id, version, name, geojson, opening_hours, website, wheelchair,
                          housenumber, street, unit, city, state, postcode)
                on conflict (feature_id) do update set
                    osm_type = excluded.osm_type, osm_id = excluded.osm_id, version = excluded.version,
                    name = excluded.name, geom = excluded.geom, opening_hours = excluded.opening_hours,
                    website = excluded.website, wheelchair = excluded.wheelchair,
                    addr_housenumber = excluded.addr_housenumber, addr_street = excluded.addr_street,
                    addr_unit = excluded.addr_unit, addr_city = excluded.addr_city,
                    addr_state = excluded.addr_state, addr_postcode = excluded.addr_postcode,
                    extract_id = excluded.extract_id, source_run_id = excluded.source_run_id, updated_at = now()
                where (osm_feature.osm_type, osm_feature.osm_id, osm_feature.version, osm_feature.name,
                       osm_feature.geom, osm_feature.opening_hours, osm_feature.website, osm_feature.wheelchair,
                       osm_feature.addr_housenumber, osm_feature.addr_street, osm_feature.addr_unit,
                       osm_feature.addr_city, osm_feature.addr_state, osm_feature.addr_postcode)
                      is distinct from
                      (excluded.osm_type, excluded.osm_id, excluded.version, excluded.name,
                       excluded.geom, excluded.opening_hours, excluded.website, excluded.wheelchair,
                       excluded.addr_housenumber, excluded.addr_street, excluded.addr_unit,
                       excluded.addr_city, excluded.addr_state, excluded.addr_postcode)""")
                .param("ids", texts(features, OsmFeature::featureId))
                .param("types", texts(features, f -> f.type().osmName()))
                .param("osmIds", features.stream().map(OsmFeature::osmId).toArray(Long[]::new))
                .param("versions", features.stream().map(OsmFeature::version).toArray(Integer[]::new))
                .param("names", texts(fields, OsmTagFields::name))
                .param("geojson", texts(features, OsmFeature::geometry))
                .param("openingHours", texts(fields, OsmTagFields::openingHours))
                .param("websites", texts(fields, OsmTagFields::website))
                .param("wheelchairs", texts(fields, OsmTagFields::wheelchair))
                .param("housenumbers", texts(fields, OsmTagFields::housenumber))
                .param("streets", texts(fields, OsmTagFields::street))
                .param("units", texts(fields, OsmTagFields::unit))
                .param("cities", texts(fields, OsmTagFields::city))
                .param("states", texts(fields, OsmTagFields::state))
                .param("postcodes", texts(fields, OsmTagFields::postcode))
                .param("extractId", extractId)
                .param("runId", runId)
                .update();
    }

    /**
     * {@code found_by} travels as one comma-separated text per link, because {@code unnest} flattens an
     * array of arrays.
     */
    private int upsertLinks(List<OsmLink> links, long runId) {
        return jdbc.sql("""
                insert into staging.osm_link (qid, feature_id, found_by, is_main, distance_m, held_back_reason,
                                              visit_check, source_run_id, updated_at)
                select l.qid, l.feature_id, string_to_array(l.found_by, ','), l.is_main, l.distance_m,
                       l.held_back_reason, l.visit_check, :runId, now()
                from unnest(cast(:qids as text[]), cast(:featureIds as text[]), cast(:foundBy as text[]),
                            cast(:main as boolean[]), cast(:distances as double precision[]),
                            cast(:reasons as text[]), cast(:visitChecks as text[]))
                     as l(qid, feature_id, found_by, is_main, distance_m, held_back_reason, visit_check)
                on conflict (qid, feature_id) do update set
                    found_by = excluded.found_by, is_main = excluded.is_main, distance_m = excluded.distance_m,
                    held_back_reason = excluded.held_back_reason, visit_check = excluded.visit_check,
                    source_run_id = excluded.source_run_id, updated_at = now()
                where (osm_link.found_by, osm_link.is_main, osm_link.distance_m, osm_link.held_back_reason,
                       osm_link.visit_check)
                      is distinct from
                      (excluded.found_by, excluded.is_main, excluded.distance_m, excluded.held_back_reason,
                       excluded.visit_check)""")
                .param("qids", texts(links, l -> l.key().qid()))
                .param("featureIds", texts(links, l -> l.key().featureId()))
                .param("foundBy", texts(links,
                        l -> l.foundBy().stream().map(FoundBy::dbValue).collect(Collectors.joining(","))))
                .param("main", links.stream().map(OsmLink::main).toArray(Boolean[]::new))
                .param("distances", links.stream().map(OsmLink::distanceM).toArray(Double[]::new))
                .param("reasons", texts(links, l -> l.heldBack() ? l.heldBackReason().dbValue() : null))
                .param("visitChecks", texts(links, l -> l.visitCheck() == null ? null : l.visitCheck().dbValue()))
                .param("runId", runId)
                .update();
    }

    /** Deletes the region's links that are not in the list, including those of places retired since. */
    private int deleteOtherLinks(String regionCode, List<OsmLink> links) {
        return jdbc.sql("""
                delete from staging.osm_link l
                using staging.place p
                where p.qid = l.qid and p.region_code = :region
                  and (l.qid, l.feature_id) not in
                      (select * from unnest(cast(:qids as text[]), cast(:featureIds as text[])))""")
                .param("region", regionCode)
                .param("qids", texts(links, l -> l.key().qid()))
                .param("featureIds", texts(links, l -> l.key().featureId()))
                .update();
    }

    private int deleteUnlinkedFeatures() {
        return jdbc.sql("""
                delete from staging.osm_feature f
                where not exists (select 1 from staging.osm_link l where l.feature_id = f.feature_id)""")
                .update();
    }

    private void upsertExtract(String regionCode, long extractId, long runId) {
        jdbc.sql("""
                insert into staging.osm_extract (region_code, extract_id, source_run_id)
                values (:region, :extractId, :runId)
                on conflict (region_code) do update set
                    extract_id = excluded.extract_id, source_run_id = excluded.source_run_id
                where osm_extract.extract_id <> excluded.extract_id""")
                .param("region", regionCode)
                .param("extractId", extractId)
                .param("runId", runId)
                .update();
    }

    /** One column of the rows as an array. A missing value stays in it as null, so that the columns line up. */
    private static <T> String[] texts(List<T> rows, Function<T, String> column) {
        return rows.stream().map(column).toArray(String[]::new);
    }
}
