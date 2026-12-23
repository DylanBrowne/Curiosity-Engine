package com.curiosityengine.pipeline.books;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class BookParserTest {

    private final BookParser parser = new BookParser(JsonMapper.builder().build());

    @Test
    void parsesBothResponseShapes() {
        String subject = """
                {"work_count": 2, "works": [
                  {"key": "/works/OL1W", "title": " Invented Town ", "edition_count": 3, "first_publish_year": 1950,
                   "cover_id": 7, "authors": [{"name": " A. Writer "}, {"name": "B. Writer"}]},
                  {"key": "/works/OL2W", "title": "Undated", "authors": [{"name": "A. Writer"}]}]}""";
        String author = """
                {"numFound": 2, "docs": [
                  {"key": "/works/OL1W", "title": " Invented Town ", "edition_count": 3, "first_publish_year": 1950,
                   "author_name": [" A. Writer ", "B. Writer"]},
                  {"key": "/works/OL2W", "title": "Undated", "author_name": ["A. Writer"]}]}""";
        List<Book> expected = List.of(
                new Book("OL1W", "Invented Town", List.of("A. Writer", "B. Writer"), 1950, 3),
                new Book("OL2W", "Undated", List.of("A. Writer"), null, 0));

        assertThat(parser.subject(subject)).isEqualTo(expected);
        assertThat(parser.author(author)).isEqualTo(expected);
    }

    @Test
    void emptySubjectGivesNoBooks() {
        assertThat(parser.subject("{\"work_count\": 0, \"works\": []}")).isEmpty();
        assertThat(parser.author("{\"numFound\": 0, \"docs\": []}")).isEmpty();
    }

    @Test
    void workWithoutTitleOrAuthorIsDropped() {
        String json = """
                {"works": [
                  {"key": "/works/OL1W", "authors": [{"name": "A. Writer"}]},
                  {"key": "/works/OL2W", "title": "  ", "authors": [{"name": "A. Writer"}]},
                  {"key": "/works/OL3W", "title": "No authors"},
                  {"key": "/works/OL4W", "title": "Empty authors", "authors": []},
                  {"key": "/works/OL5W", "title": "Blank author", "authors": [{"name": " "}, {}]}]}""";

        assertThat(parser.subject(json)).isEmpty();
    }

    @Test
    void workWithoutAWorkKeyIsDropped() {
        String json = """
                {"docs": [
                  {"title": "No key", "author_name": ["A. Writer"]},
                  {"key": "/books/OL1M", "title": "An edition", "author_name": ["A. Writer"]},
                  {"key": "/works/OL1W/../../x", "title": "Odd", "author_name": ["A. Writer"]},
                  {"key": "OL1W", "title": "Bare", "author_name": ["A. Writer"]}]}""";

        assertThat(parser.author(json)).isEmpty();
    }

    @Test
    void spamAuthorIsIgnored() {
        String json = """
                {"works": [
                  {"key": "/works/OL1W", "title": "Kept",
                   "authors": [{"name": "Phone Number List | Databases List"}, {"name": "A. Writer"}]},
                  {"key": "/works/OL2W", "title": "Dropped",
                   "authors": [{"name": "Phone Number List | Databases List"}]}]}""";

        assertThat(parser.subject(json)).containsExactly(new Book("OL1W", "Kept", List.of("A. Writer"), null, 0));
    }
}
