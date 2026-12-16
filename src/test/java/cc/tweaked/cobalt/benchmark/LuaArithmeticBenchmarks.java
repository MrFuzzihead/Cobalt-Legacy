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
 * End-to-end Lua arithmetic loops, including numeric-string coercion.
 */
@State(Scope.Thread)
public class LuaArithmeticBenchmarks {
	private LuaProgram arithmeticLoop;
	private LuaProgram coercionLoop;

	@Setup
	public void setup() throws Exception {
		arithmeticLoop = LuaProgram.create("""
			local total = 0
			for i = 1, 10000 do
				total = total + i * 2 - i / 2
				if i % 3 == 0 then total = total + 2 ^ 3 end
			end
			return total
			""");
		coercionLoop = LuaProgram.create("""
			local total = 0
			for i = 1, 5000 do
				total = total + ("10.5" + i) * ("2" - 1)
			end
			return total
			""");
	}

	@TearDown
	public void tearDown() {
		if (arithmeticLoop != null) arithmeticLoop.close();
		if (coercionLoop != null) coercionLoop.close();
	}

	@Benchmark
	public void luaArithmeticLoop(Blackhole bh) throws LuaError {
		bh.consume(arithmeticLoop.run());
	}

	@Benchmark
	public void luaCoercionLoop(Blackhole bh) throws LuaError {
		bh.consume(coercionLoop.run());
	}
}
