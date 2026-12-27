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

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic seeded fuzzing for Lua pattern matching and substitution (issue #79).
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class SeededPatternPropertyTest {
	private static final long SEED = 0x5EEDBA77E2L;
	private static final int ITERATIONS = 350;
	private static final int MAX_GMATCH_RESULTS = 128;

	private static final String[] PATTERN_PIECES = {
		".", "%a", "%d", "%s", "%w", "%x", "%p", "%z", "%A", "%D", "%S", "%W", "%l", "%u", "%c", "%g",
		"[abc]", "[^a]", "[a-z]", "[%a_]", "%b()", "%f[%a]", "(", ")", "()", "^", "$", "*", "+", "-", "?",
		"%%", "%", "[", "]", "[^", "%1", "%0", "%b(", "a", "b", "0", " ", "\0",
	};
	private static final String[] REPLACEMENT_PIECES = {"%0", "%1", "%2", "%%", "%", "%a", "x", "abc", "\\", "\0"};

	private static LuaString generateSubject(Random random) {
		return SeededPropertySupport.randomAsciiString(random, 0, 18);
	}

	private static LuaString generatePattern(Random random) {
		StringBuilder pattern = new StringBuilder();
		int pieces = 1 + random.nextInt(8);
		for (int i = 0; i < pieces; i++) pattern.append(PATTERN_PIECES[random.nextInt(PATTERN_PIECES.length)]);
		return LuaString.valueOf(pattern.toString());
	}

	private static LuaString generateReplacement(Random random) {
		StringBuilder replacement = new StringBuilder();
		int pieces = random.nextInt(5);
		for (int i = 0; i < pieces; i++) {
			replacement.append(REPLACEMENT_PIECES[random.nextInt(REPLACEMENT_PIECES.length)]);
		}
		return LuaString.valueOf(replacement.toString());
	}

	private static void checkFindAndMatch(LuaState state, LuaString subject, LuaString pattern, int iteration) throws LuaError {
		Varargs find = SeededPropertySupport.invokeString(state, "find", subject, pattern);
		if (!find.first().isNil()) {
			assertTrue(find.first().isNumber(), "find position must be numeric at iteration " + iteration);
			assertTrue(find.arg(2).isNumber(), "find end must be numeric at iteration " + iteration);
		}

		SeededPropertySupport.invokeString(state, "match", subject, pattern);
	}

	private static void checkGsub(LuaState state, LuaString subject, LuaString pattern, LuaString replacement, int iteration) throws LuaError {
		Varargs result = SeededPropertySupport.invokeString(state, "gsub", subject, pattern, replacement);

		assertTrue(result.first().isString(), "gsub result must be a string at iteration " + iteration);
		assertTrue(result.arg(2).isNumber(), "gsub count must be numeric at iteration " + iteration);
		assertTrue(result.first().checkLuaString().length() < 4096, "gsub output should stay bounded at iteration " + iteration);
	}

	private static void checkGmatch(LuaState state, LuaString subject, LuaString pattern, int iteration) throws LuaError {
		Varargs iteratorResult = SeededPropertySupport.invokeString(state, "gmatch", subject, pattern);
		LuaValue iterator = iteratorResult.first();
		assertTrue(iterator instanceof LuaFunction, "gmatch must return an iterator at iteration " + iteration);

		for (int count = 0; count < MAX_GMATCH_RESULTS; count++) {
			Varargs next;
			try {
				next = SeededPropertySupport.invokeFunction(state, iterator, Constants.NONE);
			} catch (LuaError expected) {
				return;
			}
			if (next.first().isNil()) return;
		}
		throw new AssertionError("gmatch did not terminate within " + MAX_GMATCH_RESULTS + " results at iteration " + iteration);
	}

	@Test
	public void randomPatternsOnlyRaiseLuaErrorsOrReturnValues() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED);

		for (int i = 0; i < ITERATIONS; i++) {
			LuaString subject = generateSubject(random);
			LuaString pattern = generatePattern(random);
			LuaString replacement = random.nextInt(4) == 0
				? SeededPropertySupport.randomBytesString(random, 0, 8)
				: generateReplacement(random);

			try {
				checkFindAndMatch(state, subject, pattern, i);
				checkGsub(state, subject, pattern, replacement, i);
				checkGmatch(state, subject, pattern, i);
			} catch (LuaError expected) {
				// Invalid patterns and replacement errors are expected fuzz outcomes.
			} catch (Throwable unexpected) {
				throw new AssertionError(
					"pattern iteration " + i + " threw unchecked " + unexpected.getClass().getName()
						+ " for pattern " + escape(pattern.toString()),
					unexpected
				);
			}
		}
	}

	private static String escape(String value) {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (c >= 32 && c < 127) out.append(c);
			else out.append(String.format("\\x%02x", (int) c & 0xFF));
		}
		return out.toString();
	}
}
