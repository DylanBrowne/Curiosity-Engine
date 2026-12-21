package com.curiosityengine.pipeline.region;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.Test;

class BoundingBoxTest {

    private static final double EPS = 1e-9;

    @Test
    void tilesCoverBoxExactly() {
        BoundingBox box = new BoundingBox(47.0, -123.0, 47.5, -122.0); // 0.5 lat x 1.0 lon

        List<BoundingBox> tiles = box.tiles(0.25);

        assertThat(tiles).hasSize(8);
        double area = tiles.stream().mapToDouble(t -> (t.north() - t.south()) * (t.east() - t.west())).sum();
        assertThat(area).isCloseTo(0.5 * 1.0, within(EPS)); // full coverage, given no overlap
        for (int i = 0; i < tiles.size(); i++) {
            for (int j = i + 1; j < tiles.size(); j++) {
                assertThat(overlapArea(tiles.get(i), tiles.get(j))).isCloseTo(0.0, within(EPS));
            }
        }
        assertThat(tiles).allSatisfy(t -> {
            assertThat(t.south()).isGreaterThanOrEqualTo(box.south());
            assertThat(t.north()).isLessThanOrEqualTo(box.north());
            assertThat(t.west()).isGreaterThanOrEqualTo(box.west());
            assertThat(t.east()).isLessThanOrEqualTo(box.east());
        });
    }

    @Test
    void tilesClipAtEdges() {
        BoundingBox box = new BoundingBox(10.0, 20.0, 10.3, 20.3);

        List<BoundingBox> tiles = box.tiles(0.25);

        assertThat(tiles).hasSize(4);
        BoundingBox last = tiles.getLast();
        assertThat(last.north() - last.south()).isCloseTo(0.05, within(EPS));
        assertThat(last.east() - last.west()).isCloseTo(0.05, within(EPS));
        assertThat(last.north()).isEqualTo(10.3);
        assertThat(last.east()).isEqualTo(20.3);
    }

    @Test
    void containsIsInclusiveOfEdges() {
        BoundingBox box = new BoundingBox(10, 20, 11, 21);

        assertThat(box.contains(10.5, 20.5)).isTrue();
        assertThat(box.contains(10, 20)).isTrue();
        assertThat(box.contains(11, 21)).isTrue();
        assertThat(box.contains(9.999, 20.5)).isFalse();
        assertThat(box.contains(10.5, 21.001)).isFalse();
    }

    @Test
    void rejectsInvertedBox() {
        assertThatThrownBy(() -> new BoundingBox(48.0, -122.0, 47.0, -121.0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BoundingBox(47.0, -121.0, 48.0, -122.0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsOutOfRangeCoordinates() {
        assertThatThrownBy(() -> new BoundingBox(-91.0, 0.0, 0.0, 1.0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BoundingBox(0.0, 0.0, 1.0, 181.0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonPositiveTileSize() {
        BoundingBox box = new BoundingBox(0.0, 0.0, 1.0, 1.0);
        assertThatThrownBy(() -> box.tiles(0)).isInstanceOf(IllegalArgumentException.class);
    }

    private static double overlapArea(BoundingBox a, BoundingBox b) {
        double lat = Math.min(a.north(), b.north()) - Math.max(a.south(), b.south());
        double lon = Math.min(a.east(), b.east()) - Math.max(a.west(), b.west());
        return lat > 0 && lon > 0 ? lat * lon : 0.0;
    }
}
