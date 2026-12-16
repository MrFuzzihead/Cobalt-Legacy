package cc.tweaked.cobalt.benchmark;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaString;
import org.squiddev.cobalt.LuaTable;
import org.squiddev.cobalt.OperationHelper;
import org.squiddev.cobalt.ValueFactory;

/**
 * Isolates cached missing-metamethod lookups and the cost of invalidating those caches through unrelated writes.
 */
@State(Scope.Thread)
public class MetatableCacheBenchmarks {
	private static final int ITERATIONS = 1000;
	private static final LuaString MISSING_KEY = ValueFactory.valueOf("missing");
	private static final LuaString CHURN_KEY = ValueFactory.valueOf("churn");

	private LuaState state;
	private LuaTable target;
	private LuaTable metatable;

	@Setup(Level.Invocation)
	public void setup() {
		state = LuaState.builder().build();
		target = new LuaTable();
		metatable = new LuaTable();
		target.setMetatable(state, metatable);
	}

	@Benchmark
	public void cacheHit(Blackhole bh) throws Throwable {
		for (int i = 0; i < ITERATIONS; i++) {
			bh.consume(OperationHelper.getTable(state, target, MISSING_KEY));
		}
	}

	@Benchmark
	public void unrelatedWriteInvalidation(Blackhole bh) throws Throwable {
		for (int i = 0; i < ITERATIONS; i++) {
			metatable.rawset(CHURN_KEY, ValueFactory.valueOf(i));
			bh.consume(OperationHelper.getTable(state, target, MISSING_KEY));
		}
	}

	@Benchmark
	public void churnWriteLookup(Blackhole bh) throws Throwable {
		for (int i = 0; i < ITERATIONS; i++) {
			metatable.rawset("churn_" + (i & 15), ValueFactory.valueOf(i));
			bh.consume(OperationHelper.getTable(state, target, MISSING_KEY));
		}
	}
}
