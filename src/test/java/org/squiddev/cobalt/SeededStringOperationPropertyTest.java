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

import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic seeded property tests for {@code string.sub}, {@code string.byte}, and {@code string.rep}.
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class SeededStringOperationPropertyTest {
	private static final long SEED = 0x5EED57B1E5L;
	private static final int ITERATIONS = 500;

	private static int posRelative(int pos, int len) {
		if (pos >= 0) return pos;
		if (-pos > len) return 0;
		return len + pos + 1;
	}

	private static byte[] toBytes(LuaString string) {
		byte[] bytes = new byte[string.length()];
		for (int i = 0; i < bytes.length; i++) bytes[i] = string.byteAt(i);
		return bytes;
	}

	private static int randomPosition(Random random, int length) {
		return random.nextInt(2 * length + 9) - (length + 4);
	}

	@Test
	public void subMatchesJavaComputedSubstring() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED);

		for (int i = 0; i < ITERATIONS; i++) {
			try {
				LuaString string = SeededPropertySupport.randomBytesString(random, 0, 32);
				int length = string.length();
				byte[] bytes = toBytes(string);
				int start = randomPosition(random, length);
				int end = randomPosition(random, length);
				boolean omitEnd = random.nextBoolean();

				Varargs result = omitEnd
					? SeededPropertySupport.invokeString(state, "sub", string, ValueFactory.valueOf(start))
					: SeededPropertySupport.invokeString(state, "sub", string, ValueFactory.valueOf(start), ValueFactory.valueOf(end));

				int effectiveStart = posRelative(start, length);
				if (effectiveStart < 1) effectiveStart = 1;
				int effectiveEnd = posRelative(omitEnd ? -1 : end, length);
				if (effectiveEnd > length) effectiveEnd = length;
				byte[] expected = effectiveStart <= effectiveEnd
					? Arrays.copyOfRange(bytes, effectiveStart - 1, effectiveEnd)
					: new byte[0];

				assertEquals(1, result.count(), "sub must return one value at iteration " + i);
				assertArrayEquals(expected, toBytes(result.first().checkLuaString()),
					"sub mismatch at iteration " + i + " for start=" + start + ", end=" + end + ", omitEnd=" + omitEnd);
			} catch (AssertionError e) {
				throw e;
			} catch (Throwable unexpected) {
				throw new AssertionError(
					"sub iteration " + i + " threw unchecked " + unexpected.getClass().getName(), unexpected
				);
			}
		}
	}

	@Test
	public void byteMatchesJavaComputedByteValues() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED);

		for (int i = 0; i < ITERATIONS; i++) {
			try {
				LuaString string = SeededPropertySupport.randomBytesString(random, 0, 32);
				int length = string.length();
				byte[] bytes = toBytes(string);
				int start = randomPosition(random, length);
				int end = randomPosition(random, length);
				boolean omitEnd = random.nextBoolean();

				Varargs result = omitEnd
					? SeededPropertySupport.invokeString(state, "byte", string, ValueFactory.valueOf(start))
					: SeededPropertySupport.invokeString(state, "byte", string, ValueFactory.valueOf(start), ValueFactory.valueOf(end));

				int posi = posRelative(start, length);
				int pose = posRelative(omitEnd ? posi : end, length);
				if (posi <= 0) posi = 1;
				if (pose > length) pose = length;

				if (posi > pose) {
					assertEquals(0, result.count(), "byte must return no values for empty range at iteration " + i);
				} else {
					assertEquals(pose - posi + 1, result.count(), "byte count mismatch at iteration " + i);
					for (int k = posi; k <= pose; k++) {
						assertEquals(Byte.toUnsignedInt(bytes[k - 1]), result.arg(k - posi + 1).checkInteger(),
							"byte value mismatch at iteration " + i + " for position " + k);
					}
				}
			} catch (AssertionError e) {
				throw e;
			} catch (Throwable unexpected) {
				throw new AssertionError(
					"byte iteration " + i + " threw unchecked " + unexpected.getClass().getName(), unexpected
				);
			}
		}
	}

	@Test
	public void repMatchesJavaComputedConcatenation() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED);

		for (int i = 0; i < ITERATIONS; i++) {
			try {
				LuaString string = SeededPropertySupport.randomBytesString(random, 0, 8);
				int count = random.nextInt(7);
				LuaString sep = SeededPropertySupport.randomBytesString(random, 0, 3);
				boolean omitSep = random.nextBoolean();

				Varargs result = omitSep
					? SeededPropertySupport.invokeString(state, "rep", string, ValueFactory.valueOf(count))
					: SeededPropertySupport.invokeString(state, "rep", string, ValueFactory.valueOf(count), sep);

				byte[] stringBytes = toBytes(string);
				byte[] sepBytes = omitSep ? new byte[0] : toBytes(sep);
				byte[] expected = new byte[0];
				if (count > 0) {
					int totalLength = count * stringBytes.length + (count - 1) * sepBytes.length;
					expected = new byte[totalLength];
					int offset = 0;
					for (int copy = 0; copy < count; copy++) {
						System.arraycopy(stringBytes, 0, expected, offset, stringBytes.length);
						offset += stringBytes.length;
						if (copy < count - 1) {
							System.arraycopy(sepBytes, 0, expected, offset, sepBytes.length);
							offset += sepBytes.length;
						}
					}
				}

				assertEquals(1, result.count(), "rep must return one value at iteration " + i);
				assertArrayEquals(expected, toBytes(result.first().checkLuaString()),
					"rep mismatch at iteration " + i + " for count=" + count + ", omitSep=" + omitSep);
			} catch (AssertionError e) {
				throw e;
			} catch (Throwable unexpected) {
				throw new AssertionError(
					"rep iteration " + i + " threw unchecked " + unexpected.getClass().getName(), unexpected
				);
			}
		}
	}

	@Test
	public void repLargeCountsRaiseResultingStringTooLarge() throws Exception {
		LuaState state = SeededPropertySupport.standardState();

		LuaError hugeCount = assertThrows(LuaError.class, () -> SeededPropertySupport.invokeString(
			state, "rep", ValueFactory.valueOf("aa"), ValueFactory.valueOf(0x1.0p62)
		));
		assertTrue(hugeCount.getMessage().contains("resulting string too large"),
			"rep(\"aa\", 2^62) must report resulting string too large, got: " + hugeCount.getMessage());

		LuaError hugeSeparator = assertThrows(LuaError.class, () -> SeededPropertySupport.invokeString(
			state, "rep", ValueFactory.valueOf(""), ValueFactory.valueOf(0x1.0p62), ValueFactory.valueOf("aa")
		));
		assertTrue(hugeSeparator.getMessage().contains("resulting string too large"),
			"rep(\"\", 2^62, \"aa\") must report resulting string too large, got: " + hugeSeparator.getMessage());

		LuaError intOverflow = assertThrows(LuaError.class, () -> SeededPropertySupport.invokeString(
			state, "rep", ValueFactory.valueOf("aa"), ValueFactory.valueOf(1 << 30)
		));
		assertTrue(intOverflow.getMessage().contains("resulting string too large"),
			"rep(\"aa\", 1 << 30) must report resulting string too large, got: " + intOverflow.getMessage());
	}
}
