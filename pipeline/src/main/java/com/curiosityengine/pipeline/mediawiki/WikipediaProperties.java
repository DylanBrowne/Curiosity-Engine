package com.curiosityengine.pipeline.mediawiki;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** English Wikipedia API endpoint ({@code curiosity.wikipedia.*}); overridden in tests to point at a fake server. */
@ConfigurationProperties("curiosity.wikipedia")
public record WikipediaProperties(@DefaultValue("https://en.wikipedia.org/w/api.php") String apiUrl) {}
