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
package cc.tweaked.cobalt.benchmark;

import cc.tweaked.cobalt.internal.doubles.DoubleToStringConverter;
import cc.tweaked.cobalt.internal.doubles.DoubleToStringConverter.FormatOptions;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.infra.Blackhole;
import org.squiddev.cobalt.Buffer;
import org.squiddev.cobalt.LuaDouble;
import org.squiddev.cobalt.LuaError;

/**
 * Number-to-string and Lua formatting benchmarks covering the section 6 double-to-string hot path.
 */
@State(Scope.Thread)
public class FormattingBenchmarks {
	private LuaDouble[] corpus;
	private LuaProgram stringFormat;

	private record FormatCase(double value, int digits) {
	}

	private final FormatCase[] fixedTypical = {
		new FormatCase(0.1, 2),
		new FormatCase(1234.5678, 6),
		new FormatCase(-42.125, 3),
		new FormatCase(1.5, 0),
	};
	private final FormatCase[] fixedSlow = {
		new FormatCase(1e-20, 100),
		new FormatCase(1.2345678901234567e-10, 100),
		new FormatCase(1e-5, 80),
		new FormatCase(1.2345678901234567e-300, 50),
	};
	private final FormatCase[] exponentialTypical = {
		new FormatCase(0.1, 6),
		new FormatCase(1234.5, 10),
		new FormatCase(-42.125, 3),
		new FormatCase(1.0, 0),
	};
	private final FormatCase[] exponentialSlow = {
		new FormatCase(Double.MIN_VALUE, 20),
		new FormatCase(1.2345678901234567e-300, 50),
		new FormatCase(1e-300, 30),
		new FormatCase(Double.MAX_VALUE, 40),
	};
	private final FormatCase[] precisionTypical = {
		new FormatCase(3.141592653589793, 6),
		new FormatCase(123456.789, 10),
		new FormatCase(-0.0012345, 4),
		new FormatCase(100.0, 3),
	};
	private final FormatCase[] precisionSlow = {
		new FormatCase(Double.MIN_VALUE, 17),
		new FormatCase(1.2345678901234567e-300, 30),
		new FormatCase(1e-300, 50),
		new FormatCase(1.2345678901234567e300, 100),
	};

	@Setup
	public void setup() throws Exception {
		double[] values = {
			0.1, -0.0, Math.nextUp(1.0), -1.5, Math.PI,
			1e-7, 1e-6, 1e21, 9007199254740991.0,
			123456.789, 1e-308, 1e308,
			Double.MIN_VALUE, Double.MIN_NORMAL, Double.MAX_VALUE,
			Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
		};
		corpus = new LuaDouble[values.length];
		for (int i = 0; i < values.length; i++) {
			corpus[i] = (LuaDouble) LuaDouble.valueOf(values[i]);
		}

		stringFormat = LuaProgram.create("""
			local total = 0
			for i = 1, 500 do
				local x = i * 1.234567
				local text = string.format("%.6f %g %e %d", x, x / 3, x / 7, i)
				total = total + #text
			end
			return total
			""");
	}

	@TearDown
	public void tearDown() {
		if (stringFormat != null) stringFormat.close();
	}

	@Benchmark
	public void luaDoubleCheckLuaString(Blackhole bh) {
		for (LuaDouble value : corpus) bh.consume(value.checkLuaString());
	}

	@Benchmark
	public void luaDoubleToString(Blackhole bh) {
		for (LuaDouble value : corpus) bh.consume(value.toString());
	}

	private static void toFixed(FormatCase[] cases, Blackhole bh) {
		for (FormatCase c : cases) {
			Buffer buffer = new Buffer(32);
			DoubleToStringConverter.toFixed(c.value, c.digits, FormatOptions.DEFAULT, buffer);
			bh.consume(buffer.toLuaString());
		}
	}

	private static void toExponential(FormatCase[] cases, Blackhole bh) {
		for (FormatCase c : cases) {
			Buffer buffer = new Buffer(32);
			DoubleToStringConverter.toExponential(c.value, c.digits, FormatOptions.DEFAULT, buffer);
			bh.consume(buffer.toLuaString());
		}
	}

	private static void toPrecision(FormatCase[] cases, Blackhole bh) {
		for (FormatCase c : cases) {
			Buffer buffer = new Buffer(32);
			DoubleToStringConverter.toPrecision(c.value, c.digits, FormatOptions.DEFAULT, buffer);
			bh.consume(buffer.toLuaString());
		}
	}

	@Benchmark
	public void converterFixedTypical(Blackhole bh) {
		toFixed(fixedTypical, bh);
	}

	@Benchmark
	public void converterFixedSlow(Blackhole bh) {
		toFixed(fixedSlow, bh);
	}

	@Benchmark
	public void converterExponentialTypical(Blackhole bh) {
		toExponential(exponentialTypical, bh);
	}

	@Benchmark
	public void converterExponentialSlow(Blackhole bh) {
		toExponential(exponentialSlow, bh);
	}

	@Benchmark
	public void converterPrecisionTypical(Blackhole bh) {
		toPrecision(precisionTypical, bh);
	}

	@Benchmark
	public void converterPrecisionSlow(Blackhole bh) {
		toPrecision(precisionSlow, bh);
	}

	@Benchmark
	public void luaStringFormatFloat(Blackhole bh) throws LuaError {
		bh.consume(stringFormat.run());
	}
}
