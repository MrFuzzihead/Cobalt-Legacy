package cc.tweaked.cobalt.benchmark;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Level;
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
		LuaTable working;

		@Setup(Level.Trial)
		public void setupTrial() throws Throwable {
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

		@Setup(Level.Invocation)
		public void setupInvocation() {
			working = new LuaTable(SIZE, 0);
			for (int i = 0; i < SIZE; i++) working.rawset(i + 1, base[i]);
		}
	}

	@Benchmark
	public void sortDefault(SortState state, Blackhole bh) throws Throwable {
		bh.consume(Dispatch.call(state.state, state.sortFunction, state.working));
	}

	@Benchmark
	public void sortComparator(SortState state, Blackhole bh) throws Throwable {
		bh.consume(Dispatch.call(state.state, state.sortFunction, state.working, state.comparator));
	}
}
