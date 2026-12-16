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

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.infra.Blackhole;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.ValueFactory;
import org.squiddev.cobalt.interrupt.InterruptAction;
import org.squiddev.cobalt.interrupt.InterruptHandler;

/**
 * Benchmarks {@code string.find}, {@code match}, {@code gmatch}, and {@code gsub} on deterministic typical, long, and
 * backtracking inputs, both with no interrupt handler and with an idle handler that is never interrupted.
 */
@State(Scope.Thread)
public class StringPatternBenchmarks {
	@Param({"none", "idle"})
	public String handlerMode;

	private LuaProgram findTypical;
	private LuaProgram matchTypical;
	private LuaProgram gmatchTypical;
	private LuaProgram gsubTypical;
	private LuaProgram findLong;
	private LuaProgram matchLong;
	private LuaProgram gsubLong;
	private LuaProgram matchBacktracking;
	private LuaProgram gsubBacktracking;

	@Setup
	public void setup() throws Exception {
		InterruptHandler handler = "idle".equals(handlerMode) ? () -> InterruptAction.CONTINUE : null;
		if (!"none".equals(handlerMode) && handler == null) {
			throw new IllegalArgumentException("Unknown handler mode " + handlerMode);
		}

		String typical = "the quick brown fox jumps over the lazy dog 12345 67890 and more words 42 times";
		StringBuilder longBuilder = new StringBuilder(4096);
		for (int i = 0; i < 300; i++) longBuilder.append("lorem ipsum dolor sit amet ").append(i).append(' ');
		longBuilder.append("needle 12345");
		String longInput = longBuilder.toString();
		String backtracking = "aaaaaaaaaaaac";

		findTypical = program(handler, """
			local s, p = ...
			local total = 0
			for i = 1, 50 do
				local a, b = string.find(s, p)
				total = total + (a or 0) + (b or 0)
			end
			return total
			""", typical, "(%w+)%s+(%w+)");
		matchTypical = program(handler, """
			local s, p = ...
			local total = 0
			for i = 1, 50 do
				local m = string.match(s, p)
				total = total + #(m or "")
			end
			return total
			""", typical, "%d+");
		gmatchTypical = program(handler, """
			local s, p = ...
			local total = 0
			for i = 1, 50 do
				for word in string.gmatch(s, p) do
					total = total + #word
				end
			end
			return total
			""", typical, "%a+");
		gsubTypical = program(handler, """
			local s, p = ...
			local total = 0
			for i = 1, 50 do
				local out = string.gsub(s, p, "X")
				total = total + #out
			end
			return total
			""", typical, "%w+");

		findLong = program(handler, """
			local s, p = ...
			local total = 0
			for i = 1, 5 do
				local a, b = string.find(s, p)
				total = total + (a or 0) + (b or 0)
			end
			return total
			""", longInput, "needle%s+%d+");
		matchLong = program(handler, """
			local s, p = ...
			local total = 0
			for i = 1, 5 do
				local m = string.match(s, p)
				total = total + #(m or "")
			end
			return total
			""", longInput, "needle%s+%d+");
		gsubLong = program(handler, """
			local s, p = ...
			local total = 0
			for i = 1, 5 do
				local out = string.gsub(s, p, "X")
				total = total + #out
			end
			return total
			""", longInput, "lorem");

		matchBacktracking = program(handler, """
			local s, p = ...
			local total = 0
			for i = 1, 5 do
				local m = string.match(s, p)
				total = total + #(m or "")
			end
			return total
			""", backtracking, "a*a*a*a*a*b");
		gsubBacktracking = program(handler, """
			local s, p = ...
			local total = 0
			for i = 1, 5 do
				local out = string.gsub(s, p, "X")
				total = total + #out
			end
			return total
			""", backtracking, "a*a*a*a*b");
	}

	private static LuaProgram program(InterruptHandler handler, String source, String input, String pattern) throws Exception {
		return LuaProgram.create(source, handler, ValueFactory.valueOf(input), ValueFactory.valueOf(pattern));
	}

	@TearDown
	public void tearDown() {
		LuaProgram[] programs = {
			findTypical, matchTypical, gmatchTypical, gsubTypical,
			findLong, matchLong, gsubLong, matchBacktracking, gsubBacktracking,
		};
		for (LuaProgram program : programs) {
			if (program != null) program.close();
		}
	}

	private static void run(LuaProgram program, Blackhole bh) throws LuaError {
		bh.consume(program.run());
	}

	@Benchmark
	public void findTypical(Blackhole bh) throws LuaError {
		run(findTypical, bh);
	}

	@Benchmark
	public void matchTypical(Blackhole bh) throws LuaError {
		run(matchTypical, bh);
	}

	@Benchmark
	public void gmatchTypical(Blackhole bh) throws LuaError {
		run(gmatchTypical, bh);
	}

	@Benchmark
	public void gsubTypical(Blackhole bh) throws LuaError {
		run(gsubTypical, bh);
	}

	@Benchmark
	public void findLong(Blackhole bh) throws LuaError {
		run(findLong, bh);
	}

	@Benchmark
	public void matchLong(Blackhole bh) throws LuaError {
		run(matchLong, bh);
	}

	@Benchmark
	public void gsubLong(Blackhole bh) throws LuaError {
		run(gsubLong, bh);
	}

	@Benchmark
	public void matchBacktracking(Blackhole bh) throws LuaError {
		run(matchBacktracking, bh);
	}

	@Benchmark
	public void gsubBacktracking(Blackhole bh) throws LuaError {
		run(gsubBacktracking, bh);
	}
}
