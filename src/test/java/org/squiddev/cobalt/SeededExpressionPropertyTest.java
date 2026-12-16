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
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Seeded generator for small valid Lua programs with Java-computed expected results.
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class SeededExpressionPropertyTest {
	private static final long SEED = 0x5EEDE7701L;
	private static final int PROGRAM_COUNT = 400;
	private static final String[] ARITHMETIC_OPERATORS = {"+", "-", "*"};
	private static final String[] COMPARISON_OPERATORS = {"<", "<=", ">", ">=", "==", "~="};

	private record NumericExpression(String source, double value) {
	}

	private record BooleanExpression(String source, boolean value) {
	}

	private record Binding(String name, double value) {
	}

	private static NumericExpression generateExpression(Random random, int depth, List<Binding> bindings) {
		boolean terminal = depth <= 0 || random.nextInt(4) == 0;
		if (terminal) {
			if (!bindings.isEmpty() && random.nextBoolean()) {
				Binding binding = bindings.get(random.nextInt(bindings.size()));
				return new NumericExpression(binding.name, binding.value);
			}
			double value = random.nextInt(9) - 4;
			return new NumericExpression(Integer.toString((int) value), value);
		}

		if (random.nextInt(5) == 0) {
			NumericExpression inner = generateExpression(random, depth - 1, bindings);
			return new NumericExpression("-(" + inner.source + ")", -inner.value);
		}

		NumericExpression left = generateExpression(random, depth - 1, bindings);
		NumericExpression right = generateExpression(random, depth - 1, bindings);
		String operator = ARITHMETIC_OPERATORS[random.nextInt(ARITHMETIC_OPERATORS.length)];
		double value = switch (operator) {
			case "+" -> left.value + right.value;
			case "-" -> left.value - right.value;
			case "*" -> left.value * right.value;
			default -> throw new AssertionError("unexpected operator " + operator);
		};
		return new NumericExpression("(" + left.source + " " + operator + " " + right.source + ")", value);
	}

	private static BooleanExpression generateBoolean(Random random, int depth, List<Binding> bindings) {
		boolean terminal = depth <= 0 || random.nextInt(3) == 0;
		if (terminal) {
			if (random.nextInt(5) == 0) {
				boolean value = random.nextBoolean();
				return new BooleanExpression(Boolean.toString(value), value);
			}
			NumericExpression left = generateExpression(random, 1, bindings);
			NumericExpression right = generateExpression(random, 1, bindings);
			String operator = COMPARISON_OPERATORS[random.nextInt(COMPARISON_OPERATORS.length)];
			boolean value = switch (operator) {
				case "<" -> left.value < right.value;
				case "<=" -> left.value <= right.value;
				case ">" -> left.value > right.value;
				case ">=" -> left.value >= right.value;
				case "==" -> left.value == right.value;
				case "~=" -> left.value != right.value;
				default -> throw new AssertionError("unexpected operator " + operator);
			};
			return new BooleanExpression("(" + left.source + " " + operator + " " + right.source + ")", value);
		}

		int kind = random.nextInt(3);
		if (kind == 0) {
			BooleanExpression inner = generateBoolean(random, depth - 1, bindings);
			return new BooleanExpression("(not " + inner.source + ")", !inner.value);
		}

		BooleanExpression left = generateBoolean(random, depth - 1, bindings);
		BooleanExpression right = generateBoolean(random, depth - 1, bindings);
		if (kind == 1) {
			return new BooleanExpression("(" + left.source + " and " + right.source + ")", left.value && right.value);
		}
		return new BooleanExpression("(" + left.source + " or " + right.source + ")", left.value || right.value);
	}

	private static void assertNumericEquals(double expected, double actual, String message) {
		// Lua numeric equality treats signed zeros as equal; integer fast paths may normalize its sign.
		if (expected == 0.0 && actual == 0.0) return;
		assertEquals(
			Double.doubleToRawLongBits(expected), Double.doubleToRawLongBits(actual), message
		);
	}

	@Test
	public void seededProgramsMatchJavaEvaluationAndAreDeterministic() throws Exception {
		Random random = new Random(SEED);
		LuaState state = new LuaState();
		CoreLibraries.standardGlobals(state);

		for (int program = 0; program < PROGRAM_COUNT; program++) {
			String source;
			double expectedValue;
			if (random.nextInt(4) == 0) {
				NumericExpression a = generateExpression(random, 1, List.of());
				NumericExpression b = generateExpression(random, 1, List.of());
				List<Binding> bindings = List.of(new Binding("a", a.value), new Binding("b", b.value));
				BooleanExpression condition = generateBoolean(random, 2, bindings);

				NumericExpression thenExpression;
				NumericExpression elseExpression;
				switch (random.nextInt(3)) {
					case 0 -> {
						thenExpression = new NumericExpression("(a + b)", a.value + b.value);
						elseExpression = new NumericExpression("(a - b)", a.value - b.value);
					}
					case 1 -> {
						thenExpression = new NumericExpression("(a * b)", a.value * b.value);
						elseExpression = new NumericExpression("(a + b)", a.value + b.value);
					}
					default -> {
						thenExpression = new NumericExpression("(a - b)", a.value - b.value);
						elseExpression = new NumericExpression("(a * b - 1)", a.value * b.value - 1);
					}
				}

				expectedValue = condition.value() ? thenExpression.value() : elseExpression.value();
				source = "local a = " + a.source() + "\n"
					+ "local b = " + b.source() + "\n"
					+ "if " + condition.source() + " then\n"
					+ "  return " + thenExpression.source() + "\n"
					+ "else\n"
					+ "  return " + elseExpression.source() + "\n"
					+ "end\n";
			} else {
				NumericExpression a = generateExpression(random, 2, List.of());
				NumericExpression b = generateExpression(random, 2, List.of());
				List<Binding> bindings = List.of(new Binding("a", a.value), new Binding("b", b.value));
				NumericExpression result = generateExpression(random, 1, bindings);
				expectedValue = result.value();
				source = "local a = " + a.source() + "\n"
					+ "local b = " + b.source() + "\n"
					+ "local c = " + result.source() + "\n"
					+ "return c\n";
			}

			String name = "=seeded-expression-" + program;
			LuaFunction function = LoadState.load(
				state,
				new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)),
				name,
				state.globals()
			);

			Varargs first = LuaThread.runMain(state, function);
			Varargs second = LuaThread.runMain(state, function);
			double firstValue = first.first().checkDouble();
			double secondValue = second.first().checkDouble();

			assertNumericEquals(expectedValue, firstValue, "program " + program + " did not match Java result " + expectedValue + ":\n" + source);
			assertEquals(
				Double.doubleToRawLongBits(firstValue), Double.doubleToRawLongBits(secondValue),
				"program " + program + " was not deterministic:\n" + source
			);
			assertTrue(source.length() < 1024, "generated program should stay small");
		}
	}
}
