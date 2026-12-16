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

import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Warmup;
import org.squiddev.cobalt.Constants;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Generates a Lua program which attempts to execute all parts of the Lua interpreter, ensuring that our actual
 * benchmarks don't overspecialise for a specific case.
 */
@Warmup(time = 2, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 0)
public class WarmupBenchmarks extends LuaBenchmark {
	public WarmupBenchmarks() {
		super(makeFile(), s -> Constants.NONE);
	}

	private static String makeFile() {
		var out = new StringBuilder();
		out.append("local x, y, _ = 5.2, '123'\n");

		// Arithmetic and Lua operations
		for (var op : List.of("+", "-", "*", "/", "%", "^", "..")) {
			addOperation(out, "x", op, "x");
			addOperation(out, "x", op, "y");
			addOperation(out, "x", op, "0");
			addOperation(out, "0", op, "x");
		}

		// Comparison operations
		for (var op : List.of("==", "<", "<=")) {
			addOperation(out, "x", op, "x");
			addOperation(out, "x", op, "0");
			addOperation(out, "0", op, "x");

			addOperation(out, "y", op, "y");
			addOperation(out, "y", op, "''");
			addOperation(out, "''", op, "y");
		}

		// Basic control flow
		out.append("for i = 1, 10 do _ = 0 end\n");
		out.append("for k in pairs(_G) do _ = _G[k] end\n");

		return out.toString();
	}

	private static void addOperation(StringBuilder out, String lhs, String op, String rhs) {
		out.append("_ = ").append(lhs).append(" ").append(op).append(" ").append(rhs).append("\n");
	}
}
