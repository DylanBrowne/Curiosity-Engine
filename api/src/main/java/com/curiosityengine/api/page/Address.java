package com.curiosityengine.api.page;

/** A postal address. There is one only if the street is known; any other field may be null. */
record Address(String houseNumber, String street, String unit, String city, String state, String postcode) {
}
