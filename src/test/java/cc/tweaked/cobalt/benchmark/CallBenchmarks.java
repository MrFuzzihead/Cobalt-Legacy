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
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.infra.Blackhole;
import org.squiddev.cobalt.LuaError;

/**
 * Focused Lua call and numeric loop benchmarks covering stack allocation, tail/normal calls, and for-loop boxing.
 */
@State(Scope.Thread)
public class CallBenchmarks {
	private LuaProgram tailRecursion;
	private LuaProgram directRecursion;
	private LuaProgram loopCalls;
	private LuaProgram numericLoopSmallStart;
	private LuaProgram numericLoopOutsideCache;

	@Setup
	public void setup() throws Exception {
		tailRecursion = LuaProgram.create("""
			local function sum(n, acc)
				if n == 0 then return acc end
				return sum(n - 1, acc + n)
			end
			return sum(10000, 0)
			""");
		directRecursion = LuaProgram.create("""
			local function tree(n)
				if n < 2 then return 1 end
				return tree(n - 1) + tree(n - 2)
			end
			return tree(16)
			""");
		loopCalls = LuaProgram.create("""
			local function add(a, b) return a + b end
			local function step(x) return add(x, 1) end
			local total = 0
			for i = 1, 2000 do total = step(total) end
			return total
			""");
		numericLoopSmallStart = LuaProgram.create("""
			local total = 0
			for i = 1, 20000 do total = total + i end
			return total
			""");
		numericLoopOutsideCache = LuaProgram.create("""
			local total = 0
			for i = 100000, 120000 do total = total + i end
			return total
			""");
	}

	@TearDown
	public void tearDown() {
		if (tailRecursion != null) tailRecursion.close();
		if (directRecursion != null) directRecursion.close();
		if (loopCalls != null) loopCalls.close();
		if (numericLoopSmallStart != null) numericLoopSmallStart.close();
		if (numericLoopOutsideCache != null) numericLoopOutsideCache.close();
	}

	private static void run(LuaProgram program, Blackhole bh) throws LuaError {
		bh.consume(program.run());
	}

	@Benchmark
	public void tailRecursion(Blackhole bh) throws LuaError {
		run(tailRecursion, bh);
	}

	@Benchmark
	public void directRecursion(Blackhole bh) throws LuaError {
		run(directRecursion, bh);
	}

	@Benchmark
	public void loopCalls(Blackhole bh) throws LuaError {
		run(loopCalls, bh);
	}

	@Benchmark
	public void numericLoopSmallStart(Blackhole bh) throws LuaError {
		run(numericLoopSmallStart, bh);
	}

	@Benchmark
	public void numericLoopOutsideCache(Blackhole bh) throws LuaError {
		run(numericLoopOutsideCache, bh);
	}
}
