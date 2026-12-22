package com.curiosityengine.pipeline.mediawiki;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Wikimedia Commons API endpoint ({@code curiosity.commons.*}); overridden in tests to point at a fake server. */
@ConfigurationProperties("curiosity.commons")
public record CommonsProperties(@DefaultValue("https://commons.wikimedia.org/w/api.php") String apiUrl) {}
