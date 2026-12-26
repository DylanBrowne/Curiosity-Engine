package com.curiosityengine.api.page;

/** Where a part of a page comes from, so that a client can credit it. */
record Source(String name, String url, String license, String licenseUrl) {
}
