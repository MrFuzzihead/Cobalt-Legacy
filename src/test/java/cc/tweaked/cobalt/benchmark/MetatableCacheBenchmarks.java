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

	@Setup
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
