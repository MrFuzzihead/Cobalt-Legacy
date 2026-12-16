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
import static org.squiddev.cobalt.ValueFactory.valueOf;

public class ForLoopTest {
	private static Varargs run(String script, boolean debug) throws Exception {
		LuaState state = new LuaState();
		try {
			if (debug) {
				SystemLibraries.debugGlobals(state);
			} else {
				SystemLibraries.standardGlobals(state);
			}
			var function = LoadState.load(
				state,
				new ByteArrayInputStream(script.getBytes(StandardCharsets.UTF_8)),
				valueOf("=forloop"),
				state.globals()
			);
			return LuaThread.runMain(state, function);
		} finally {
			SystemLibraries.closeFiles(state);
		}
	}

	private static Varargs run(String script) throws Exception {
		return run(script, false);
	}

	private static LuaTable table(Varargs result, int index) {
		return assertInstanceOf(LuaTable.class, result.arg(index));
	}

	private static void assertIntegerValues(LuaTable table, int... expected) {
		assertEquals(expected.length, table.length());
		for (int i = 0; i < expected.length; i++) {
			LuaValue value = table.rawget(i + 1);
			LuaInteger integer = assertInstanceOf(LuaInteger.class, value);
			assertEquals(expected[i], integer.intValue());
		}
	}

	@Test
	public void integerLoopValuesAndTypes() throws Exception {
		Varargs result = run("""
			local out = {}
			for i = -2, 2 do out[#out + 1] = i end
			for i = 5, 1, -2 do out[#out + 1] = i end
			return out
			""");
		assertIntegerValues(table(result, 1), -2, -1, 0, 1, 2, 5, 3, 1);
	}

	@Test
	public void loopsCrossingCacheBoundaries() throws Exception {
		Varargs result = run("""
			local out = {}
			for i = 1020, 1030 do out[#out + 1] = i end
			for i = -1030, -1020 do out[#out + 1] = i end
			return out
			""");
		assertIntegerValues(table(result, 1),
			1020, 1021, 1022, 1023, 1024, 1025, 1026, 1027, 1028, 1029, 1030,
			-1030, -1029, -1028, -1027, -1026, -1025, -1024, -1023, -1022, -1021, -1020
		);
	}

	@Test
	public void largeIntegerStarts() throws Exception {
		Varargs result = run("""
			local out = {}
			for i = 2000000000, 2000000005 do out[#out + 1] = i end
			for i = -2000000000, -2000000005, -1 do out[#out + 1] = i end
			return out
			""");
		assertIntegerValues(table(result, 1),
			2000000000, 2000000001, 2000000002, 2000000003, 2000000004, 2000000005,
			-2000000000, -2000000001, -2000000002, -2000000003, -2000000004, -2000000005
		);
	}

	@Test
	public void fractionalStepsUseDoublePath() throws Exception {
		Varargs result = run("""
			local values = {}
			for i = 1, 2, 0.5 do values[#values + 1] = i end
			for i = 2, 1, -0.5 do values[#values + 1] = i end
			return values
			""");
		LuaTable values = table(result, 1);
		assertEquals(6, values.length());
		assertEquals(1, assertInstanceOf(LuaInteger.class, values.rawget(1)).intValue());
		assertEquals(1.5, assertInstanceOf(LuaDouble.class, values.rawget(2)).doubleValue());
		assertEquals(2, assertInstanceOf(LuaInteger.class, values.rawget(3)).intValue());
		assertEquals(2, assertInstanceOf(LuaInteger.class, values.rawget(4)).intValue());
		assertEquals(1.5, assertInstanceOf(LuaDouble.class, values.rawget(5)).doubleValue());
		assertEquals(1, assertInstanceOf(LuaInteger.class, values.rawget(6)).intValue());
	}

	@Test
	public void zeroStepPreservesExistingSemantics() throws Exception {
		Varargs result = run("""
			local notEntered = 0
			for i = 1, 3, 0 do notEntered = notEntered + 1 end
			local entered = 0
			for i = 1, 0, 0 do
				entered = entered + 1
				if entered == 3 then break end
			end
			return notEntered, entered
			""");
		assertEquals(0, result.arg(1).toInteger());
		assertEquals(3, result.arg(2).toInteger());
	}

	@Test
	public void nanAndInfinityStepsAndLimits() throws Exception {
		Varargs result = run("""
			local nanLimit = 0
			for i = 1, 0 / 0 do nanLimit = nanLimit + 1 end
			local nanStep = 0
			for i = 1, 10, 0 / 0 do nanStep = nanStep + 1 end
			local nanStart = 0
			for i = 0 / 0, 10 do nanStart = nanStart + 1 end
			local negativeInfLimit = 0
			for i = 1, -1 / 0 do negativeInfLimit = negativeInfLimit + 1 end
			local infiniteStep = 0
			for i = 1, 10, 1 / 0 do infiniteStep = infiniteStep + 1 end
			local infiniteLimit = 0
			for i = 1, 1 / 0 do
				infiniteLimit = infiniteLimit + 1
				if infiniteLimit == 4 then break end
			end
			local negativeInfinityLimitDescending = 0
			for i = 1, -1 / 0, -1 do
				negativeInfinityLimitDescending = negativeInfinityLimitDescending + 1
				if negativeInfinityLimitDescending == 3 then break end
			end
			return nanLimit, nanStep, nanStart, negativeInfLimit, infiniteStep, infiniteLimit, negativeInfinityLimitDescending
			""");
		assertEquals(0, result.arg(1).toInteger());
		assertEquals(0, result.arg(2).toInteger());
		assertEquals(0, result.arg(3).toInteger());
		assertEquals(0, result.arg(4).toInteger());
		assertEquals(0, result.arg(5).toInteger());
		assertEquals(4, result.arg(6).toInteger());
		assertEquals(3, result.arg(7).toInteger());
	}

	@Test
	public void integerBoundaryOverflow() throws Exception {
		Varargs result = run("""
			local up = {}
			for i = 2147483646, 2147483647 do up[#up + 1] = i end
			local down = {}
			for i = -2147483645, -2147483648, -1 do down[#down + 1] = i end
			local maxOnce = 0
			for i = 2147483647, 2147483647 do maxOnce = maxOnce + i end
			local minOnce = 0
			for i = -2147483648, -2147483648 do minOnce = minOnce + i end
			return up, down, maxOnce, minOnce
			""");
		assertIntegerValues(table(result, 1), 2147483646, 2147483647);
		assertIntegerValues(table(result, 2), -2147483645, -2147483646, -2147483647, -2147483648);
		assertEquals(2147483647, assertInstanceOf(LuaInteger.class, result.arg(3)).intValue());
		assertEquals(-2147483648, assertInstanceOf(LuaInteger.class, result.arg(4)).intValue());
	}

	@Test
	public void overflowToDoubleResults() throws Exception {
		Varargs result = run("""
			local up = {}
			for i = 2147483646, 2147483649 do up[#up + 1] = i end
			local down = {}
			for i = -2147483646, -2147483649, -1 do down[#down + 1] = i end
			return up, down
			""");
		LuaTable up = table(result, 1);
		assertEquals(4, up.length());
		assertEquals(2147483646, assertInstanceOf(LuaInteger.class, up.rawget(1)).intValue());
		assertEquals(2147483647, assertInstanceOf(LuaInteger.class, up.rawget(2)).intValue());
		assertEquals(2147483648.0, assertInstanceOf(LuaDouble.class, up.rawget(3)).doubleValue());
		assertEquals(2147483649.0, assertInstanceOf(LuaDouble.class, up.rawget(4)).doubleValue());

		LuaTable down = table(result, 2);
		assertEquals(4, down.length());
		assertEquals(-2147483646, assertInstanceOf(LuaInteger.class, down.rawget(1)).intValue());
		assertEquals(-2147483647, assertInstanceOf(LuaInteger.class, down.rawget(2)).intValue());
		assertEquals(-2147483648, assertInstanceOf(LuaInteger.class, down.rawget(3)).intValue());
		assertEquals(-2147483649.0, assertInstanceOf(LuaDouble.class, down.rawget(4)).doubleValue());
	}

	@Test
	public void debugGetLocalSeesLoopVariable() throws Exception {
		Varargs result = run("""
			local function f()
				local out = {}
				for i = 100000, 100002 do
					local found
					for index = 1, 5 do
						local name, value = debug.getlocal(1, index)
						if name == "i" then found = tostring(value) end
					end
					out[#out + 1] = found
				end
				return table.concat(out, ",")
			end
			return f()
			""", true);
		assertEquals("100000,100001,100002", result.arg(1).checkString());
	}
}
