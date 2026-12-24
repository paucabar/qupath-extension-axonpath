package qupath.ext.axonpath.core;

import java.util.ArrayList;
import java.util.List;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.simplify.DouglasPeuckerSimplifier;

import qupath.lib.roi.RoiTools;
import qupath.lib.roi.interfaces.ROI;

/**
 * Shape measurements that depend on the length of an outline.
 * <p>
 * Segmented objects are traced along pixel edges, so their outlines are staircases of horizontal and
 * vertical steps. The length of a staircase overestimates the perimeter by an amount that depends on
 * the shape and its orientation (27% for a circle, whose circularity would be about 0.62). Here the
 * perimeter of such outlines is measured on a smoothed copy; the ROI itself is never modified.
 */
class OutlineTools {

    /** Minimum number of right-angled corners for an outline to be treated as a pixel staircase. */
    private static final int MIN_STEP_CORNERS = 12;

    private OutlineTools() {
        throw new UnsupportedOperationException("Do not instantiate this class");
    }

    /**
     * Circularity (4π × area / perimeter²), with the perimeter of pixel-stepped outlines corrected.
     * ROIs without pixel steps give the same value as {@link RoiTools#getCircularity(ROI)}.
     * The result is at most 1 for corrected outlines.
     *
     * @param roi an area ROI
     * @return the circularity, or NaN if the ROI is not an area
     */
    static double getCircularity(ROI roi) {
        if (!roi.isArea())
            return Double.NaN;

        double perimeter = 0;
        boolean corrected = false;
        for (Coordinate[] ring : getRings(roi.getGeometry())) {
            double step = getStepLength(ring);
            if (step > 0) {
                corrected = true;
                perimeter += smoothSteps(ring, step).getLength();
            } else {
                for (int i = 1; i < ring.length; i++)
                    perimeter += ring[i].distance(ring[i - 1]);
            }
        }
        if (!corrected)
            return RoiTools.getCircularity(roi);
        return Math.min(1.0, 4 * Math.PI * roi.getArea() / (perimeter * perimeter));
    }

    /** Closed coordinate rings of all polygons in the geometry, including holes. */
    private static List<Coordinate[]> getRings(Geometry geometry) {
        var rings = new ArrayList<Coordinate[]>();
        for (int i = 0; i < geometry.getNumGeometries(); i++) {
            if (geometry.getGeometryN(i) instanceof Polygon polygon) {
                rings.add(polygon.getExteriorRing().getCoordinates());
                for (int h = 0; h < polygon.getNumInteriorRing(); h++)
                    rings.add(polygon.getInteriorRingN(h).getCoordinates());
            }
        }
        return rings;
    }

    /**
     * Estimates the size of the pixel steps in a closed ring, or returns 0 if it is not a staircase.
     * <p>
     * At least half of the edges in a staircase are one step long, so the lower quartile of the lengths
     * is one step even if clipping the object has left a few shorter edges. Outlines edited by hand can
     * be part staircase, part smooth: they count as staircases if they have enough right-angled corners.
     */
    private static double getStepLength(Coordinate[] ring) {
        int n = ring.length - 1;
        int corners = 0;
        var lengths = new ArrayList<Double>();
        for (int i = 0; i < n; i++) {
            Coordinate a = ring[i];
            Coordinate b = ring[i + 1];
            Coordinate c = ring[(i + 1) % n + 1];
            if ((isHorizontal(a, b) && isVertical(b, c)) || (isVertical(a, b) && isHorizontal(b, c)))
                corners++;
            if (isHorizontal(a, b) || isVertical(a, b))
                lengths.add(a.distance(b));
        }
        if (corners < MIN_STEP_CORNERS)
            return 0;
        lengths.sort(null);
        return lengths.get(lengths.size() / 4);
    }

    /**
     * Replaces the steps with a line through the midpoints of the pixel edges, then simplifies it with a
     * tolerance of one step (Douglas-Peucker), which removes most of the remaining jaggedness.
     * Edges that are neither horizontal nor vertical keep their end points.
     */
    private static Geometry smoothSteps(Coordinate[] ring, double step) {
        var points = new ArrayList<Coordinate>();
        for (int i = 1; i < ring.length; i++) {
            Coordinate a = ring[i - 1];
            Coordinate b = ring[i];
            if (isHorizontal(a, b) || isVertical(a, b)) {
                int nPixels = (int) Math.max(1, Math.round(a.distance(b) / step));
                for (int k = 0; k < nPixels; k++) {
                    double f = (k + 0.5) / nPixels;
                    points.add(new Coordinate(a.x + f * (b.x - a.x), a.y + f * (b.y - a.y)));
                }
            } else {
                points.add(a.copy());
                points.add(b.copy());
            }
        }
        points.add(points.get(0).copy());
        LineString line = new GeometryFactory()
                .createLineString(points.toArray(Coordinate[]::new));
        return DouglasPeuckerSimplifier.simplify(line, step);
    }

    private static boolean isHorizontal(Coordinate a, Coordinate b) {
        return Math.abs(a.y - b.y) < 1e-6 && Math.abs(a.x - b.x) >= 1e-6;
    }

    private static boolean isVertical(Coordinate a, Coordinate b) {
        return Math.abs(a.x - b.x) < 1e-6 && Math.abs(a.y - b.y) >= 1e-6;
    }
}
