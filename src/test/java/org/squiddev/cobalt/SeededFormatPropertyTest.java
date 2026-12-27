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

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic seeded fuzzing for {@code string.format} (issue #79).
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class SeededFormatPropertyTest {
	private static final long SEED = 0x5EEDF04AA7L;
	private static final int ITERATIONS = 900;

	private static final String[] CONVERSIONS = {"d", "i", "u", "o", "x", "X", "c", "f", "e", "E", "g", "G", "a", "A", "q", "s"};
	private static final String MALFORMED_ALPHABET = "%diouxXcfeEgGaAqs0123456789.-+ #$\\^";

	private static String generateFormat(Random random) {
		StringBuilder format = new StringBuilder();
		int specs = 1 + random.nextInt(4);
		for (int spec = 0; spec < specs; spec++) {
			int literals = random.nextInt(4);
			for (int i = 0; i < literals; i++) {
				char c = (char) ('a' + random.nextInt(26));
				format.append(c);
			}

			format.append('%');
			String flags = "-+ #0";
			for (int i = 0; i < flags.length(); i++) {
				if (random.nextInt(5) == 0) format.append(flags.charAt(i));
			}
			if (random.nextInt(3) == 0) format.append(random.nextInt(100));
			if (random.nextInt(3) == 0) {
				format.append('.');
				if (random.nextInt(2) == 0) format.append(random.nextInt(100));
			}
			format.append(CONVERSIONS[random.nextInt(CONVERSIONS.length)]);
		}
		return format.toString();
	}

	private static String generateMalformedFormat(Random random) {
		int length = random.nextInt(25);
		StringBuilder format = new StringBuilder(length);
		for (int i = 0; i < length; i++) {
			format.append(MALFORMED_ALPHABET.charAt(random.nextInt(MALFORMED_ALPHABET.length())));
		}
		return format.toString();
	}

	private static LuaValue[] randomArguments(Random random) {
		LuaValue[] args = new LuaValue[random.nextInt(8)];
		for (int i = 0; i < args.length; i++) args[i] = SeededPropertySupport.randomPrimitive(random);
		return args;
	}

	private static void exercise(LuaState state, String format, LuaValue[] args) {
		LuaValue[] callArgs = new LuaValue[args.length + 1];
		callArgs[0] = LuaString.valueOf(format);
		System.arraycopy(args, 0, callArgs, 1, args.length);

		Varargs result;
		try {
			result = SeededPropertySupport.invokeString(state, "format", callArgs);
		} catch (LuaError expected) {
			return;
		}

		assertTrue(format.length() < 1000, "generated format should stay bounded");
		assertTrue(result.first() instanceof LuaString, "successful string.format must return a string");
	}

	@Test
	public void randomFormatsOnlyRaiseLuaErrorsOrReturnStrings() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED);

		for (int i = 0; i < ITERATIONS; i++) {
			String format = (i & 1) == 0 ? generateFormat(random) : generateMalformedFormat(random);
			LuaValue[] args = randomArguments(random);
			try {
				exercise(state, format, args);
			} catch (Throwable unexpected) {
				throw new AssertionError(
					"string.format iteration " + i + " threw unchecked " + unexpected.getClass().getName()
						+ " for format " + escape(format),
					unexpected
				);
			}
		}
	}

	@Test
	public void generatedValidConversionsReturnStrings() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED ^ 0xFFFFL);
		int successes = 0;

		for (int i = 0; i < 300; i++) {
			String conversion = CONVERSIONS[random.nextInt(CONVERSIONS.length)];
			String format = "%" + conversion;
			LuaValue value = switch (conversion) {
				case "d", "i", "u", "o", "x", "X", "c" -> ValueFactory.valueOf(random.nextInt(201) - 100);
				case "f", "e", "E", "g", "G", "a", "A" -> ValueFactory.valueOf(Double.longBitsToDouble(random.nextLong()));
				case "q" -> SeededPropertySupport.randomPrimitive(random);
				default -> SeededPropertySupport.randomBytesString(random, 0, 32);
			};

			Varargs result;
			try {
				result = SeededPropertySupport.invokeString(state, "format", LuaString.valueOf(format), value);
			} catch (LuaError e) {
				continue;
			}
			assertInstanceOf(LuaString.class, result.first(), "format " + format);
			successes++;
		}

		assertTrue(successes > 250, "most generated valid conversions should succeed, got " + successes);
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
