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

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic seeded fuzzing for {@code string.pack}, {@code string.unpack}, and {@code string.packsize} (issue #79).
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class SeededStringPackPropertyTest {
	private static final long SEED = 0x5EED5AC4L;
	private static final int VALID_ITERATIONS = 400;
	private static final int MALFORMED_ITERATIONS = 400;
	private static final int[] ALIGNMENTS = {1, 2, 4, 8};
	private static final int[] SIZES = {1, 2, 4};
	private static final String[] MALFORMED_TOKENS = {
		"b", "B", "h", "H", "i1", "i4", "i8", "I1", "I4", "I8", "l", "L", "j", "J", "T", "f", "d", "n",
		"z", "x", "X", "c2", "c9", "c99", "s1", "s4", "!3", "!8", "<", ">", "=", " ", "v", "\0", "%", "~",
	};

	private record PackCase(String format, LuaValue[] args, int values) {
	}

	private static LuaValue randomNumericValue(Random random) {
		return switch (random.nextInt(4)) {
			case 0 -> ValueFactory.valueOf(random.nextInt(201) - 100);
			case 1 -> ValueFactory.valueOf(0);
			case 2 -> ValueFactory.valueOf(random.nextInt());
			default -> ValueFactory.valueOf((random.nextDouble() - 0.5) * 1e6);
		};
	}

	private static PackCase generateValidCase(Random random) {
		StringBuilder format = new StringBuilder();
		if (random.nextInt(3) == 0) format.append(switch (random.nextInt(3)) {
			case 0 -> '<';
			case 1 -> '>';
			default -> '=';
		});
		if (random.nextInt(5) == 0) format.append('!').append(ALIGNMENTS[random.nextInt(ALIGNMENTS.length)]);

		List<LuaValue> args = new ArrayList<>();
		int fields = 1 + random.nextInt(5);
		int values = 0;
		for (int field = 0; field < fields; field++) {
			int kind = random.nextInt(23);
			switch (kind) {
				case 0 -> {
					format.append('b');
					args.add(ValueFactory.valueOf(random.nextInt(201) - 100));
					values++;
				}
				case 1 -> {
					format.append('B');
					args.add(ValueFactory.valueOf(random.nextInt(201)));
					values++;
				}
				case 2 -> {
					format.append('h');
					args.add(ValueFactory.valueOf(random.nextInt(60001) - 30000));
					values++;
				}
				case 3 -> {
					format.append('H');
					args.add(ValueFactory.valueOf(random.nextInt(60001)));
					values++;
				}
				case 4 -> {
					int size = SIZES[random.nextInt(SIZES.length)];
					format.append('i').append(size);
					args.add(ValueFactory.valueOf(random.nextInt(201) - 100));
					values++;
				}
				case 5 -> {
					int size = SIZES[random.nextInt(SIZES.length)];
					format.append('I').append(size);
					args.add(ValueFactory.valueOf(random.nextInt(201)));
					values++;
				}
				case 6 -> {
					format.append('l');
					args.add(ValueFactory.valueOf(random.nextInt(201) - 100));
					values++;
				}
				case 7 -> {
					format.append('L');
					args.add(ValueFactory.valueOf(random.nextInt(201)));
					values++;
				}
				case 8 -> {
					format.append('j');
					args.add(ValueFactory.valueOf(random.nextInt(201) - 100));
					values++;
				}
				case 9 -> {
					format.append('J');
					args.add(ValueFactory.valueOf(random.nextInt(201)));
					values++;
				}
				case 10 -> {
					format.append('T');
					args.add(ValueFactory.valueOf(random.nextInt(201)));
					values++;
				}
				case 11 -> {
					format.append('f');
					args.add(ValueFactory.valueOf(random.nextGaussian() * 100));
					values++;
				}
				case 12 -> {
					format.append('d');
					args.add(ValueFactory.valueOf(Double.longBitsToDouble(random.nextLong())));
					values++;
				}
				case 13 -> {
					format.append('n');
					args.add(ValueFactory.valueOf(Double.longBitsToDouble(random.nextLong())));
					values++;
				}
				case 14 -> {
					int size = random.nextInt(9);
					format.append('c').append(size);
					args.add(SeededPropertySupport.randomBytesString(random, 0, size));
					values++;
				}
				case 15 -> {
					int size = SIZES[random.nextInt(SIZES.length)];
					format.append('s').append(size);
					args.add(SeededPropertySupport.randomAsciiString(random, 0, 200));
					values++;
				}
				case 16 -> {
					format.append('z');
					LuaString value = SeededPropertySupport.randomAsciiString(random, 0, 12);
					// Avoid the terminator inside z strings; use printable bytes only.
					byte[] bytes = new byte[value.length()];
					for (int i = 0; i < bytes.length; i++) bytes[i] = value.byteAt(i) == 0 ? (byte) 'a' : value.byteAt(i);
					args.add(LuaString.valueOf(bytes));
					values++;
				}
				case 17 -> format.append('x');
				case 18 -> {
					int size = SIZES[random.nextInt(SIZES.length)];
					format.append("i").append(size);
					args.add(ValueFactory.valueOf(random.nextInt(21) - 10));
					values++;
				}
				case 19 -> {
					int size = SIZES[random.nextInt(SIZES.length)];
					format.append("I").append(size);
					args.add(ValueFactory.valueOf(random.nextInt(21)));
					values++;
				}
				case 20 -> {
					int size = random.nextInt(9);
					format.append('c').append(size);
					args.add(SeededPropertySupport.randomBytesString(random, 0, size));
					values++;
				}
				case 21 -> {
					format.append("s1");
					args.add(SeededPropertySupport.randomAsciiString(random, 0, 200));
					values++;
				}
				default -> {
					format.append('X').append("i4");
					// X consumes the next option for alignment and produces no value.
				}
			}
		}
		return new PackCase(format.toString(), args.toArray(new LuaValue[0]), values);
	}

	private static String generateMalformedFormat(Random random) {
		StringBuilder format = new StringBuilder();
		String prefix = random.nextInt(3) == 0 ? (random.nextBoolean() ? "<" : ">") : "";
		format.append(prefix);
		int tokens = random.nextInt(6);
		for (int i = 0; i < tokens; i++) {
			format.append(MALFORMED_TOKENS[random.nextInt(MALFORMED_TOKENS.length)]);
		}
		return format.toString();
	}

	@Test
	public void generatedValidPackFormatsRoundTripAndSizesMatch() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED);

		for (int i = 0; i < VALID_ITERATIONS; i++) {
			PackCase packCase = generateValidCase(random);
			String format = packCase.format();
			LuaValue[] packArgs = new LuaValue[packCase.args.length + 1];
			packArgs[0] = LuaString.valueOf(format);
			System.arraycopy(packCase.args, 0, packArgs, 1, packCase.args.length);

			try {
				Varargs packedResult = SeededPropertySupport.invokeString(state, "pack", packArgs);
				assertTrue(packedResult.first().isString(), "pack must return string at iteration " + i);
				LuaString packed = packedResult.first().checkLuaString();

				boolean variableLength = format.indexOf('s') >= 0 || format.indexOf('z') >= 0;
				if (!variableLength) {
					Varargs sizeResult = SeededPropertySupport.invokeString(state, "packsize", LuaString.valueOf(format));
					assertEquals(packed.length(), sizeResult.first().checkInteger(), "packsize mismatch for " + format);
				}

				Varargs unpacked = SeededPropertySupport.invokeString(state, "unpack", LuaString.valueOf(format), packed);
				assertTrue(unpacked.count() >= 1, "unpack must return position at iteration " + i);
				assertEquals(packed.length() + 1, unpacked.arg(unpacked.count()).checkInteger(), "unpack position for " + format);
			} catch (Throwable unexpected) {
				throw new AssertionError(
					"pack iteration " + i + " threw unchecked " + unexpected.getClass().getName() + " for format " + format,
					unexpected
				);
			}
		}
	}

	@Test
	public void malformedFormatsOnlyRaiseLuaErrors() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED ^ 0xFFFFL);

		for (int i = 0; i < MALFORMED_ITERATIONS; i++) {
			String format = generateMalformedFormat(random);
			List<LuaValue> args = new ArrayList<>();
			args.add(LuaString.valueOf(format));
			int argCount = random.nextInt(5);
			for (int a = 0; a < argCount; a++) args.add(SeededPropertySupport.randomPrimitive(random));

			LuaString data = SeededPropertySupport.randomBytesString(random, 0, 12);
			try {
				SeededPropertySupport.invokeString(state, "pack", args.toArray(new LuaValue[0]));
				SeededPropertySupport.invokeString(state, "unpack", LuaString.valueOf(format), data);
				SeededPropertySupport.invokeString(state, "packsize", LuaString.valueOf(format));
			} catch (LuaError expected) {
				// Invalid formats are expected to raise Lua errors.
			} catch (Throwable unexpected) {
				throw new AssertionError(
					"malformed pack iteration " + i + " threw unchecked " + unexpected.getClass().getName()
						+ " for format " + format,
					unexpected
				);
			}
		}
	}
}
