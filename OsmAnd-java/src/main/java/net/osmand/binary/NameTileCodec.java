package net.osmand.binary;

import java.io.ByteArrayOutputStream;

/**
 * Codes of the lists of OsmAndNameTileIndex (OBF.proto): Elias-Fano lists, packed numbers, varints and morton codes of
 * tiles.
 */
class NameTileCodec {

	/**
	 * n ascending numbers below u: [n * l low bits][n + ((u - 1) >> l) + 1 high bits in unary], both padded to a byte. An
	 * empty list has no bytes.
	 */
	static class EliasFano {
		private static final int SAMPLE = 64;

		private final byte[] data;
		private final int n;
		private final int l;
		private final long lowStartBit;
		private final long highStartBit;
		private final long highLength;
		// position of every SAMPLE-th one of the high bits, built on the first random access
		private int[] ones;
		// all numbers, decoded on the first lowerBound
		private long[] values;

		EliasFano(byte[] data, int offset, int n, long u) {
			this.data = data;
			this.n = n;
			this.l = lowBits(n, u);
			this.lowStartBit = 8L * offset;
			this.highStartBit = 8L * (offset + lowBytes(n, l));
			this.highLength = highLength(n, u, l);
		}

		static int lowBits(int n, long u) {
			long q = n == 0 ? 0 : u / n;
			return q >= 1 ? 63 - Long.numberOfLeadingZeros(q) : 0;
		}

		private static long highLength(int n, long u, int l) {
			return n == 0 ? 0 : n + ((u - 1) >>> l) + 1;
		}

		private static int lowBytes(int n, int l) {
			return (int) (((long) n * l + 7) / 8);
		}

		static int byteSize(int n, long u) {
			int l = lowBits(n, u);
			return lowBytes(n, l) + (int) ((highLength(n, u, l) + 7) / 8);
		}

		int size() {
			return n;
		}

		long get(int i) {
			if (values != null) {
				return values[i];
			}
			return ((select(i) - i) << l) | low(i);
		}

		/** index of the first number >= x, size() if there is none */
		int lowerBound(long x) {
			if (values == null) {
				// a search reads a number many times, select() is slow for that
				values = toLongArray();
			}
			int from = 0;
			int to = n;
			while (from < to) {
				int mid = (from + to) >>> 1;
				if (values[mid] < x) {
					from = mid + 1;
				} else {
					to = mid;
				}
			}
			return from;
		}

		private long[] toLongArray() {
			long[] r = new long[n];
			long pos = highStartBit;
			long high = 0;
			for (int i = 0; i < n; i++, pos++) {
				while (!bit(data, pos)) {
					high++;
					pos++;
				}
				r[i] = (high << l) | low(i);
			}
			return r;
		}

		int[] toArray() {
			int[] r = new int[n];
			long pos = highStartBit;
			long high = 0;
			for (int i = 0; i < n; i++, pos++) {
				while (!bit(data, pos)) {
					high++;
					pos++;
				}
				r[i] = (int) ((high << l) | low(i));
			}
			return r;
		}

		private long low(int i) {
			return bits(data, lowStartBit + (long) i * l, l);
		}

		/** position in the high bits of the i-th one */
		private long select(int i) {
			if (ones == null) {
				ones = sampleOnes();
			}
			int p = ones[i / SAMPLE];
			for (int k = i % SAMPLE; ; p++) {
				if (bit(data, highStartBit + p) && k-- == 0) {
					return p;
				}
			}
		}

		private int[] sampleOnes() {
			int[] r = new int[n / SAMPLE + 1];
			int count = 0;
			for (int p = 0; p < highLength; p++) {
				if (bit(data, highStartBit + p)) {
					if (count % SAMPLE == 0) {
						r[count / SAMPLE] = p;
					}
					count++;
				}
			}
			return r;
		}
	}

	static void writeEliasFano(long[] values, int n, long u, ByteArrayOutputStream out) {
		int l = EliasFano.lowBits(n, u);
		byte[] low = new byte[EliasFano.lowBytes(n, l)];
		byte[] high = new byte[(int) ((EliasFano.highLength(n, u, l) + 7) / 8)];
		long prev = -1;
		for (int i = 0; i < n; i++) {
			long v = values[i];
			if (v < prev || v >= u) {
				throw new IllegalArgumentException("Not sorted or out of range: " + v + " after " + prev + ", u = " + u);
			}
			prev = v;
			setBits(low, (long) i * l, l, v);
			setBits(high, (v >>> l) + i, 1, 1);
		}
		out.write(low, 0, low.length);
		out.write(high, 0, high.length);
	}

	/** bits of a number below u */
	static int width(int u) {
		return u <= 1 ? 0 : 32 - Integer.numberOfLeadingZeros(u - 1);
	}

	static int packedBytes(long n, int u) {
		return (int) ((n * width(u) + 7) / 8);
	}

	private static boolean bit(byte[] b, long pos) {
		return (b[(int) (pos >>> 3)] & (1 << (pos & 7))) != 0;
	}

	static long bits(byte[] b, long pos, int len) {
		long r = 0;
		for (int got = 0; got < len; ) {
			int shift = (int) (pos & 7);
			int take = Math.min(8 - shift, len - got);
			r |= (long) ((b[(int) (pos >>> 3)] >>> shift) & ((1 << take) - 1)) << got;
			got += take;
			pos += take;
		}
		return r;
	}

	static void setBits(byte[] b, long pos, int len, long v) {
		for (int i = 0; i < len; i++, pos++) {
			if (((v >>> i) & 1) != 0) {
				b[(int) (pos >>> 3)] |= (byte) (1 << (pos & 7));
			}
		}
	}

	/** Reads varints from an array. */
	static class Buf {
		final byte[] b;
		int pos;

		Buf(byte[] b, int pos) {
			this.b = b;
			this.pos = pos;
		}

		long varlong() {
			long r = 0;
			for (int shift = 0; ; shift += 7) {
				byte x = b[pos++];
				r |= ((long) (x & 0x7f)) << shift;
				if ((x & 0x80) == 0) {
					return r;
				}
			}
		}

		int varint() {
			return (int) varlong();
		}

		EliasFano eliasFano(int n, long u) {
			EliasFano r = new EliasFano(b, pos, n, u);
			pos += EliasFano.byteSize(n, u);
			return r;
		}
	}

	static void writeVarint(ByteArrayOutputStream out, long v) {
		while ((v & ~0x7fL) != 0) {
			out.write((int) ((v & 0x7f) | 0x80));
			v >>>= 7;
		}
		out.write((int) v);
	}
}
