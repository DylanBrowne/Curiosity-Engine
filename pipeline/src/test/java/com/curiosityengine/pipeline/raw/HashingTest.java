package com.curiosityengine.pipeline.raw;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The raw stores compare with hashes that are already in the database, so the same text must always give the same one. */
class HashingTest {

    @Test
    void knownTextsKeepTheirHash() {
        assertThat(Hashing.sha256("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(Hashing.sha256("Café Allegro, Tacoma’s")).as("hashed as UTF-8")
                .isEqualTo("406a6843bd6b2025706b5dcd73e57e3a2249bd8534c38a196edcdb69523a1c23");
    }
}
