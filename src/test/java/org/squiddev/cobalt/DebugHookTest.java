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
package org.squiddev.cobalt;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.compiler.CompileException;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.debug.DebugFrame;
import org.squiddev.cobalt.debug.DebugHook;
import org.squiddev.cobalt.debug.DebugState;
import org.squiddev.cobalt.debug.FunctionDebugHook;
import org.squiddev.cobalt.function.LibFunction;
import org.squiddev.cobalt.function.LuaClosure;
import org.squiddev.cobalt.function.LocalVariable;
import org.squiddev.cobalt.function.RegisteredFunction;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DebugHookTest {
	private static final class RecordingHook implements DebugHook {
		final List<String> events = new ArrayList<>();
		private final boolean inherit;

		RecordingHook() {
			this(true);
		}

		RecordingHook(boolean inherit) {
			this.inherit = inherit;
		}

		@Override
		public boolean inheritHook() {
			return inherit;
		}

		@Override
		public void onCall(LuaState state, DebugState ds, DebugFrame frame) {
			events.add("call");
		}

		@Override
		public void onReturn(LuaState state, DebugState ds, DebugFrame frame) {
			events.add("return");
		}

		@Override
		public void onCount(LuaState state, DebugState ds, DebugFrame frame) {
			events.add("count");
		}

		@Override
		public void onLine(LuaState state, DebugState ds, DebugFrame frame, int newLine) {
			events.add("line:" + newLine);
		}
	}

	private static LuaClosure compile(LuaState state, String source) throws CompileException, LuaError {
		return LoadState.load(state, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "=hook-test", state.globals());
	}

	private static Prototype linePrototype() {
		return new Prototype(
			ValueFactory.valueOf("=hook-lines"), ValueFactory.valueOf("hook-lines"),
			new LuaValue[0],
			new int[]{0, 0, 0},
			new Prototype[0], 0, false, 2,
			new Prototype.UpvalueInfo[0], 0, 0,
			new int[]{10, 20, 20}, new int[]{1, 1, 1}, new LocalVariable[0]
		);
	}

	@Test
	public void directHookSequenceIsExact() throws Throwable {
		LuaState state = new LuaState();
		DebugState ds = state.getMainThread().getDebugState();
		LuaClosure closure = LoadState.interpretedFunction(linePrototype(), state.globals());
		RecordingHook hook = new RecordingHook();
		ds.setHook(hook, true, true, true, 2);

		assertTrue(ds.hasCallHook());
		assertTrue(ds.hasLineHook());
		assertTrue(ds.hasReturnHook());
		assertEquals(2, ds.hookCount);
		assertSame(hook, ds.getHook());

		DebugFrame frame = ds.pushInfo();
		frame.func = closure;
		frame.closure = closure;
		frame.pc = 0;
		frame.oldPc = -1;

		ds.onCall(frame);
		ds.onInstruction(frame, 0);
		ds.onInstruction(frame, 1);
		ds.onInstruction(frame, 2);
		ds.onInstruction(frame, 2);
		ds.onReturn(frame, ValueFactory.valueOf(99));

		assertEquals(List.of("call", "line:10", "count", "line:20", "count", "line:20", "return"), hook.events);
		assertNull(ds.getStack());

		ds.setHook(null, false, false, false, 0);
		assertNull(ds.getHook());
		assertFalse(ds.hasCallHook());
		assertFalse(ds.hasLineHook());
		assertFalse(ds.hasReturnHook());
	}

	@Test
	public void hookMasksAndReturnNoHook() throws Throwable {
		LuaState state = new LuaState();
		DebugState ds = state.getMainThread().getDebugState();
		RecordingHook hook = new RecordingHook();

		ds.setHook(hook, true, false, false, 0);
		assertTrue(ds.hasCallHook());
		assertFalse(ds.hasLineHook());
		assertFalse(ds.hasReturnHook());

		DebugFrame frame = ds.pushInfo();
		ds.onCall(frame);
		ds.onReturnNoHook();
		assertEquals(List.of("call"), hook.events);
		assertNull(ds.getStack());

		hook.events.clear();
		ds.setHook(hook, false, true, false, 0);
		assertFalse(ds.hasCallHook());
		assertTrue(ds.hasLineHook());
		assertFalse(ds.hasReturnHook());

		frame = ds.pushInfo();
		ds.onReturnNoHook();
		assertTrue(hook.events.isEmpty(), "onReturnNoHook must not invoke the return hook");
		assertNull(ds.getStack());

		hook.events.clear();
		ds.setHook(hook, false, false, true, 0);
		assertTrue(ds.hasReturnHook());
		frame = ds.pushInfo();
		ds.onCall(frame);
		ds.onReturn(frame, Constants.NONE);
		assertEquals(List.of("return"), hook.events);
		assertNull(ds.getStack());
	}

	@Test
	public void functionDebugHookDispatchesExpectedArguments() throws LuaError, UnwindThrowable {
		LuaState state = new LuaState();
		List<String> calls = new ArrayList<>();
		LibFunction function = RegisteredFunction.ofV("hook", (s, args) -> {
			calls.add(args.arg(1).checkString() + "=" + args.arg(2));
			return Constants.NONE;
		}).create();
		FunctionDebugHook hook = new FunctionDebugHook(function);
		assertFalse(hook.inheritHook());

		DebugState ds = state.getMainThread().getDebugState();
		DebugFrame frame = ds.pushInfo();
		hook.onCall(state, ds, frame);
		hook.onCount(state, ds, frame);
		hook.onLine(state, ds, frame, 7);
		hook.onReturn(state, ds, frame);

		assertEquals(List.of("call=nil", "count=nil", "line=7", "return=nil"), calls);
		assertThrows(NullPointerException.class, () -> new FunctionDebugHook(null));
	}

	@Test
	public void hookInheritanceFollowsInheritHook() {
		LuaState state = new LuaState();
		LibFunction dummy = RegisteredFunction.ofV("dummy", (s, args) -> Constants.NONE).create();

		RecordingHook inherited = new RecordingHook(true);
		state.getMainThread().getDebugState().setHook(inherited, true, false, true, 4);
		LuaThread child = new LuaThread(state, dummy);
		assertSame(inherited, child.getDebugState().getHook());
		assertTrue(child.getDebugState().hasCallHook());
		assertFalse(child.getDebugState().hasLineHook());
		assertTrue(child.getDebugState().hasReturnHook());
		assertEquals(4, child.getDebugState().hookCount);

		FunctionDebugHook nonInherited = new FunctionDebugHook(dummy);
		state.getMainThread().getDebugState().setHook(nonInherited, true, false, false, 0);
		LuaThread child2 = new LuaThread(state, dummy);
		assertNull(child2.getDebugState().getHook());
	}

	@Test
	public void yieldingFromLineHookSuspendsAndResumes() throws Exception {
		LuaState state = new LuaState();
		CoreLibraries.standardGlobals(state);
		LuaClosure closure = compile(state, "local x = 1\nx = x + 1\nreturn x");
		LuaThread thread = new LuaThread(state, closure);

		List<Integer> lines = new ArrayList<>();
		DebugHook hook = new DebugHook() {
			private boolean yielded;

			@Override
			public void onLine(LuaState state, DebugState ds, DebugFrame frame, int newLine) throws UnwindThrowable {
				lines.add(newLine);
				if (!yielded) {
					yielded = true;
					throw UnwindThrowable.yield(ValueFactory.valueOf("hook:" + newLine));
				}
			}
		};
		thread.getDebugState().setHook(hook, false, true, false, 0);

		Varargs paused = LuaThread.run(thread, Constants.NONE);
		assertNotNull(paused);
		assertTrue(paused.first().checkString().startsWith("hook:"));
		assertEquals(LuaThread.Status.SUSPENDED, thread.getStatus());
		assertTrue(thread.isAlive());
		assertFalse(lines.isEmpty());

		Varargs result = LuaThread.run(thread, Constants.NONE);
		assertEquals(2, result.first().checkInteger());
		assertEquals(LuaThread.Status.DEAD, thread.getStatus());
	}

	@Test
	public void hookErrorPropagatesOutOfThread() throws Exception {
		LuaState state = new LuaState();
		CoreLibraries.standardGlobals(state);
		LuaClosure closure = compile(state, "local x = 1\nx = x + 1\nreturn x");
		LuaThread thread = new LuaThread(state, closure);

		DebugHook hook = new DebugHook() {
			private boolean failed;

			@Override
			public void onLine(LuaState state, DebugState ds, DebugFrame frame, int newLine) throws LuaError {
				if (!failed) {
					failed = true;
					throw new LuaError("hook boom");
				}
			}
		};
		thread.getDebugState().setHook(hook, false, true, false, 0);

		LuaError error = assertThrows(LuaError.class, () -> LuaThread.run(thread, Constants.NONE));
		assertTrue(error.getMessage().contains("hook boom"));
		assertEquals(LuaThread.Status.DEAD, thread.getStatus());
	}
}
