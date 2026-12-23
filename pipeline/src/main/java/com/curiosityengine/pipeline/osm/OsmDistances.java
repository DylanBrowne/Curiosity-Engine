package com.curiosityengine.pipeline.osm;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Gatherers;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Measures how far each place is from the features it may be linked to. PostGIS does the work, because
 * there is no geometry library on the Java side (ADR 0002).
 *
 * <p>The distances decide which links are shown, and nothing may be written to staging before that is
 * known. So the shapes go into a temporary table, which the database drops when the transaction ends.
 */
@Component
class OsmDistances {

    private static final int BATCH_SIZE = 500;

    private final TransactionTemplate tx;
    private final JdbcClient jdbc;

    OsmDistances(PlatformTransactionManager txManager, JdbcClient jdbc) {
        this.tx = new TransactionTemplate(txManager);
        this.jdbc = jdbc;
    }

    /**
     * @param invalidFeatureIds features whose shape PostGIS calls invalid, such as an outline that crosses itself
     * @param distances         metres from the place's point to the nearest part of the feature, 0 inside an
     *                          outline. A link whose feature has no shape is absent.
     */
    record Result(Set<String> invalidFeatureIds, Map<LinkKey, Double> distances) {

        Result {
            invalidFeatureIds = Set.copyOf(invalidFeatureIds);
            distances = Map.copyOf(distances);
        }
    }

    /**
     * Checks the shape of every feature, and measures every link whose feature has one. An invalid shape is
     * measured as PostGIS repairs it. That is good enough to tell that a feature is far away, although the
     * shape itself is not good enough to show.
     */
    Result measure(Map<String, OsmFeature> features, List<CandidateLink> links) {
        List<OsmFeature> withShape = features.values().stream().filter(f -> f.geometry() != null).toList();
        if (withShape.isEmpty()) {
            return new Result(Set.of(), Map.of());
        }
        return tx.execute(status -> {
            jdbc.sql("""
                    create temporary table osm_shape (feature_id text primary key, geom geometry)
                    on commit drop""").update();
            withShape.stream().gather(Gatherers.windowFixed(BATCH_SIZE)).forEach(this::loadShapes);
            Set<String> invalid = repairInvalidShapes();
            Map<LinkKey, Double> distances = new HashMap<>();
            links.stream().gather(Gatherers.windowFixed(BATCH_SIZE))
                    .forEach(batch -> distances.putAll(distances(batch)));
            return new Result(invalid, distances);
        });
    }

    private void loadShapes(List<OsmFeature> features) {
        jdbc.sql("""
                insert into osm_shape (feature_id, geom)
                select f.feature_id, ST_GeomFromGeoJSON(f.geojson)
                from unnest(cast(:ids as text[]), cast(:geojson as text[])) as f(feature_id, geojson)""")
                .param("ids", features.stream().map(OsmFeature::featureId).toArray(String[]::new))
                .param("geojson", features.stream().map(OsmFeature::geometry).toArray(String[]::new))
                .update();
    }

    /** Returns the features whose shape was invalid. A shape that PostGIS cannot repair becomes null or empty. */
    private Set<String> repairInvalidShapes() {
        return jdbc.sql("""
                update osm_shape set geom = ST_MakeValid(geom) where not ST_IsValid(geom)
                returning feature_id""")
                .query(String.class)
                .set();
    }

    /** The distance from anything to an empty shape, or to none, is null, so those are left out. */
    private Map<LinkKey, Double> distances(List<CandidateLink> links) {
        Map<LinkKey, Double> distances = new HashMap<>();
        jdbc.sql("""
                select l.qid, l.feature_id,
                       ST_Distance(ST_SetSRID(ST_MakePoint(p.longitude, p.latitude), 4326)::geography,
                                   s.geom::geography) as distance_m
                from unnest(cast(:qids as text[]), cast(:featureIds as text[])) as l(qid, feature_id)
                join staging.place p on p.qid = l.qid
                join osm_shape s on s.feature_id = l.feature_id
                where not ST_IsEmpty(s.geom)""")
                .param("qids", links.stream().map(l -> l.key().qid()).toArray(String[]::new))
                .param("featureIds", links.stream().map(l -> l.key().featureId()).toArray(String[]::new))
                .query(rs -> {
                    distances.put(new LinkKey(rs.getString("qid"), rs.getString("feature_id")),
                            rs.getDouble("distance_m"));
                });
        return distances;
    }
}
