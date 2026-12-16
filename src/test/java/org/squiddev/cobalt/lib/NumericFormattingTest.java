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
package org.squiddev.cobalt.lib;

import cc.tweaked.cobalt.internal.doubles.DoubleToStringConverter;
import cc.tweaked.cobalt.internal.doubles.DoubleToStringConverter.FormatOptions;
import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.*;
import org.squiddev.cobalt.compiler.LoadState;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regression tests covering the Lua 5.5 double-to-string path and numeric formatting scratch reuse.
 */
public class NumericFormattingTest {
	private static final long[] CORPUS_BITS = {
		0x0000000000000000L, 0x8000000000000000L,
		0x0000000000000001L, 0x0000000000000002L, 0x0000000000000003L,
		0x000FFFFFFFFFFFFFL, 0x0010000000000000L, 0x0010000000000001L,
		0x3FEFFFFFFFFFFFFFL, 0x3FF0000000000000L,
		0x3FF0000000000001L, 0x3FF0000000000002L, 0x3FEFFFFFFFFFFFFEL,
		0x3FB999999999999AL, 0x3FD5555555555555L,
		0x400921FB54442D18L, 0x4005BF0A8B145769L,
		0x433FFFFFFFFFFFFFL, 0x4340000000000000L,
		0x4415AF1D78B58C40L, 0x44B52D02C7E14AF6L,
		0x3EE4F8B588E368F1L, 0x3EB0C6F7A0B5ED8DL, 0x3E7AD7F29ABCAF48L,
		0x7FEFFFFFFFFFFFFFL, 0x7FF0000000000000L, 0xFFF0000000000000L,
		0x7FF8000000000000L,
		0x3FD3333333333333L, 0x3FC999999999999AL, 0x3FD999999999999AL,
		0xC0934A0000000000L, 0x00F0000000000000L,
		0x7E37E43C8800759CL, 0x01A56E1FC2F8F359L,
	};

	private static final String[] CORPUS_TEXT = {
		"0", "-0",
		"4.94065645841247e-324", "9.88131291682493e-324", "1.48219693752374e-323",
		"2.2250738585072009e-308", "2.2250738585072014e-308", "2.2250738585072019e-308",
		"0.99999999999999989", "1",
		"1.0000000000000002", "1.0000000000000004", "0.99999999999999978",
		"0.1", "0.33333333333333331",
		"3.1415926535897931", "2.7182818284590451",
		"9007199254740991", "9007199254740992",
		"1e+20", "1e+23",
		"1e-05", "1e-06", "1e-07",
		"1.7976931348623157e+308", "inf", "-inf",
		"nan",
		"0.3", "0.2", "0.4",
		"-1234.5", "3.6455610097781987e-304",
		"1e+300", "1e-300",
	};

	private static Varargs runLua(String source) throws Exception {
		LuaState state = new LuaState();
		CoreLibraries.standardGlobals(state);
		return LuaThread.runMain(
			state,
			LoadState.load(
				state,
				new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)),
				"=numeric-format-test",
				state.globals()
			)
		);
	}

	private static String runLuaString(String source) throws Exception {
		return runLua(source).first().checkLuaString().toString();
	}

	@Test
	public void luaDoubleGoldenCorpus() throws Exception {
		assertEquals(CORPUS_BITS.length, CORPUS_TEXT.length);
		for (int i = 0; i < CORPUS_BITS.length; i++) {
			double value = Double.longBitsToDouble(CORPUS_BITS[i]);
			LuaNumber number = LuaDouble.valueOf(value);
			String context = String.format("bits=0x%016x method=toString", CORPUS_BITS[i]);
			assertEquals(CORPUS_TEXT[i], number.toString(), context);
			context = String.format("bits=0x%016x method=checkLuaString", CORPUS_BITS[i]);
			assertEquals(CORPUS_TEXT[i], number.checkLuaString().toString(), context);
			assertEquals(CORPUS_TEXT[i], number.toLuaString().checkString(), context);
		}
	}

	@Test
	public void specialValuesAndIntegerBehavior() throws Exception {
		assertEquals("nan", LuaDouble.NAN.toString());
		assertEquals("inf", LuaDouble.POSINF.toString());
		assertEquals("-inf", LuaDouble.NEGINF.toString());
		assertEquals("nan", LuaDouble.NAN.checkLuaString().toString());
		assertEquals("inf", LuaDouble.POSINF.checkLuaString().toString());
		assertEquals("-inf", LuaDouble.NEGINF.checkLuaString().toString());

		LuaNumber negativeZero = LuaDouble.valueOf(-0.0);
		assertInstanceOf(LuaDouble.class, negativeZero);
		assertEquals("-0", negativeZero.toString());
		assertEquals("-0", negativeZero.checkLuaString().toString());
		assertTrue(negativeZero instanceof LuaDouble);

		// Integers still use the integer fast path, while large integral doubles stay doubles.
		assertInstanceOf(LuaInteger.class, LuaDouble.valueOf(42.0));
		assertEquals("42", LuaDouble.valueOf(42.0).toString());
		assertInstanceOf(LuaDouble.class, LuaDouble.valueOf(9007199254740991.0));
		assertEquals("9007199254740991", LuaDouble.valueOf(9007199254740991.0).toString());
	}

	@Test
	public void luaDoubleRoundTripsThroughLuaNumberParser() throws Exception {
		for (int i = 0; i < CORPUS_BITS.length; i++) {
			double value = Double.longBitsToDouble(CORPUS_BITS[i]);
			if (!Double.isFinite(value)) continue;

			LuaNumber number = LuaDouble.valueOf(value);
			String text = number.toString();
			double parsed = LuaString.valueOf(text).toDouble();
			assertEquals(
				Double.doubleToRawLongBits(value), Double.doubleToRawLongBits(parsed),
				"round-trip mismatch for " + text
			);
		}

		// Exercise the same path through Lua's tonumber(tostring(x)) with signed zero preserved.
		String script = """
			local values = {
				0.1, -0.0, 1 / 3, 1.0000000000000002,
				2.2250738585072014e-308, 4.9406564584124654e-324,
				1e300, 9007199254740991,
			}
			for _, value in ipairs(values) do
				local parsed = tonumber(tostring(value))
				assert(parsed == value)
				if value == 0 and 1 / value < 0 then
					assert(1 / parsed < 0)
				end
			end
			return "ok"
			""";
		assertEquals("ok", runLuaString(script));
	}

	@Test
	public void stringFormatGoldenCorpus() throws Exception {
		String script = """
			local results = {
				string.format("%.6f", -0.0),
				string.format("%g", -0.0),
				string.format("%e", -0.0),
				string.format("%a", -0.0),
				string.format("%q", -0.0),
				string.format("%g %G %e %E %f %.3f %a %A", 1 / 3, 1e20, 1e-7, 1e20, 1234.5, 1234.5, 1.5, 1.5),
				string.format("%010.3f|%-8.2f|%+g|% g|%#g", 12.3, 12.3, 2.5, 2.5, 2.5),
				string.format("%g %g %g %g", 1e-5, 1e-4, 1e20, 1e21),
				string.format("%.6g %.6G", 1.23456789e-300, 1.23456789e300),
			}
			return table.concat(results, "|")
			""";
		assertEquals(
			"-0.000000|-0|-0.000000e+00|-0x0p+0|-0x0p+0|" +
				"0.333333 1E+20 1.000000e-07 1.000000E+20 1234.500000 1234.500 0x1.8p+0 0X1.8P+0|" +
				"000012.300|12.30   |+2.5| 2.5|2.50000|1e-05 0.0001 1e+20 1e+21|" +
				"1.23457e-300 1.23457E+300",
			runLuaString(script)
		);
	}

	@Test
	public void stringFormatReentrantAndYield() throws Exception {
		String script = """
			local obj = setmetatable({}, {__tostring = function() return string.format("%.2f", 1.5) .. "!" end})
			local formatted = string.format("[%10s][%s]", obj, obj)
			local co = coroutine.create(function()
				local y = setmetatable({}, {__tostring = function()
					coroutine.yield("yielded")
					return "ok"
				end})
				return string.format("(%s)", y)
			end)
			local ok1, v1 = coroutine.resume(co)
			local ok2, v2 = coroutine.resume(co)
			return table.concat({formatted, tostring(ok1), tostring(v1), tostring(ok2), tostring(v2)}, "|")
			""";
		assertEquals("[     1.50!][1.50!]|true|yielded|true|(ok)", runLuaString(script));
	}

	@Test
	public void concurrentFormattingIsStable() throws Exception {
		// Precompute expected converter output single-threaded, then verify it under concurrent load.
		List<String> expectedPrecision = new ArrayList<>();
		List<String> expectedFixed = new ArrayList<>();
		for (int i = 0; i < CORPUS_BITS.length; i++) {
			double value = Double.longBitsToDouble(CORPUS_BITS[i]);
			if (Double.isNaN(value) || Double.isInfinite(value)) continue;
			expectedPrecision.add(formatPrecision(value, 17));
			if (Math.abs(value) <= 1e308) expectedFixed.add(formatFixed(value, 6));
		}

		int threads = 4;
		ExecutorService executor = Executors.newFixedThreadPool(threads);
		try {
			List<Callable<Void>> tasks = new ArrayList<>();
			for (int t = 0; t < threads; t++) {
				tasks.add(() -> {
					for (int iteration = 0; iteration < 25; iteration++) {
						for (int i = 0; i < CORPUS_BITS.length; i++) {
							double value = Double.longBitsToDouble(CORPUS_BITS[i]);
							LuaNumber number = LuaDouble.valueOf(value);
							assertEquals(CORPUS_TEXT[i], number.toString());
							assertEquals(CORPUS_TEXT[i], number.checkLuaString().toString());
						}

						int precisionIndex = 0;
						int fixedIndex = 0;
						for (int i = 0; i < CORPUS_BITS.length; i++) {
							double value = Double.longBitsToDouble(CORPUS_BITS[i]);
							if (Double.isNaN(value) || Double.isInfinite(value)) continue;
							assertEquals(expectedPrecision.get(precisionIndex++), formatPrecision(value, 17));
							if (Math.abs(value) <= 1e308) {
								assertEquals(expectedFixed.get(fixedIndex++), formatFixed(value, 6));
							}
							assertEquals(formatPrecision(value, 15), formatPrecisionBytes(value, 15));
						}

						// A separate LuaState per task exercises StringFormat and FormatDesc reuse concurrently.
						assertEquals(
							"[     1.50!][1.50!]|true|yielded|true|(ok)",
							concurrentStringFormat()
						);
					}
					return null;
				});
			}

			List<Future<Void>> futures = executor.invokeAll(tasks);
			for (Future<Void> future : futures) future.get();
		} finally {
			executor.shutdownNow();
		}
	}

	private static String concurrentStringFormat() throws Exception {
		String script = """
			local obj = setmetatable({}, {__tostring = function() return string.format("%.2f", 1.5) .. "!" end})
			local formatted = string.format("[%10s][%s]", obj, obj)
			local co = coroutine.create(function()
				local y = setmetatable({}, {__tostring = function()
					coroutine.yield("yielded")
					return "ok"
				end})
				return string.format("(%s)", y)
			end)
			local ok1, v1 = coroutine.resume(co)
			local ok2, v2 = coroutine.resume(co)
			return table.concat({formatted, tostring(ok1), tostring(v1), tostring(ok2), tostring(v2)}, "|")
			""";
		return runLuaString(script);
	}

	private static String formatPrecision(double value, int precision) {
		Buffer buffer = new Buffer(32);
		DoubleToStringConverter.toPrecision(value, precision, FormatOptions.DEFAULT, buffer);
		return buffer.toString();
	}

	private static String formatFixed(double value, int digits) {
		Buffer buffer = new Buffer(32);
		DoubleToStringConverter.toFixed(value, digits, FormatOptions.DEFAULT, buffer);
		return buffer.toString();
	}

	private static String formatPrecisionBytes(double value, int precision) {
		byte[] bytes = new byte[64];
		int length = DoubleToStringConverter.toPrecisionBytes(value, precision, FormatOptions.DEFAULT, bytes);
		return new String(bytes, 0, length, StandardCharsets.ISO_8859_1);
	}
}
