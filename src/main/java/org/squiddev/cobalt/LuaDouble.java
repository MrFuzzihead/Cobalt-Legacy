/*
 * The MIT License (MIT)
 *
 * Original Source: Copyright (c) 2009-2011 Luaj.org. All rights reserved.
 * Modifications: Copyright (c) 2015-2020 SquidDev
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package org.squiddev.cobalt;

import cc.tweaked.cobalt.internal.doubles.DoubleToStringConverter;

import java.nio.charset.StandardCharsets;

/**
 * Extension of {@link LuaNumber} which can hold a Java double as its value.
 * <p>
 * These instances are not instantiated directly by clients, but indirectly via the static functions
 * {@link ValueFactory#valueOf(int)} or {@link ValueFactory#valueOf(double)}. This ensures that values which can be
 * represented as int are wrapped in {@link LuaInteger} instead of {@link LuaDouble}.
 * <p>
 * Almost all APIs implemented in LuaDouble are defined and documented in {@link LuaValue}.
 * <p>
 * The constants {@link #NAN}, {@link #POSINF}, and {@link #NEGINF} may be useful when dealing with NaN or infinite
 * values; their string forms are {@code "nan"}, {@code "inf"}, and {@code "-inf"}.
 *
 * @see LuaValue
 * @see LuaNumber
 * @see LuaInteger
 * @see ValueFactory#valueOf(int)
 * @see ValueFactory#valueOf(double)
 */
public final class LuaDouble extends LuaNumber {
	/**
	 * Constant LuaDouble representing NaN (not a number)
	 */
	public static final LuaDouble NAN = new LuaDouble(Double.NaN);

	/**
	 * Constant LuaDouble representing positive infinity
	 */
	public static final LuaDouble POSINF = new LuaDouble(Double.POSITIVE_INFINITY);

	/**
	 * Constant LuaDouble representing negative infinity
	 */
	public static final LuaDouble NEGINF = new LuaDouble(Double.NEGATIVE_INFINITY);

	/**
	 * Constant String representation for NaN (not a number), "nan"
	 */
	private static final String JSTR_NAN = "nan";


	/**
	 * Constant String representation for positive infinity, "inf"
	 */
	private static final String JSTR_POSINF = "inf";

	/**
	 * Constant String representation for negative infinity, "-inf"
	 */
	private static final String JSTR_NEGINF = "-inf";

	private static final LuaString STR_NAN = ValueFactory.valueOf(JSTR_NAN);
	private static final LuaString STR_POSINF = ValueFactory.valueOf(JSTR_POSINF);
	private static final LuaString STR_NEGINF = ValueFactory.valueOf(JSTR_NEGINF);

	/**
	 * Scratch storage for auto-formatting finite doubles. Large enough for precision 17 output, including sign,
	 * decimal point, exponent and exponent sign.
	 */
	private static final int FORMAT_BUFFER_SIZE = 64;
	private static final ThreadLocal<FormatScratch> FORMAT_SCRATCH = ThreadLocal.withInitial(FormatScratch::new);

	private static final class FormatScratch {
		final byte[] bytes = new byte[FORMAT_BUFFER_SIZE];
		boolean inUse;
	}

	/**
	 * The value being held by this instance.
	 */
	private final double v;

	/**
	 * Convert a double to a {@link LuaNumber}, using an integer representation when lossless.
	 *
	 * @param d The value to convert.
	 * @return The corresponding Lua number.
	 */
	public static LuaNumber valueOf(double d) {
		// Preserve negative zero; it is a distinct IEEE value and is lost by the integer fast path.
		if (d == 0.0 && Double.doubleToRawLongBits(d) != 0) return new LuaDouble(d);

		int id = (int) d;
		return d == id ? LuaInteger.valueOf(id) : new LuaDouble(d);
	}

	/**
	 * Don't allow ints to be boxed by DoubleValues
	 */
	private LuaDouble(double d) {
		this.v = d;
	}

	public int hashCode() {
		return Double.hashCode(v);
	}

	/**
	 * Get the value as a double.
	 *
	 * @return The double value.
	 */
	public double doubleValue() {
		return v;
	}

	@Override
	public double toDouble() {
		return v;
	}

	@Override
	public int toInteger() {
		return (int) (long) v;
	}

	@Override
	public boolean equals(Object o) {
		return o instanceof LuaDouble && ((LuaDouble) o).v == v;
	}

	private static LuaString toLuaString(byte[] bytes, int length) {
		byte[] copy = new byte[length];
		System.arraycopy(bytes, 0, copy, 0, length);
		return LuaString.valueOf(copy, 0, length);
	}

	private static double parseFormatted(byte[] bytes, int length) {
		try {
			// Formatted doubles are ASCII, so ISO-8859-1 maps bytes to the same characters as LuaString.toString.
			return Double.parseDouble(new String(bytes, 0, length, StandardCharsets.ISO_8859_1));
		} catch (NumberFormatException e) {
			return Double.NaN;
		}
	}

	private LuaString toLuaStringAuto() {
		FormatScratch scratch = FORMAT_SCRATCH.get();
		boolean borrowed = false;
		if (!scratch.inUse) {
			scratch.inUse = true;
			borrowed = true;
		} else {
			// Re-entrant formatting should never happen, but fall back to fresh storage rather than sharing scratch.
			scratch = new FormatScratch();
		}

		try {
			int length = DoubleToStringConverter.toPrecisionBytes(
				v, 15, DoubleToStringConverter.FormatOptions.DEFAULT, scratch.bytes
			);
			double valueLow = parseFormatted(scratch.bytes, length);
			if (valueLow == v) return toLuaString(scratch.bytes, length);

			length = DoubleToStringConverter.toPrecisionBytes(
				v, 17, DoubleToStringConverter.FormatOptions.DEFAULT, scratch.bytes
			);
			return toLuaString(scratch.bytes, length);
		} finally {
			if (borrowed) scratch.inUse = false;
		}
	}

	@Override
	public String toString() {
		if (Double.isNaN(v)) return JSTR_NAN;
		if (Double.isInfinite(v)) return v < 0 ? JSTR_NEGINF : JSTR_POSINF;
		return toLuaStringAuto().toString();
	}

	@Override
	public LuaString checkLuaString() {
		if (Double.isNaN(v)) return STR_NAN;
		if (Double.isInfinite(v)) return v < 0 ? STR_NEGINF : STR_POSINF;
		return toLuaStringAuto();
	}

	@Override
	public LuaValue toLuaString() {
		return checkLuaString();
	}

	@Override
	public int checkInteger() {
		return (int) (long) v;
	}

	@Override
	public long checkLong() {
		return (long) v;
	}

	@Override
	public double checkDouble() {
		return v;
	}

	@Override
	public String checkString() {
		return toString();
	}
}
