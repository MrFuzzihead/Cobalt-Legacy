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
import org.squiddev.cobalt.debug.DebugHook;
import org.squiddev.cobalt.interrupt.InterruptAction;

/**
 * Isolates per-instruction interpreter overhead for an ordinary loop, an idle interrupt handler, and debug hooks.
 */
@State(Scope.Thread)
public class RuntimeOverheadBenchmarks {
	private static final String LOOP = """
		local total = 0
		for i = 1, 2000 do
			total = total + i
		end
		return total
		""";

	private static final DebugHook NOOP_HOOK = new DebugHook() {
	};

	private LuaProgram noHookNoInterrupt;
	private LuaProgram idleInterruptHandler;
	private LuaProgram lineHook;
	private LuaProgram countHook;

	@Setup
	public void setup() throws Exception {
		noHookNoInterrupt = LuaProgram.create(LOOP);
		idleInterruptHandler = LuaProgram.create(LOOP, () -> InterruptAction.CONTINUE);

		lineHook = LuaProgram.create(LOOP);
		lineHook.state.getMainThread().getDebugState().setHook(NOOP_HOOK, false, true, false, 0);

		countHook = LuaProgram.create(LOOP);
		countHook.state.getMainThread().getDebugState().setHook(NOOP_HOOK, false, false, false, 100);
	}

	@TearDown
	public void tearDown() {
		if (noHookNoInterrupt != null) noHookNoInterrupt.close();
		if (idleInterruptHandler != null) idleInterruptHandler.close();
		if (lineHook != null) lineHook.close();
		if (countHook != null) countHook.close();
	}

	private static void run(LuaProgram program, Blackhole bh) throws LuaError {
		bh.consume(program.run());
	}

	@Benchmark
	public void loopNoHookNoInterrupt(Blackhole bh) throws LuaError {
		run(noHookNoInterrupt, bh);
	}

	@Benchmark
	public void loopIdleInterruptHandler(Blackhole bh) throws LuaError {
		run(idleInterruptHandler, bh);
	}

	@Benchmark
	public void loopLineHook(Blackhole bh) throws LuaError {
		run(lineHook, bh);
	}

	@Benchmark
	public void loopCountHook(Blackhole bh) throws LuaError {
		run(countHook, bh);
	}
}
