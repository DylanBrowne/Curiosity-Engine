package com.curiosityengine.pipeline.enrich;

import java.util.Collection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Writes parsed Wikipedia summaries, full articles and Commons images ({@code staging.wikipedia_summary},
 * {@code staging.wikipedia_article}, {@code staging.item_image}).
 */
@Repository
public class StagedEnrichmentRepository {

    private final JdbcClient jdbc;

    public StagedEnrichmentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public int summaryCount() {
        return jdbc.sql("select count(*) from staging.wikipedia_summary").query(Integer.class).single();
    }

    public int imageCount() {
        return jdbc.sql("select count(*) from staging.item_image").query(Integer.class).single();
    }

    /**
     * Inserts the summary, or updates it if any data column changed. Same no-op rule as
     * {@code StagedPlaceRepository.upsert}: an unchanged row keeps its {@code source_run_id} and
     * {@code updated_at}.
     *
     * @return true if the row was inserted or actually changed
     */
    public boolean upsertSummary(String qid, WikipediaSummary s, long runId) {
        return jdbc.sql("""
                insert into staging.wikipedia_summary (qid, title, page_id, revision_id, extract, source_url,
                                                       license, source_run_id, updated_at)
                values (:qid, :title, :pageId, :revisionId, :extract, :sourceUrl, :license, :runId, now())
                on conflict (qid) do update set
                    title = excluded.title, page_id = excluded.page_id, revision_id = excluded.revision_id,
                    extract = excluded.extract, source_url = excluded.source_url, license = excluded.license,
                    source_run_id = excluded.source_run_id, updated_at = now()
                where (wikipedia_summary.title, wikipedia_summary.page_id, wikipedia_summary.revision_id,
                       wikipedia_summary.extract, wikipedia_summary.source_url, wikipedia_summary.license)
                      is distinct from
                      (excluded.title, excluded.page_id, excluded.revision_id, excluded.extract,
                       excluded.source_url, excluded.license)""")
                .param("qid", qid)
                .param("title", s.title())
                .param("pageId", s.pageId())
                .param("revisionId", s.revisionId())
                .param("extract", s.extract())
                .param("sourceUrl", s.sourceUrl())
                .param("license", s.license())
                .param("runId", runId)
                .update() == 1;
    }

    /**
     * Stores the full article of a place. Same no-op rule as {@link #upsertSummary}.
     *
     * @param article the parsed page, whose extract is the whole text
     */
    public boolean upsertArticle(String qid, WikipediaSummary article, long runId) {
        return jdbc.sql("""
                insert into staging.wikipedia_article (qid, revision_id, full_text, source_run_id, updated_at)
                values (:qid, :revisionId, :fullText, :runId, now())
                on conflict (qid) do update set
                    revision_id = excluded.revision_id, full_text = excluded.full_text,
                    source_run_id = excluded.source_run_id, updated_at = now()
                where (wikipedia_article.revision_id, wikipedia_article.full_text)
                      is distinct from (excluded.revision_id, excluded.full_text)""")
                .param("qid", qid)
                .param("revisionId", article.revisionId())
                .param("fullText", article.extract())
                .param("runId", runId)
                .update() == 1;
    }

    /** Same no-op rule as {@link #upsertSummary}. */
    public boolean upsertImage(String qid, ItemImage i, long runId) {
        return jdbc.sql("""
                insert into staging.item_image (qid, file_name, thumb_url, original_url, description_url,
                                                license_code, license_name, license_url, attribution_required,
                                                artist, credit, source_run_id, updated_at)
                values (:qid, :fileName, :thumbUrl, :originalUrl, :descriptionUrl, :licenseCode, :licenseName,
                        :licenseUrl, :attributionRequired, :artist, :credit, :runId, now())
                on conflict (qid) do update set
                    file_name = excluded.file_name, thumb_url = excluded.thumb_url,
                    original_url = excluded.original_url, description_url = excluded.description_url,
                    license_code = excluded.license_code, license_name = excluded.license_name,
                    license_url = excluded.license_url, attribution_required = excluded.attribution_required,
                    artist = excluded.artist, credit = excluded.credit,
                    source_run_id = excluded.source_run_id, updated_at = now()
                where (item_image.file_name, item_image.thumb_url, item_image.original_url,
                       item_image.description_url, item_image.license_code, item_image.license_name,
                       item_image.license_url, item_image.attribution_required, item_image.artist,
                       item_image.credit)
                      is distinct from
                      (excluded.file_name, excluded.thumb_url, excluded.original_url, excluded.description_url,
                       excluded.license_code, excluded.license_name, excluded.license_url,
                       excluded.attribution_required, excluded.artist, excluded.credit)""")
                .param("qid", qid)
                .param("fileName", i.fileName())
                .param("thumbUrl", i.thumbUrl())
                .param("originalUrl", i.originalUrl())
                .param("descriptionUrl", i.descriptionUrl())
                .param("licenseCode", i.licenseCode())
                .param("licenseName", i.licenseName())
                .param("licenseUrl", i.licenseUrl())
                .param("attributionRequired", i.attributionRequired())
                .param("artist", i.artist())
                .param("credit", i.credit())
                .param("runId", runId)
                .update() == 1;
    }

    /** Deletes the summaries of the given QIDs (rejected items). Returns rows deleted. */
    public int deleteSummaries(Collection<String> qids) {
        return jdbc.sql("delete from staging.wikipedia_summary where qid = any(:qids)")
                .param("qids", qids.toArray(String[]::new)).update();
    }

    /** Deletes the images of the given QIDs (rejected items). Returns rows deleted. */
    public int deleteImages(Collection<String> qids) {
        return jdbc.sql("delete from staging.item_image where qid = any(:qids)")
                .param("qids", qids.toArray(String[]::new)).update();
    }

    /**
     * Deletes every summary whose QID is not listed (items that are no longer targets). An empty
     * collection deletes all rows.
     */
    public int deleteSummariesNotIn(Collection<String> qids) {
        return jdbc.sql("delete from staging.wikipedia_summary where qid <> all(:qids)")
                .param("qids", qids.toArray(String[]::new)).update();
    }

    /** Article counterpart of {@link #deleteSummariesNotIn}; an empty collection deletes all rows. */
    public int deleteArticlesNotIn(Collection<String> qids) {
        return jdbc.sql("delete from staging.wikipedia_article where qid <> all(:qids)")
                .param("qids", qids.toArray(String[]::new)).update();
    }

    /** Image counterpart of {@link #deleteSummariesNotIn}; an empty collection deletes all rows. */
    public int deleteImagesNotIn(Collection<String> qids) {
        return jdbc.sql("delete from staging.item_image where qid <> all(:qids)")
                .param("qids", qids.toArray(String[]::new)).update();
    }
}
