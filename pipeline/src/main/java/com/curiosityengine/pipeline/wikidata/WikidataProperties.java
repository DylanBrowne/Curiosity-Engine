package com.curiosityengine.pipeline.wikidata;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Wikidata endpoints ({@code curiosity.wikidata.*}); overridden in tests to point at a fake server. */
@ConfigurationProperties("curiosity.wikidata")
public record WikidataProperties(
        @DefaultValue("https://query.wikidata.org/sparql") String sparqlUrl,
        @DefaultValue("https://www.wikidata.org/w/api.php") String apiUrl) {}
