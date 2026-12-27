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
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression tests for Lua-facing string and table length overflow checks (issues #67 and #79).
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class OverflowHardeningTest {
	private static Varargs run(String source) throws Exception {
		LuaState state = new LuaState();
		CoreLibraries.standardGlobals(state);
		return LuaThread.runMain(
			state,
			LoadState.load(
				state,
				new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)),
				"=overflow-hardening",
				state.globals()
			)
		);
	}

	@Test
	public void tableConcatRejectsTotalLengthOverflowWithoutAllocating() throws Exception {
		// 2048 references to one 1MiB string exceed Integer.MAX_VALUE by one byte. The repeated string keeps the
		// fixture small while the concat guard prevents a multi-GB result allocation.
		Varargs result = run("""
			local chunk = string.rep("a", 2^20)
			local parts = {}
			for i = 1, 2048 do parts[i] = chunk end
			local ok, err = pcall(table.concat, parts)
			return ok, err
			""");

		assertFalse(result.arg(1).toBoolean());
		String message = result.arg(2).checkString();
		assertTrue(message.contains("string length overflow"), message);
	}

	@Test
	public void tableConcatStillHandlesEmptyAndNormalRanges() throws Exception {
		Varargs result = run("""
			return table.concat({}, ","), table.concat({"a", "b", "c"}, ","), table.concat({"a", "b", "c"}, ",", 2, 3)
			""");

		assertTrue(result.arg(1).isString());
		assertTrue(result.arg(1).checkString().isEmpty());
		assertTrue(result.arg(2).checkString().equals("a,b,c"));
		assertTrue(result.arg(3).checkString().equals("b,c"));
	}

	@Test
	public void unpackRejectsLengthOverflowCheckForHugeCharSize() throws Exception {
		// After reading the first byte, pos + info.size would overflow a 32-bit int for a huge "c" size.
		Varargs result = run("""
			local ok, err = pcall(string.unpack, "bc2147483647", "a")
			return ok, err
			""");

		assertFalse(result.arg(1).toBoolean());
		String message = result.arg(2).checkString();
		assertTrue(message.contains("data string too short"), message);
	}

	@Test
	public void packNumericOptionsRejectIntegerOverflow() throws Exception {
		Varargs result = run("""
			local bad = {"c2147483648", "c21474836480", "i21474836480", "s21474836480", "!21474836480"}
			local results = {}
			for _, fmt in ipairs(bad) do
				local ok, err = pcall(string.packsize, fmt)
				results[#results + 1] = (ok and "ok" or tostring(err))
			end
			local ok, maxSize = pcall(string.packsize, "c2147483647")
			return table.concat(results, "|"), ok, maxSize
			""");

		String reports = result.arg(1).checkString();
		for (String part : reports.split("\\|")) {
			assertTrue(!part.equals("ok"), "overflowing numeric option should fail: " + reports);
		}
		assertTrue(result.arg(2).toBoolean(), "largest valid c size should still be accepted by packsize");
		assertEquals(Integer.MAX_VALUE, result.arg(3).checkInteger());
	}
}
