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
import org.squiddev.cobalt.function.LuaFunction;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic seeded fuzzing for the UTF-8 library.
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class SeededUtf8PropertyTest {
	private static final long SEED = 0x5EED0F8L;
	private static final int ITERATIONS = 450;
	private static final int MAX_CODES_RESULTS = 128;

	private static int randomBound(Random random, int length) {
		return random.nextInt(length + 5) - 3;
	}

	@Test
	public void randomUtf8OperationsOnlyRaiseLuaErrors() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED);

		for (int i = 0; i < ITERATIONS; i++) {
			LuaString subject = SeededPropertySupport.randomBytesString(random, 0, 24);
			try {
				int length = subject.length();
				int from = randomBound(random, length);
				int to = randomBound(random, length);

				try {
					Varargs result = SeededPropertySupport.invokeLibrary(
						state, "utf8", "len", subject, ValueFactory.valueOf(from), ValueFactory.valueOf(to)
					);
					assertTrue(result.first().isNil() || result.first().isNumber(), "utf8.len result at iteration " + i);
				} catch (LuaError expected) {
					// Invalid bounds or malformed input may raise a Lua error.
				}

				try {
					SeededPropertySupport.invokeLibrary(
						state, "utf8", "codepoint", subject, ValueFactory.valueOf(from), ValueFactory.valueOf(to)
					);
				} catch (LuaError expected) {
					// Invalid bounds or malformed UTF-8 may raise a Lua error.
				}

				try {
					Varargs result = SeededPropertySupport.invokeLibrary(
						state, "utf8", "offset", subject, ValueFactory.valueOf(random.nextInt(11) - 5),
						ValueFactory.valueOf(random.nextInt(length + 5) - 3)
					);
					assertTrue(result.first().isNil() || result.first().isNumber(), "utf8.offset result at iteration " + i);
				} catch (LuaError expected) {
					// Out-of-range positions and continuation bytes may raise a Lua error.
				}

				try {
					Varargs codes = SeededPropertySupport.invokeLibrary(state, "utf8", "codes", subject);
					LuaValue iterator = codes.first();
					assertTrue(iterator instanceof LuaFunction, "utf8.codes must return an iterator");
					LuaValue control = ValueFactory.valueOf(0);
					for (int count = 0; count < MAX_CODES_RESULTS; count++) {
						Varargs next;
						try {
							next = SeededPropertySupport.invokeFunction(
								state, iterator, ValueFactory.varargsOf(subject, control)
							);
						} catch (LuaError expected) {
							break;
						}
						if (next.count() == 0 || next.first().isNil()) break;
						assertTrue(next.arg(1).isNumber(), "codes position at iteration " + i);
						assertTrue(next.arg(2).isNumber(), "codes codepoint at iteration " + i);
						control = next.arg(1);
					}
				} catch (LuaError expected) {
					// Invalid strings/iterators may raise a Lua error.
				}

				try {
					int count = random.nextInt(5);
					LuaValue[] args = new LuaValue[count];
					for (int a = 0; a < count; a++) {
						int value = random.nextInt(4) == 0
							? random.nextInt()
							: random.nextInt(0x110000);
						args[a] = ValueFactory.valueOf(value);
					}
					Varargs result = SeededPropertySupport.invokeLibrary(state, "utf8", "char", args);
					assertTrue(result.first().isString(), "utf8.char must return a string at iteration " + i);
				} catch (LuaError expected) {
					// Out-of-range code points may raise a Lua error.
				}
			} catch (Throwable unexpected) {
				throw new AssertionError(
					"utf8 iteration " + i + " threw unchecked " + unexpected.getClass().getName(), unexpected
				);
			}
		}
	}

	@Test
	public void generatedCodepointListsRoundTrip() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED ^ 0xFFFFL);

		for (int i = 0; i < 250; i++) {
			int count = random.nextInt(6);
			int[] expected = new int[count];
			LuaValue[] args = new LuaValue[count];
			for (int j = 0; j < count; j++) {
				int value = random.nextInt(0x110000);
				if (value >= 0xD800 && value <= 0xDFFF) value += 0x800;
				if (value > 0x10FFFF) value = 0x10FFFF;
				expected[j] = value;
				args[j] = ValueFactory.valueOf(value);
			}

			Varargs encoded = SeededPropertySupport.invokeLibrary(state, "utf8", "char", args);
			LuaString string = encoded.first().checkLuaString();
			Varargs decoded = SeededPropertySupport.invokeLibrary(
				state, "utf8", "codepoint", string, ValueFactory.valueOf(1), ValueFactory.valueOf(-1)
			);
			assertEquals(count, decoded.count(), "codepoint count at iteration " + i);
			for (int j = 0; j < count; j++) {
				assertEquals(expected[j], decoded.arg(j + 1).checkInteger(), "codepoint at iteration " + i);
			}
		}
	}
}
