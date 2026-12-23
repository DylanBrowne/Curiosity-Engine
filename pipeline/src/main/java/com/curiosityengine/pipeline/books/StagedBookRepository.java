package com.curiosityengine.pipeline.books;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reads the towns and people to find books for, and writes the books chosen for them ({@code staging.book},
 * {@code staging.book_link}).
 */
@Repository
class StagedBookRepository {

    private static final Logger log = LoggerFactory.getLogger(StagedBookRepository.class);
    private static final String WORK_PAGE = "https://openlibrary.org/works/";

    private final TransactionTemplate tx;
    private final JdbcClient jdbc;

    StagedBookRepository(PlatformTransactionManager txManager, JdbcClient jdbc) {
        this.tx = new TransactionTemplate(txManager);
        this.jdbc = jdbc;
    }

    /**
     * The region's towns, which are its current places with a MusicBrainz area ID (P982), and the people its
     * current places link to who have an Open Library author ID (P648). An item that is a current place is never
     * a person here, as in the graph.
     *
     * <p>Targets are sorted by QID and their IDs by value, so that every run asks in the same order. IDs that
     * {@link OpenLibraryClient} would refuse are left out.
     */
    List<BookTarget> targets(String regionCode) {
        return find(regionCode);
    }

    /** @param regionCode null for the targets of every region */
    private List<BookTarget> find(String regionCode) {
        return jdbc.sql("""
                select p.qid, :aboutPlace as relation, p.label,
                       array(select i.value from staging.place_external_id i
                             where i.qid = p.qid and i.property = 'P3847' and i.value ~ '^place:.*\\S'
                             order by i.value) as ids
                from staging.place p
                where p.retired_at is null
                  and (cast(:region as text) is null or p.region_code = :region)
                  and exists (select 1 from staging.place_external_id a where a.qid = p.qid and a.property = 'P982')
                union all
                select t.qid, :writtenBy, t.label, author.ids
                from staging.topic t
                cross join lateral (select array_agg(i.value order by i.value) as ids
                                    from staging.topic_external_id i
                                    where i.qid = t.qid and i.property = 'P648'
                                      and i.value ~ '^OL[0-9]+A$') author
                where author.ids is not null
                  and 'Q5' = any(t.instance_of)
                  and exists (select 1 from staging.current_topic_link l
                              join staging.place p on p.qid = l.src_qid
                              where l.dst_qid = t.qid
                                and (cast(:region as text) is null or p.region_code = :region))
                  and not exists (select 1 from staging.place p where p.qid = t.qid and p.retired_at is null)
                order by qid""")
                .param("aboutPlace", BookTarget.ABOUT_PLACE)
                .param("writtenBy", BookTarget.WRITTEN_BY)
                .param("region", regionCode)
                .query((rs, n) -> new BookTarget(rs.getString("qid"), rs.getString("relation"), rs.getString("label"),
                        List.of((String[]) rs.getArray("ids").getArray())))
                .list();
    }

    /**
     * How many of the region's current places, and of the topics they link to, have a book from the last successful
     * write. They need not be targets any more: if many are not, that is a loss the drop guard has to see.
     */
    int itemsWithBooks(String regionCode) {
        return findItemsWithBooks(regionCode).size();
    }

    /**
     * The one rule for which region an item with books belongs to. A current place belongs to its own region, also if
     * another region links to it. Any other item belongs to every region with a current place that links to it, so to
     * several, or to none.
     *
     * @param regionCode null for the items that belong to any region
     */
    private List<String> findItemsWithBooks(String regionCode) {
        return jdbc.sql("""
                select distinct b.qid
                from staging.book_link b
                left join staging.place own on own.qid = b.qid and own.retired_at is null
                where (own.qid is not null
                       and (cast(:region as text) is null or own.region_code = :region))
                   or (own.qid is null
                       and exists (select 1 from staging.current_topic_link l
                                   join staging.place p on p.qid = l.src_qid
                                   where l.dst_qid = b.qid
                                     and (cast(:region as text) is null or p.region_code = :region)))""")
                .param("region", regionCode)
                .query(String.class)
                .list();
    }

    /**
     * Makes staging hold exactly these books for the targets, or changes nothing if any part fails. A row whose data
     * is the same is left alone: a book keeps its {@code source_run_id} and {@code updated_at}.
     *
     * <p>An item that is no target of any region any more loses its books too, because no run asks for them again.
     * But one that belongs only to other regions is left to their runs: this region's drop guard does not count it, so
     * removing it here would hide the loss.
     *
     * @param regionCode the region whose targets these are
     * @param targetQids the targets that were looked up. One without an entry in {@code books}, or with an empty
     *                   one, loses its books.
     * @param books      the chosen books, best first. If two targets describe a work differently, the one with the
     *                   first QID counts.
     * @return how many books and links were inserted, changed or deleted
     * @throws IllegalArgumentException if there are books for an item that is not in {@code targetQids}; nothing is
     *                                  written then
     */
    int replace(String regionCode, Set<String> targetQids, Map<BookTarget, List<Book>> books, long runId) {
        List<String> others = books.keySet().stream().map(BookTarget::qid)
                .filter(qid -> !targetQids.contains(qid)).sorted().toList();
        if (!others.isEmpty()) {
            throw new IllegalArgumentException("books for items that are not among the targets: " + others);
        }

        List<Link> links = links(books);
        Collection<Book> works = distinctWorks(links);
        Written written = tx.execute(status -> {
            int changed = upsertBooks(works, runId);
            int deleted = deleteOtherLinks(regionCode, targetQids, links);
            changed += upsertLinks(links);
            deleted += deleteUnlinkedBooks();
            return new Written(changed, deleted);
        });
        log.info("Region {}: {} books and links inserted or changed, {} deleted",
                regionCode, written.changed(), written.deleted());
        return written.changed() + written.deleted();
    }

    private record Written(int changed, int deleted) {}

    private record Link(BookTarget target, int position, Book book) {}

    private static List<Link> links(Map<BookTarget, List<Book>> books) {
        List<Link> links = new ArrayList<>();
        books.entrySet().stream().sorted(Comparator.comparing(entry -> entry.getKey().qid())).forEach(entry -> {
            int position = 1;
            for (Book book : entry.getValue()) {
                links.add(new Link(entry.getKey(), position++, book));
            }
        });
        return links;
    }

    /** Each work once. Sorted by key, so that two runs at the same time lock the books they share in the same order. */
    private static Collection<Book> distinctWorks(List<Link> links) {
        SortedMap<String, Book> works = new TreeMap<>();
        links.forEach(link -> works.putIfAbsent(link.book().workKey(), link.book()));
        return works.values();
    }

    /** One statement per book: {@code unnest} would flatten the lists of authors, and there are only hundreds. */
    private int upsertBooks(Collection<Book> books, long runId) {
        int changed = 0;
        for (Book book : books) {
            changed += jdbc.sql("""
                    insert into staging.book (work_key, title, authors, first_publish_year, source_url,
                                              source_run_id, updated_at)
                    values (:workKey, :title, cast(:authors as text[]), cast(:year as int), :sourceUrl, :runId, now())
                    on conflict (work_key) do update set
                        title = excluded.title, authors = excluded.authors,
                        first_publish_year = excluded.first_publish_year, source_url = excluded.source_url,
                        source_run_id = excluded.source_run_id, updated_at = now()
                    where (book.title, book.authors, book.first_publish_year, book.source_url)
                          is distinct from
                          (excluded.title, excluded.authors, excluded.first_publish_year, excluded.source_url)""")
                    .param("workKey", book.workKey())
                    .param("title", book.title())
                    .param("authors", book.authors().toArray(String[]::new))
                    .param("year", book.firstPublishYear())
                    .param("sourceUrl", WORK_PAGE + book.workKey())
                    .param("runId", runId)
                    .update();
        }
        return changed;
    }

    /**
     * Deletes the targets' links that are not among these, and all links of items that are no target any more and
     * belong to this region or to none.
     */
    private int deleteOtherLinks(String regionCode, Set<String> targetQids, List<Link> links) {
        return jdbc.sql("""
                delete from staging.book_link l
                where (l.qid <> all(cast(:everyTarget as text[]))
                       and (l.qid = any(cast(:ofThisRegion as text[]))
                            or l.qid <> all(cast(:ofAnyRegion as text[]))))
                   or (l.qid = any(cast(:targets as text[]))
                       and (l.qid, l.work_key) not in
                           (select * from unnest(cast(:qids as text[]), cast(:workKeys as text[]))))""")
                .param("everyTarget", texts(find(null), BookTarget::qid))
                .param("ofThisRegion", findItemsWithBooks(regionCode).toArray(String[]::new))
                .param("ofAnyRegion", findItemsWithBooks(null).toArray(String[]::new))
                .param("targets", targetQids.toArray(String[]::new))
                .param("qids", texts(links, link -> link.target().qid()))
                .param("workKeys", texts(links, link -> link.book().workKey()))
                .update();
    }

    private int upsertLinks(List<Link> links) {
        return jdbc.sql("""
                insert into staging.book_link (qid, work_key, relation, position)
                select l.qid, l.work_key, l.relation, l.position
                from unnest(cast(:qids as text[]), cast(:workKeys as text[]), cast(:relations as text[]),
                            cast(:positions as int[]))
                     as l(qid, work_key, relation, position)
                on conflict (qid, work_key) do update set
                    relation = excluded.relation, position = excluded.position
                where (book_link.relation, book_link.position)
                      is distinct from (excluded.relation, excluded.position)""")
                .param("qids", texts(links, link -> link.target().qid()))
                .param("workKeys", texts(links, link -> link.book().workKey()))
                .param("relations", texts(links, link -> link.target().relation()))
                .param("positions", links.stream().map(Link::position).toArray(Integer[]::new))
                .update();
    }

    private int deleteUnlinkedBooks() {
        return jdbc.sql("""
                delete from staging.book b
                where not exists (select 1 from staging.book_link l where l.work_key = b.work_key)""")
                .update();
    }

    private static <T> String[] texts(List<T> rows, Function<T, String> column) {
        return rows.stream().map(column).toArray(String[]::new);
    }
}
