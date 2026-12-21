package com.curiosityengine.pipeline.region;

import java.util.ArrayList;
import java.util.List;

/**
 * A latitude/longitude rectangle in decimal degrees (WGS84). Does not support boxes crossing the
 * antimeridian (west must be less than east), which none of the planned regions need.
 */
public record BoundingBox(double south, double west, double north, double east) {

    /** Guards against floating-point noise turning an exact multiple into one extra sliver tile. */
    private static final double EPSILON = 1e-9;

    public BoundingBox {
        if (!(south >= -90 && north <= 90 && south < north)) {
            throw new IllegalArgumentException(
                    "Invalid latitudes: need -90 <= south < north <= 90, got south=%s north=%s".formatted(south, north));
        }
        if (!(west >= -180 && east <= 180 && west < east)) {
            throw new IllegalArgumentException(
                    "Invalid longitudes: need -180 <= west < east <= 180, got west=%s east=%s".formatted(west, east));
        }
    }

    /** Whether the point lies inside the box; points exactly on an edge count as inside. */
    public boolean contains(double latitude, double longitude) {
        return latitude >= south && latitude <= north && longitude >= west && longitude <= east;
    }

    /**
     * Splits the box into a grid of tiles of {@code tileDegrees} on each side, row by row from the
     * south-west corner. Tiles on the north and east edges are clipped to the box, so the tiles
     * cover the box exactly with no overlap.
     *
     * <p>Edges are computed as {@code origin + index * size} rather than by repeatedly adding
     * {@code size}, so rounding error doesn't accumulate across the grid.
     */
    public List<BoundingBox> tiles(double tileDegrees) {
        if (!(tileDegrees > 0)) {
            throw new IllegalArgumentException("tileDegrees must be positive, got " + tileDegrees);
        }
        int rows = steps(north - south, tileDegrees);
        int cols = steps(east - west, tileDegrees);
        List<BoundingBox> tiles = new ArrayList<>(rows * cols);
        for (int r = 0; r < rows; r++) {
            double tileSouth = south + r * tileDegrees;
            double tileNorth = r == rows - 1 ? north : south + (r + 1) * tileDegrees;
            for (int c = 0; c < cols; c++) {
                double tileWest = west + c * tileDegrees;
                double tileEast = c == cols - 1 ? east : west + (c + 1) * tileDegrees;
                tiles.add(new BoundingBox(tileSouth, tileWest, tileNorth, tileEast));
            }
        }
        return tiles;
    }

    private static int steps(double span, double size) {
        return (int) Math.ceil(span / size - EPSILON);
    }
}
