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
import org.squiddev.cobalt.function.LuaFunction;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic seeded fuzzing for table insert/remove/move/sort/concat operations.
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class SeededTablePropertyTest {
	private static final long SEED = 0x5EED7AB1EL;
	private static final int ITERATIONS = 600;

	private interface LuaCall {
		void run() throws LuaError;
	}

	private static void ignoreLuaError(LuaCall call) {
		try {
			call.run();
		} catch (LuaError expected) {
			// Invalid positions, ranges, or values are expected fuzz outcomes.
		}
	}

	private static LuaValue randomValue(Random random) {
		return switch (random.nextInt(5)) {
			case 0 -> ValueFactory.valueOf(random.nextInt(21) - 10);
			case 1 -> ValueFactory.valueOf((random.nextInt(201) - 100) / 4.0);
			case 2 -> ValueFactory.valueOf("s" + random.nextInt(6));
			case 3 -> ValueFactory.valueOf(random.nextBoolean());
			default -> SeededPropertySupport.randomBytesString(random, 0, 4);
		};
	}

	private static LuaTable randomTable(Random random) {
		int length = random.nextInt(9);
		LuaTable table = new LuaTable(length, 0);
		for (int i = 1; i <= length; i++) table.rawset(i, randomValue(random));
		return table;
	}

	private static LuaTable randomStringTable(Random random) {
		int length = random.nextInt(9);
		LuaTable table = new LuaTable(length, 0);
		for (int i = 1; i <= length; i++) {
			table.rawset(i, random.nextBoolean() ? ValueFactory.valueOf("s" + random.nextInt(6)) : ValueFactory.valueOf(random.nextInt(21) - 10));
		}
		return table;
	}

	private static int randomPosition(Random random, int length) {
		return random.nextInt(length + 7) - 3;
	}

	@Test
	public void randomTableOperationsOnlyRaiseLuaErrors() throws Exception {
		LuaState state = SeededPropertySupport.standardState();
		Random random = new Random(SEED);
		LuaFunction lessThan = LoadState.load(
			state,
			new ByteArrayInputStream("return function(a, b) return a < b end".getBytes(StandardCharsets.UTF_8)),
			"=seeded-table-comparator",
			state.globals()
		).first() instanceof LuaFunction function ? function : null;
		assertTrue(lessThan != null);

		for (int i = 0; i < ITERATIONS; i++) {
			int iteration = i;
			try {
				LuaTable table = randomTable(random);
				int length = table.length();

				ignoreLuaError(() -> SeededPropertySupport.invokeLibrary(
					state, "table", "insert", table, ValueFactory.valueOf(randomPosition(random, length)), randomValue(random)
				));
				ignoreLuaError(() -> SeededPropertySupport.invokeLibrary(
					state, "table", "insert", table, randomValue(random)
				));
				ignoreLuaError(() -> SeededPropertySupport.invokeLibrary(
					state, "table", "remove", table, ValueFactory.valueOf(randomPosition(random, length))
				));
				ignoreLuaError(() -> SeededPropertySupport.invokeLibrary(state, "table", "remove", table));

				LuaTable source = randomTable(random);
				int sourceLength = source.length();
				int from = randomPosition(random, sourceLength);
				int end = from - 1 + random.nextInt(6);
				int to = randomPosition(random, sourceLength);
				LuaTable destination = randomTable(random);
				ignoreLuaError(() -> {
					Varargs result = SeededPropertySupport.invokeLibrary(
						state, "table", "move", source, ValueFactory.valueOf(from), ValueFactory.valueOf(end),
						ValueFactory.valueOf(to), destination
					);
					assertTrue(result.first() instanceof LuaTable, "table.move must return destination at iteration " + iteration);
				});
				ignoreLuaError(() -> SeededPropertySupport.invokeLibrary(
					state, "table", "move", source, ValueFactory.valueOf(from), ValueFactory.valueOf(end),
					ValueFactory.valueOf(to)
				));

				LuaTable sortable = randomTable(random);
				ignoreLuaError(() -> SeededPropertySupport.invokeLibrary(state, "table", "sort", sortable));
				LuaTable numeric = new LuaTable(0, 0);
				int numericLength = random.nextInt(9);
				for (int j = 1; j <= numericLength; j++) numeric.rawset(j, ValueFactory.valueOf(random.nextInt(21) - 10));
				ignoreLuaError(() -> SeededPropertySupport.invokeLibrary(state, "table", "sort", numeric, lessThan));

				LuaTable strings = randomStringTable(random);
				LuaString sep = SeededPropertySupport.randomAsciiString(random, 0, 3);
				int start = randomPosition(random, strings.length());
				int finish = randomPosition(random, strings.length());
				ignoreLuaError(() -> SeededPropertySupport.invokeLibrary(
					state, "table", "concat", strings, sep, ValueFactory.valueOf(start), ValueFactory.valueOf(finish)
				));
			} catch (Throwable unexpected) {
				throw new AssertionError(
					"table iteration " + i + " threw unchecked " + unexpected.getClass().getName(), unexpected
				);
			}
		}
	}
}
