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
 * Benchmarks {@code table.move} for array copies, overlapping moves, and cross-table moves.
 */
@State(Scope.Thread)
public class TableMoveBenchmarks {
	private LuaProgram sameTableArray;
	private LuaProgram overlapForward;
	private LuaProgram overlapBackward;
	private LuaProgram crossTable;

	@Setup
	public void setup() throws Exception {
		String preamble = """
			local t = {}
			for i = 1, 128 do t[i] = i * 3 end
			local src = {}
			for i = 1, 128 do src[i] = i * 3 end
			local dst = {}
			local total = 0
			""";
		sameTableArray = LuaProgram.create(preamble + """
			for r = 1, 100 do
				table.move(t, 1, 64, 65)
				total = total + t[65]
			end
			return total
			""");
		overlapForward = LuaProgram.create(preamble + """
			for r = 1, 100 do
				table.move(t, 1, 64, 17)
				total = total + t[17]
			end
			return total
			""");
		overlapBackward = LuaProgram.create(preamble + """
			for r = 1, 100 do
				table.move(t, 17, 80, 1)
				total = total + t[1]
			end
			return total
			""");
		crossTable = LuaProgram.create(preamble + """
			for r = 1, 100 do
				table.move(src, 1, 64, 1, dst)
				total = total + dst[64]
			end
			return total
			""");
	}

	@TearDown
	public void tearDown() {
		if (sameTableArray != null) sameTableArray.close();
		if (overlapForward != null) overlapForward.close();
		if (overlapBackward != null) overlapBackward.close();
		if (crossTable != null) crossTable.close();
	}

	@Benchmark
	public void moveArraySameTable(Blackhole bh) throws LuaError {
		bh.consume(sameTableArray.run());
	}

	@Benchmark
	public void moveOverlapForward(Blackhole bh) throws LuaError {
		bh.consume(overlapForward.run());
	}

	@Benchmark
	public void moveOverlapBackward(Blackhole bh) throws LuaError {
		bh.consume(overlapBackward.run());
	}

	@Benchmark
	public void moveCrossTable(Blackhole bh) throws LuaError {
		bh.consume(crossTable.run());
	}
}
