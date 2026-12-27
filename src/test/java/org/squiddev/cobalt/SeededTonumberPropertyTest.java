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

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic seeded fuzzing for {@code tonumber} and non-decimal base parsing.
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class SeededTonumberPropertyTest {
	private static final long SEED = 0x5EED70B3A5EL;
	private static final int VALID_ITERATIONS = 600;
	private static final int INVALID_ITERATIONS = 600;
	private static final char[] WHITESPACE = {' ', '\t', '\n', '\u000B', '\f', '\r'};
	private static final String DIGITS = "0123456789abcdefghijklmnopqrstuvwxyz";

	private static String randomWhitespace(Random random) {
		StringBuilder builder = new StringBuilder();
		int count = random.nextInt(3);
		for (int i = 0; i < count; i++) builder.append(WHITESPACE[random.nextInt(WHITESPACE.length)]);
		return builder.toString();
	}

	@Test
	public void generatedValidBaseNumbersMatchExpectedValues() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED);

		for (int i = 0; i < VALID_ITERATIONS; i++) {
			int base = 2 + random.nextInt(35);
			int count = 1 + random.nextInt(8);
			long value = 0;
			StringBuilder digits = new StringBuilder(count);
			for (int j = 0; j < count; j++) {
				int digit = random.nextInt(base);
				value = value * base + digit;
				char c = DIGITS.charAt(digit);
				if (digit >= 10 && random.nextBoolean()) c = Character.toUpperCase(c);
				digits.append(c);
			}

			boolean negative = random.nextBoolean();
			StringBuilder text = new StringBuilder();
			text.append(randomWhitespace(random));
			if (negative) text.append('-');
			else if (random.nextInt(4) == 0) text.append('+');
			text.append(digits);
			text.append(randomWhitespace(random));

			Varargs result = SeededPropertySupport.invokeGlobal(
				state, "tonumber", LuaString.valueOf(text.toString()), ValueFactory.valueOf(base)
			);
			assertTrue(!result.first().isNil(), "tonumber rejected valid base " + base + " input " + text);
			double expected = (double) value * (negative ? -1.0 : 1.0);
			assertEquals(
				Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(result.first().toDouble()),
				"tonumber mismatch for base " + base + " input " + text
			);
		}
	}

	@Test
	public void randomBaseInputsOnlyReturnNumbersOrNilOrLuaErrors() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED ^ 0xFFFFL);
		String alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ+-. \t\n\u0000";

		for (int i = 0; i < INVALID_ITERATIONS; i++) {
			int length = random.nextInt(20);
			StringBuilder builder = new StringBuilder(length);
			for (int j = 0; j < length; j++) builder.append(alphabet.charAt(random.nextInt(alphabet.length())));
			int base = random.nextInt(43) - 3;

			try {
				Varargs result = SeededPropertySupport.invokeGlobal(
					state, "tonumber", LuaString.valueOf(builder.toString()), ValueFactory.valueOf(base)
				);
				assertTrue(result.first().isNil() || result.first().isNumber(), "tonumber result type at iteration " + i);
			} catch (LuaError expected) {
				// Bases outside 2..36 are expected to raise a Lua error.
				assertTrue(base < 2 || base > 36, "unexpected LuaError for valid base " + base);
			} catch (Throwable unexpected) {
				throw new AssertionError(
					"tonumber iteration " + i + " threw unchecked " + unexpected.getClass().getName(), unexpected
				);
			}
		}
	}
}
