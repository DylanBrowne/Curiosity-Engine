package com.curiosityengine.api.suggestion;

import com.curiosityengine.api.page.Page;

/** A place worth suggesting, and how far it is: in kilometres with one decimal, or null without a position. */
record Suggestion(Double distanceKm, Page place) {
}
