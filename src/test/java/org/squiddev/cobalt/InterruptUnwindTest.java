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

import cc.tweaked.cobalt.internal.unwind.Pause;
import cc.tweaked.cobalt.internal.unwind.SuspendedAction;
import cc.tweaked.cobalt.internal.unwind.UnwindState;
import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.compiler.CompileException;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.debug.DebugFrame;
import org.squiddev.cobalt.debug.DebugHook;
import org.squiddev.cobalt.debug.DebugState;
import org.squiddev.cobalt.function.LuaClosure;
import org.squiddev.cobalt.function.RegisteredFunction;
import org.squiddev.cobalt.interrupt.InterruptAction;
import org.squiddev.cobalt.lib.CoreLibraries;
import org.squiddev.cobalt.unwind.SuspendedFunction;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class InterruptUnwindTest {
	private static LuaClosure compile(LuaState state, String source) throws CompileException, LuaError {
		return LoadState.load(state, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "=interrupt-test", state.globals());
	}

	@Test
	public void continueInterruptClearsFlagAndCallsHandler() throws Throwable {
		AtomicInteger calls = new AtomicInteger();
		LuaState state = LuaState.builder()
			.interruptHandler(() -> {
				calls.incrementAndGet();
				return InterruptAction.CONTINUE;
			})
			.build();

		assertFalse(state.isInterrupted());
		state.interrupt();
		assertTrue(state.isInterrupted());

		state.handleInterrupt();

		assertFalse(state.isInterrupted());
		assertEquals(1, calls.get());
	}

	@Test
	public void interruptWithoutHandlerIsRejected() {
		LuaState state = new LuaState();
		assertThrows(IllegalStateException.class, state::interrupt);
		assertFalse(state.isInterrupted());
	}

	@Test
	public void handlerErrorPropagatesAndClearsFlag() {
		LuaError expected = new LuaError("interrupt failed");
		LuaState state = LuaState.builder()
			.interruptHandler(() -> {
				throw expected;
			})
			.build();

		state.interrupt();
		LuaError thrown = assertThrows(LuaError.class, state::handleInterrupt);
		assertSame(expected, thrown);
		assertFalse(state.isInterrupted());

		state.interrupt();
		LuaError thrownWithoutYield = assertThrows(LuaError.class, state::handleInterruptWithoutYield);
		assertSame(expected, thrownWithoutYield);
		assertFalse(state.isInterrupted());
	}

	@Test
	public void handleInterruptWithoutYieldRearmsSuspend() throws LuaError {
		AtomicReference<InterruptAction> action = new AtomicReference<>(InterruptAction.SUSPEND);
		AtomicInteger calls = new AtomicInteger();
		LuaState state = LuaState.builder()
			.interruptHandler(() -> {
				calls.incrementAndGet();
				return action.get();
			})
			.build();

		state.interrupt();
		state.handleInterruptWithoutYield();
		assertTrue(state.isInterrupted());
		assertEquals(1, calls.get());

		action.set(InterruptAction.CONTINUE);
		state.handleInterruptWithoutYield();
		assertFalse(state.isInterrupted());
		assertEquals(2, calls.get());
	}

	@Test
	public void suspendWithActiveFrameMarksFrameAndResumes() throws Exception {
		AtomicInteger calls = new AtomicInteger();
		LuaState state = LuaState.builder()
			.interruptHandler(() -> calls.getAndIncrement() == 0 ? InterruptAction.SUSPEND : InterruptAction.CONTINUE)
			.build();
		CoreLibraries.standardGlobals(state);

		LuaClosure chunk = compile(state, "local x = 1\nx = x + 1\nreturn x");
		LuaThread thread = new LuaThread(state, chunk);
		state.interrupt();

		Varargs paused = LuaThread.run(thread, Constants.NONE);
		assertNull(paused);
		assertEquals(LuaThread.Status.SUSPENDED, thread.getStatus());
		assertTrue(thread.isAlive());
		assertEquals(1, calls.get());

		DebugFrame frame = thread.getDebugState().getStack();
		assertTrue(frame != null, "active frame should be retained while suspended");
		assertTrue((frame.flags & DebugFrame.FLAG_INTERRUPTED) != 0, "frame should be marked interrupted");

		Varargs result = LuaThread.run(thread, Constants.NONE);
		assertEquals(2, result.first().checkInteger());
		assertEquals(LuaThread.Status.DEAD, thread.getStatus());
		assertEquals(1, calls.get());
	}

	@Test
	public void interruptDuringDebugHookPropagatesHandlerError() throws Exception {
		AtomicInteger handlerCalls = new AtomicInteger();
		LuaState state = LuaState.builder()
			.interruptHandler(() -> {
				handlerCalls.incrementAndGet();
				throw new LuaError("interrupted during hook");
			})
			.build();
		CoreLibraries.standardGlobals(state);

		List<String> events = new ArrayList<>();
		state.getMainThread().getDebugState().setHook(new DebugHook() {
			@Override
			public void onLine(LuaState state, DebugState ds, DebugFrame frame, int newLine) {
				events.add("line:" + newLine);
				state.interrupt();
			}
		}, false, true, false, 0);

		LuaClosure chunk = compile(state, "local x = 1\nx = x + 1\nreturn x");
		LuaError error = assertThrows(LuaError.class, () -> LuaThread.runMain(state, chunk));

		assertTrue(error.getMessage().contains("interrupted during hook"));
		assertEquals(1, handlerCalls.get());
		assertFalse(state.isInterrupted());
		assertFalse(events.isEmpty());
	}

	@Test
	public void interruptActionContract() {
		assertEquals(2, InterruptAction.values().length);
		assertEquals(InterruptAction.CONTINUE, InterruptAction.valueOf("CONTINUE"));
		assertEquals(InterruptAction.SUSPEND, InterruptAction.valueOf("SUSPEND"));
	}

	@Test
	public void unwindThrowableYieldShapeAndGuards() throws LuaError {
		Varargs args = ValueFactory.varargsOf(ValueFactory.valueOf(1), ValueFactory.valueOf("x"));
		UnwindThrowable yield = UnwindThrowable.yield(args);

		assertTrue(yield.isYield());
		assertFalse(yield.isSuspend());
		assertEquals(2, yield.getArgs().count());
		assertEquals(1, yield.getArgs().arg(1).checkInteger());
		assertEquals("x", yield.getArgs().arg(2).checkString());
		assertThrows(IllegalStateException.class, yield::getThread);
		assertSame(yield, yield.fillInStackTrace());

		assertThrows(NullPointerException.class, () -> UnwindThrowable.yield(null));
	}

	@Test
	public void unwindThrowableSuspendShapeAndGuards() {
		UnwindThrowable suspend = UnwindThrowable.suspend();

		assertTrue(suspend.isSuspend());
		assertTrue(suspend.isYield());
		assertThrows(IllegalStateException.class, suspend::getArgs);
		assertThrows(IllegalStateException.class, suspend::getThread);
		assertSame(suspend, UnwindThrowable.suspend());
	}

	@Test
	public void unwindThrowableResumeShape() {
		LuaState state = new LuaState();
		LuaThread thread = new LuaThread(state);
		Varargs args = ValueFactory.varargsOf(ValueFactory.valueOf("resume"));

		UnwindThrowable resume = UnwindThrowable.resume(thread, args);

		assertFalse(resume.isSuspend());
		assertFalse(resume.isYield());
		assertSame(thread, resume.getThread());
		assertSame(args, resume.getArgs());
	}

	@Test
	public void pauseAndUnwindStateChain() {
		UnwindThrowable cause = UnwindThrowable.yield(Constants.NONE);
		UnwindState first = UnwindState.getOrCreate(null);
		assertSame(first, UnwindState.getOrCreate(first));

		Pause pause = new Pause(cause, first);
		assertSame(cause, pause.getCause());
		assertSame(first, pause.resumeAt);
		assertSame(first, pause.state);

		UnwindState second = new UnwindState();
		pause.pushState(second);
		assertSame(second, pause.state);
		assertSame(first, second.child);
	}

	@Test
	public void suspendedActionStubsRejectUntransformedCalls() {
		SuspendedAction<Varargs> action = () -> Constants.NONE;

		assertThrows(AssertionError.class, () -> SuspendedAction.run(null, action));
		assertThrows(AssertionError.class, () -> SuspendedAction.noYield(action));
		assertThrows(AssertionError.class, () -> SuspendedAction.toFunction(action));
	}

	@Test
	public void suspendedFunctionContract() throws LuaError, UnwindThrowable {
		Varargs initial = ValueFactory.varargsOf(ValueFactory.valueOf("initial"));
		Varargs resumed = ValueFactory.varargsOf(ValueFactory.valueOf("resumed"));

		SuspendedFunction<Varargs> function = new SuspendedFunction<>() {
			@Override
			public Varargs call(LuaState state) {
				return initial;
			}

			@Override
			public Varargs resume(Varargs args) {
				return args;
			}
		};

		LuaState state = new LuaState();
		assertSame(initial, function.call(state));
		assertSame(resumed, function.resume(resumed));
	}

	@Test
	public void nonResumableFunctionThrowsFromDebugStateResumeAndResumeError() throws LuaError {
		LuaState state = new LuaState();
		DebugState ds = state.getMainThread().getDebugState();
		DebugFrame frame = ds.pushInfo();

		NonResumableException nullFunction = assertThrows(NonResumableException.class, () -> ds.resume(frame, Constants.NONE));
		assertEquals("null", nullFunction.getMessage());

		frame.func = RegisteredFunction.ofV("not-resumable", (s, args) -> Constants.NONE).create();
		NonResumableException named = assertThrows(NonResumableException.class, () -> ds.resume(frame, Constants.NONE));
		assertEquals("not-resumable", named.getMessage());

		NonResumableException errorPath = assertThrows(NonResumableException.class, () -> ds.resumeError(frame, new LuaError("boom")));
		assertEquals("not-resumable", errorPath.getMessage());

		LuaError hookError = new LuaError("hook error");
		frame.flags |= DebugFrame.FLAG_ANY_HOOK;
		LuaError propagated = assertThrows(LuaError.class, () -> ds.resumeError(frame, hookError));
		assertSame(hookError, propagated);
	}

	@Test
	public void interruptHandlerExceptionIdentityIsPreservedByLuaThread() throws Exception {
		LuaState state = LuaState.builder()
			.interruptHandler(() -> {
				throw new LuaError("stop script");
			})
			.build();
		CoreLibraries.standardGlobals(state);

		LuaClosure chunk = compile(state, "local x = 1\nx = x + 1\nreturn x");
		state.interrupt();
		LuaError error = assertThrows(LuaError.class, () -> LuaThread.runMain(state, chunk));
		assertTrue(error.getMessage().contains("stop script"));
		assertFalse(state.isInterrupted());
	}
}
