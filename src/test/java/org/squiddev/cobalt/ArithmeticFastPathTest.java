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

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.lib.system.SystemLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.squiddev.cobalt.ValueFactory.valueOf;

public class ArithmeticFastPathTest {
	private final LuaState state = new LuaState();

	private static void assertInteger(LuaValue value, int expected) {
		assertEquals(expected, assertInstanceOf(LuaInteger.class, value).intValue());
	}

	private static void assertDouble(LuaValue value, double expected) {
		assertEquals(expected, assertInstanceOf(LuaDouble.class, value).doubleValue(), 0.0);
	}

	private static LuaValue add(LuaState state, LuaValue left, LuaValue right) throws LuaError, UnwindThrowable {
		return OperationHelper.add(state, left, right);
	}

	private static LuaValue sub(LuaState state, LuaValue left, LuaValue right) throws LuaError, UnwindThrowable {
		return OperationHelper.sub(state, left, right);
	}

	@Test
	public void integerAddAndSubStayInIntegerFastPath() throws Throwable {
		assertInteger(add(state, valueOf(1), valueOf(2)), 3);
		assertInteger(sub(state, valueOf(1), valueOf(2)), -1);
		assertInteger(add(state, valueOf(Integer.MAX_VALUE), valueOf(0)), Integer.MAX_VALUE);
		assertInteger(add(state, valueOf(Integer.MAX_VALUE), valueOf(-1)), Integer.MAX_VALUE - 1);
		assertInteger(add(state, valueOf(Integer.MIN_VALUE), valueOf(0)), Integer.MIN_VALUE);
		assertInteger(add(state, valueOf(Integer.MIN_VALUE), valueOf(1)), Integer.MIN_VALUE + 1);
		assertInteger(sub(state, valueOf(Integer.MAX_VALUE), valueOf(Integer.MAX_VALUE)), 0);
		assertInteger(sub(state, valueOf(Integer.MIN_VALUE), valueOf(Integer.MIN_VALUE)), 0);
		assertInteger(sub(state, valueOf(Integer.MIN_VALUE), valueOf(-1)), Integer.MIN_VALUE + 1);
		assertInteger(add(state, valueOf(1000), valueOf(100)), 1100);
	}

	@Test
	public void integerOverflowFallsBackToDouble() throws Throwable {
		assertDouble(add(state, valueOf(Integer.MAX_VALUE), valueOf(1)), 2147483648.0);
		assertDouble(add(state, valueOf(Integer.MAX_VALUE), valueOf(Integer.MAX_VALUE)), 4294967294.0);
		assertDouble(add(state, valueOf(Integer.MIN_VALUE), valueOf(-1)), -2147483649.0);
		assertDouble(add(state, valueOf(Integer.MIN_VALUE), valueOf(Integer.MIN_VALUE)), -4294967296.0);
		assertDouble(sub(state, valueOf(Integer.MAX_VALUE), valueOf(Integer.MIN_VALUE)), 4294967295.0);
		assertDouble(sub(state, valueOf(Integer.MIN_VALUE), valueOf(Integer.MAX_VALUE)), -4294967295.0);
		assertDouble(sub(state, valueOf(Integer.MAX_VALUE), valueOf(-1)), 2147483648.0);
		assertDouble(sub(state, valueOf(Integer.MIN_VALUE), valueOf(1)), -2147483649.0);
	}

	@Test
	public void mixedIntegerAndDoubleOperands() throws Throwable {
		assertDouble(add(state, valueOf(1), valueOf(0.5)), 1.5);
		assertDouble(add(state, valueOf(0.5), valueOf(1)), 1.5);
		assertDouble(sub(state, valueOf(1), valueOf(0.5)), 0.5);
		assertDouble(sub(state, valueOf(0.5), valueOf(1)), -0.5);
		assertInteger(add(state, valueOf(1), valueOf(-1.0)), 0);
		assertDouble(add(state, valueOf(Integer.MAX_VALUE), valueOf(1.5)), (double) Integer.MAX_VALUE + 1.5);
		assertDouble(add(state, valueOf(2147483648.0), valueOf(0)), 2147483648.0);
	}

	@Test
	public void numericStringCoercionStillUsesDoublePath() throws Throwable {
		assertInteger(add(state, valueOf("1"), valueOf("2")), 3);
		assertInteger(sub(state, valueOf("5"), valueOf("2")), 3);
		assertInteger(add(state, valueOf("1.5"), valueOf("2.5")), 4);
		assertInteger(add(state, valueOf("2"), valueOf(3)), 5);
		assertDouble(add(state, valueOf("2147483647"), valueOf("1")), 2147483648.0);
		assertThrows(LuaError.class, () -> add(state, valueOf("abc"), valueOf(1)));
	}

	@Test
	public void negativeZeroNanAndInfinityUnaffected() throws Throwable {
		LuaValue negativeZero = valueOf(-0.0);
		assertInstanceOf(LuaDouble.class, negativeZero);

		LuaValue sumNegativeZero = add(state, negativeZero, negativeZero);
		assertInstanceOf(LuaDouble.class, sumNegativeZero);
		assertEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(sumNegativeZero.toDouble()));

		LuaValue diffNegativeZero = sub(state, negativeZero, valueOf(0.0));
		assertInstanceOf(LuaDouble.class, diffNegativeZero);
		assertEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(diffNegativeZero.toDouble()));

		assertInteger(add(state, valueOf(0.0), negativeZero), 0);
		assertInteger(sub(state, valueOf(0.0), valueOf(0.0)), 0);

		LuaValue positiveInfinity = LuaDouble.POSINF;
		LuaValue negativeInfinity = LuaDouble.NEGINF;
		LuaValue nan = LuaDouble.NAN;

		assertDouble(add(state, positiveInfinity, valueOf(1)), Double.POSITIVE_INFINITY);
		assertDouble(add(state, valueOf(1), negativeInfinity), Double.NEGATIVE_INFINITY);
		assertDouble(add(state, positiveInfinity, negativeInfinity), Double.NaN);
		assertDouble(sub(state, positiveInfinity, positiveInfinity), Double.NaN);
		assertDouble(sub(state, positiveInfinity, valueOf(1)), Double.POSITIVE_INFINITY);
		assertDouble(sub(state, nan, valueOf(1)), Double.NaN);
		assertDouble(sub(state, valueOf(1), nan), Double.NaN);
	}

	@Test
	public void integerCacheBoundariesAndValueOfConsistency() {
		assertSame(LuaInteger.valueOf(-1024), LuaInteger.valueOf(-1024));
		assertSame(LuaInteger.valueOf(1023), LuaInteger.valueOf(1023));
		assertNotSame(LuaInteger.valueOf(-1025), LuaInteger.valueOf(-1025));
		assertNotSame(LuaInteger.valueOf(1024), LuaInteger.valueOf(1024));

		for (int i = -1100; i <= 1100; i++) {
			LuaInteger fromInt = LuaInteger.valueOf(i);
			LuaNumber fromLong = LuaInteger.valueOf((long) i);
			assertEquals(fromInt, fromLong);
			assertInstanceOf(LuaInteger.class, fromLong);
			if (i >= -1024 && i <= 1023) assertSame(fromInt, fromLong);
		}

		LuaNumber justAbove = LuaInteger.valueOf(2147483648L);
		assertDouble(justAbove, 2147483648.0);
		assertDouble(LuaInteger.valueOf(-2147483649L), -2147483649.0);
		assertDouble(LuaInteger.valueOf(4294967296L), 4294967296.0);
		assertDouble(LuaInteger.valueOf(Long.MAX_VALUE), (double) Long.MAX_VALUE);
	}

	private static Varargs run(String script) throws Exception {
		LuaState state = new LuaState();
		try {
			SystemLibraries.standardGlobals(state);
			var function = LoadState.load(
				state,
				new ByteArrayInputStream(script.getBytes(StandardCharsets.UTF_8)),
				valueOf("=arithmetic"),
				state.globals()
			);
			return LuaThread.runMain(state, function);
		} finally {
			SystemLibraries.closeFiles(state);
		}
	}

	@Test
	public void metamethodYieldAndFallback() throws Exception {
		Varargs result = run("""
			local mt = {
				__add = function(a, b)
					coroutine.yield("add")
					return a.v + b
				end,
				__sub = function(a, b)
					coroutine.yield("sub")
					return a.v - b
				end,
			}
			local a = setmetatable({ v = 40 }, mt)
			local co = coroutine.create(function()
				return a + 2, a - 2
			end)
			local ok1, tag1 = coroutine.resume(co)
			local ok2, tag2 = coroutine.resume(co)
			local ok3, addResult, subResult = coroutine.resume(co)
			return tostring(ok1) .. "," .. tostring(tag1),
				tostring(ok2) .. "," .. tostring(tag2),
				tostring(ok3) .. "," .. tostring(addResult) .. "," .. tostring(subResult)
			""");
		assertEquals("true,add", result.arg(1).checkString());
		assertEquals("true,sub", result.arg(2).checkString());
		assertEquals("true,42,38", result.arg(3).checkString());
	}
}
