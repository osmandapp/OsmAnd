package net.osmand.binary;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.util.Random;
import java.util.TreeSet;

import org.junit.Test;

import net.osmand.binary.NameTileCodec.Buf;
import net.osmand.binary.NameTileCodec.EliasFano;

public class NameTileCodecTest {

	@Test
	public void eliasFanoExample() {
		long[] list = { 2, 5, 9, 18, 21, 22, 40, 57 };
		EliasFano ef = write(list, 64, 3);
		assertEquals(3, EliasFano.lowBits(8, 64));
		assertEquals(5, EliasFano.byteSize(8, 64)); // 24 low + 16 high bits
		assertEquals(22, ef.get(5));
		assertEquals(4, ef.lowerBound(19)); // 21
		assertEquals(6, ef.lowerBound(30)); // 40, the buckets between are empty
		assertEquals(8, ef.lowerBound(58));
		assertEquals(8, ef.lowerBound(1000));
		assertArrayEquals(list, toLongs(ef.toArray()));
	}

	@Test
	public void emptyListHasNoBytes() {
		assertEquals(0, EliasFano.byteSize(0, 500_000));
		assertEquals(0, write(new long[0], 500_000, 0).lowerBound(7));
	}

	@Test
	public void eliasFanoRandomAgainstBruteForce() {
		Random rnd = new Random(42);
		for (int iter = 0; iter < 300; iter++) {
			int u = 1 + rnd.nextInt(iter % 3 == 0 ? 100 : 300_000);
			int n = 1 + rnd.nextInt(Math.min(u, iter % 2 == 0 ? 5 : 20_000));
			TreeSet<Long> s = new TreeSet<>();
			while (s.size() < n) {
				s.add((long) rnd.nextInt(u));
			}
			long[] list = s.stream().mapToLong(Long::longValue).toArray();
			EliasFano ef = write(list, u, rnd.nextInt(5));
			assertArrayEquals(list, toLongs(ef.toArray()));
			for (int k = 0; k < 50; k++) {
				int i = rnd.nextInt(n);
				assertEquals(list[i], ef.get(i));
				long x = rnd.nextInt(u + 2);
				int expected = 0;
				while (expected < n && list[expected] < x) {
					expected++;
				}
				assertEquals("x=" + x, expected, ef.lowerBound(x));
			}
		}
	}

	@Test
	public void packedAndVarints() {
		Random rnd = new Random(7);
		for (int width = 1; width <= 26; width++) {
			long[] values = rnd.longs(100, 0, 1L << width).toArray();
			byte[] b = new byte[(100 * width + 7) / 8];
			for (int i = 0; i < values.length; i++) {
				NameTileCodec.setBits(b, (long) i * width, width, values[i]);
			}
			for (int i = 0; i < values.length; i++) {
				assertEquals(values[i], NameTileCodec.bits(b, (long) i * width, width));
			}
		}
		assertEquals(0, NameTileCodec.width(1));
		assertEquals(3, NameTileCodec.width(8));
		assertEquals(4, NameTileCodec.width(9));
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		long[] values = { 0, 1, 127, 128, 300, Integer.MAX_VALUE, 1L << 40 };
		for (long v : values) {
			NameTileCodec.writeVarint(out, v);
		}
		Buf b = new Buf(out.toByteArray(), 0);
		for (long v : values) {
			assertEquals(v, b.varlong());
		}
	}

	private static EliasFano write(long[] list, long u, int offset) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(new byte[offset], 0, offset);
		NameTileCodec.writeEliasFano(list, list.length, u, out);
		assertEquals(offset + EliasFano.byteSize(list.length, u), out.size());
		return new EliasFano(out.toByteArray(), offset, list.length, u);
	}

	private static long[] toLongs(int[] a) {
		long[] r = new long[a.length];
		for (int i = 0; i < r.length; i++) {
			r[i] = a[i];
		}
		return r;
	}
}
