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
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.infra.Blackhole;
import org.squiddev.cobalt.function.LuaFunction;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaTable;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.LuaValue;
import org.squiddev.cobalt.ValueFactory;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.function.Dispatch;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;

/**
 * Benchmarks {@code table.sort} on fresh copies of fixed sorted and random inputs, with and without a comparator.
 */
public class TableSortBenchmarks {
	private static final int SIZE = 64;

	@State(Scope.Thread)
	public static class SortState {
		@Param({"sorted", "random"})
		public String input;

		LuaState state;
		LuaValue sortFunction;
		LuaFunction comparator;
		LuaValue[] base;

		@Setup
		public void setup() throws Throwable {
			state = LuaState.builder().build();
			CoreLibraries.standardGlobals(state);
			sortFunction = state.globals().rawget("table").checkTable().rawget("sort");

			var chunk = LoadState.load(
				state,
				new ByteArrayInputStream("return function(a, b) return a > b end".getBytes(StandardCharsets.UTF_8)),
				"=sort-comparator",
				state.globals()
			);
			comparator = (LuaFunction) LuaThread.runMain(state, chunk).first();

			base = new LuaValue[SIZE];
			if ("sorted".equals(input)) {
				for (int i = 0; i < SIZE; i++) base[i] = ValueFactory.valueOf(i + 1);
			} else if ("random".equals(input)) {
				Integer[] order = new Integer[SIZE];
				for (int i = 0; i < SIZE; i++) order[i] = i + 1;
				Random random = new Random(0xC0BA17L);
				for (int i = SIZE - 1; i > 0; i--) {
					int j = random.nextInt(i + 1);
					Integer tmp = order[i];
					order[i] = order[j];
					order[j] = tmp;
				}
				for (int i = 0; i < SIZE; i++) base[i] = ValueFactory.valueOf(order[i]);
			} else {
				throw new IllegalArgumentException("Unknown sort input " + input);
			}
		}

		LuaTable freshTable() {
			LuaTable table = new LuaTable(SIZE, 0);
			for (int i = 0; i < SIZE; i++) table.rawset(i + 1, base[i]);
			return table;
		}
	}

	@Benchmark
	public void sortDefault(SortState state, Blackhole bh) throws Throwable {
		LuaTable table = state.freshTable();
		bh.consume(Dispatch.call(state.state, state.sortFunction, table));
	}

	@Benchmark
	public void sortComparator(SortState state, Blackhole bh) throws Throwable {
		LuaTable table = state.freshTable();
		bh.consume(Dispatch.call(state.state, state.sortFunction, table, state.comparator));
	}
}
