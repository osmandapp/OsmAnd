package net.osmand.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import net.osmand.util.MapUtils;

import org.junit.Test;

public class PlaceOutlineTest {

	private static final double LAT = 50.0;
	private static final double LON = 10.0;
	private static final double LAT_PER_METRE = 1 / 111200.0;
	private static final double LON_PER_METRE = 1 / (111320.0 * Math.cos(Math.toRadians(LAT)));

	/** Outline from {x, y} points in metres east and north of a point. */
	private static PlaceOutline outline(double... metres) {
		int[] coords = new int[metres.length];
		for (int i = 0; i < metres.length; i += 2) {
			coords[i] = MapUtils.get31TileNumberX(LON + metres[i] * LON_PER_METRE);
			coords[i + 1] = MapUtils.get31TileNumberY(LAT + metres[i + 1] * LAT_PER_METRE);
		}
		return new PlaceOutline(coords);
	}

	private static PlaceOutline circle(double rx, double ry) {
		double[] m = new double[72];
		for (int i = 0; i < 36; i++) {
			double a = Math.toRadians(i * 10);
			m[2 * i] = rx * Math.cos(a);
			m[2 * i + 1] = ry * Math.sin(a);
		}
		return outline(m);
	}

	@Test
	public void shapes() {
		assertEquals(PlaceOutline.Shape.SQUARE, outline(0, 0, 50, 0, 50, 50, 0, 50).getShape());
		assertEquals(PlaceOutline.Shape.RECTANGLE, outline(0, 0, 120, 0, 120, 40, 0, 40).getShape());
		assertEquals(PlaceOutline.Shape.TRIANGLE, outline(0, 0, 80, 0, 40, 60).getShape());
		assertEquals(PlaceOutline.Shape.ROUND, circle(40, 40).getShape());
		assertEquals(PlaceOutline.Shape.OVAL, circle(45, 30).getShape());
		// An L: deep notch
		assertEquals(PlaceOutline.Shape.IRREGULAR, outline(0, 0, 100, 0, 100, 20, 20, 20, 20, 100, 0, 100).getShape());
		assertNull(outline(0, 0, 5, 0, 5, 5, 0, 5).getShape());
	}

	@Test
	public void sizeAndAxis() {
		PlaceOutline p = outline(0, 0, 40, 0, 40, 120, 0, 120);
		assertEquals(4800, p.getArea(), 100);
		assertEquals(120, p.getLength(), 2);
		assertEquals(40, p.getWidth(), 2);
		assertTrue(p.isElongated());
		double axis = p.getAxis();
		assertTrue(axis < 3 || axis > 177);
	}

	@Test
	public void sideOfAPoint() {
		PlaceOutline p = outline(0, 0, 100, 0, 100, 100, 0, 100);
		assertEquals(0, p.getSide(LAT + 150 * LAT_PER_METRE, LON + 50 * LON_PER_METRE));
		assertEquals(2, p.getSide(LAT + 50 * LAT_PER_METRE, LON + 150 * LON_PER_METRE));
		assertEquals(5, p.getSide(LAT - 50 * LAT_PER_METRE, LON - 50 * LON_PER_METRE));
	}
}
