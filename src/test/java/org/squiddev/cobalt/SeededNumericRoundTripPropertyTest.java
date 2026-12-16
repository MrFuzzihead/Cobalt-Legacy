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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package org.squiddev.cobalt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Seeded numeric round-trip properties complementing the fixed golden corpus in {@code NumericFormattingTest}.
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class SeededNumericRoundTripPropertyTest {
	private static final long SEED = 0x5EEDD0B1E5L;
	private static final int RANDOM_FINITE_COUNT = 1200;
	private static final int SUBNORMAL_COUNT = 900;
	private static final int HUGE_COUNT = 900;
	private static final int TINY_COUNT = 600;
	private static final int MODERATE_COUNT = 600;

	private static final long SIGN_MASK = 0x8000000000000000L;
	private static final long EXPONENT_MASK = 0x7FF0000000000000L;
	private static final long MANTISSA_MASK = 0x000FFFFFFFFFFFFFL;

	private static long finiteBits(long sign, long exponent, long mantissa) {
		return sign | (exponent << 52) | mantissa;
	}

	private static long randomMantissa(Random random) {
		return random.nextLong() & MANTISSA_MASK;
	}

	private static long randomFinitePattern(Random random) {
		while (true) {
			long bits = random.nextLong();
			if ((bits & EXPONENT_MASK) != EXPONENT_MASK) return bits;
		}
	}

	private static List<Long> generateFinitePatterns() {
		Random random = new Random(SEED);
		List<Long> patterns = new ArrayList<>();

		// Deliberate boundaries, including signed zero, minimum subnormal, and maximum finite values.
		patterns.add(0x0000000000000000L);
		patterns.add(0x8000000000000000L);
		patterns.add(0x0000000000000001L);
		patterns.add(0x8000000000000001L);
		patterns.add(0x000FFFFFFFFFFFFFL);
		patterns.add(0x0010000000000000L);
		patterns.add(0x7FEFFFFFFFFFFFFFL);
		patterns.add(0xFFEFFFFFFFFFFFFFL);

		for (int i = 0; i < RANDOM_FINITE_COUNT; i++) {
			patterns.add(randomFinitePattern(random));
		}
		for (int i = 0; i < SUBNORMAL_COUNT; i++) {
			long mantissa = randomMantissa(random);
			if (mantissa == 0) mantissa = 1;
			patterns.add(finiteBits(random.nextBoolean() ? SIGN_MASK : 0, 0, mantissa));
		}
		for (int i = 0; i < HUGE_COUNT; i++) {
			long exponent = 0x700 + random.nextInt(0xFE);
			patterns.add(finiteBits(random.nextBoolean() ? SIGN_MASK : 0, exponent, randomMantissa(random)));
		}
		for (int i = 0; i < TINY_COUNT; i++) {
			long exponent = 1 + random.nextInt(0x100);
			patterns.add(finiteBits(random.nextBoolean() ? SIGN_MASK : 0, exponent, randomMantissa(random)));
		}
		for (int i = 0; i < MODERATE_COUNT; i++) {
			long exponent = 0x300 + random.nextInt(0x200);
			patterns.add(finiteBits(random.nextBoolean() ? SIGN_MASK : 0, exponent, randomMantissa(random)));
		}

		return patterns;
	}

	private static Varargs runLua(LuaState state, String source) throws Exception {
		return LuaThread.runMain(
			state,
			LoadState.load(
				state,
				new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)),
				"=seeded-numeric-property",
				state.globals()
			)
		);
	}

	@Test
	public void seededFiniteDoublesRoundTripBitwise() throws Exception {
		List<Long> patterns = generateFinitePatterns();
		assertTrue(patterns.size() >= 4000, "expected several thousand generated patterns");

		LuaTable inputs = new LuaTable();
		List<Long> expectedBits = new ArrayList<>(patterns.size());
		int index = 1;
		for (long bits : patterns) {
			double value = Double.longBitsToDouble(bits);
			assertTrue(Double.isFinite(value));

			LuaNumber number = LuaDouble.valueOf(value);
			String text = number.toString();
			assertEquals(text, number.checkLuaString().toString(), "format mismatch for bits 0x" + Long.toHexString(bits));
			assertEquals(text, number.toLuaString().checkString(), "toLuaString mismatch for bits 0x" + Long.toHexString(bits));

			double parsedDirect = LuaString.valueOf(text).toDouble();
			assertEquals(
				bits, Double.doubleToRawLongBits(parsedDirect),
				"direct LuaString parse mismatch for bits 0x" + Long.toHexString(bits) + " text " + text
			);

			inputs.rawset(index++, ValueFactory.valueOf(text));
			expectedBits.add(bits);
		}

		LuaState state = new LuaState();
		CoreLibraries.standardGlobals(state);
		state.globals().rawset("seededInputs", inputs);
		Varargs result = runLua(state, """
			local outputs = {}
			local inputs = seededInputs
			for i = 1, #inputs do
				outputs[i] = tonumber(inputs[i])
			end
			return outputs
			""");

		LuaTable outputs = result.first().checkTable();
		for (int i = 0; i < expectedBits.size(); i++) {
			LuaValue output = outputs.rawget(i + 1);
			LuaNumber number = assertInstanceOf(LuaNumber.class, output, "tonumber returned non-number at index " + (i + 1));
			assertEquals(
				expectedBits.get(i), Double.doubleToRawLongBits(number.toDouble()),
				"Lua tonumber round-trip mismatch at index " + (i + 1)
			);
		}
	}

	@Test
	public void seededSpecialValuesKeepCanonicalStrings() throws Exception {
		Random random = new Random(SEED ^ 0xFFFFL);

		for (int i = 0; i < 200; i++) {
			long mantissa = randomMantissa(random);
			if (mantissa == 0) mantissa = 1;
			long bits = finiteBits(random.nextBoolean() ? SIGN_MASK : 0, 0x7FF, mantissa);
			double value = Double.longBitsToDouble(bits);
			assertTrue(Double.isNaN(value));
			LuaNumber number = LuaDouble.valueOf(value);
			assertEquals("nan", number.toString(), "NaN formatting mismatch for bits 0x" + Long.toHexString(bits));
			assertEquals("nan", number.checkLuaString().toString());
		}

		assertEquals("inf", LuaDouble.valueOf(Double.POSITIVE_INFINITY).toString());
		assertEquals("inf", LuaDouble.valueOf(Double.POSITIVE_INFINITY).checkLuaString().toString());
		assertEquals("-inf", LuaDouble.valueOf(Double.NEGATIVE_INFINITY).toString());
		assertEquals("-inf", LuaDouble.valueOf(Double.NEGATIVE_INFINITY).checkLuaString().toString());
		assertEquals("nan", LuaDouble.NAN.toString());
		assertEquals("inf", LuaDouble.POSINF.toString());
		assertEquals("-inf", LuaDouble.NEGINF.toString());
	}
}
