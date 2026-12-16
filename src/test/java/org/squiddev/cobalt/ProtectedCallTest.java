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
import org.squiddev.cobalt.debug.DebugState;
import org.squiddev.cobalt.function.LuaClosure;
import org.squiddev.cobalt.function.RegisteredFunction;
import org.squiddev.cobalt.function.ResumableVarArgFunction;
import org.squiddev.cobalt.lib.CoreLibraries;
import org.squiddev.cobalt.unwind.SuspendedFunction;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.squiddev.cobalt.debug.DebugFrame.FLAG_YPCALL;

public class ProtectedCallTest {
	private static final class Context {
		final LuaState state = new LuaState();
		final LuaThread thread;
		final DebugState debug;
		final DebugFrame frame;

		Context() throws LuaError {
			thread = state.getMainThread();
			debug = thread.getDebugState();
			frame = debug.pushInfo();
		}
	}

	private static LuaClosure compile(LuaState state, String source) throws CompileException, LuaError {
		return LoadState.load(state, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "=pcall-test", state.globals());
	}

	private static LuaValue compileFunction(LuaState state, String functionSource) throws CompileException, LuaError {
		LuaClosure chunk = compile(state, "return " + functionSource);
		return LuaThread.runMain(state, chunk).first();
	}

	private static SuspendedFunction<Varargs> yieldingTask(Varargs resumedResult) {
		return new SuspendedFunction<>() {
			@Override
			public Varargs call(LuaState state) throws UnwindThrowable {
				throw UnwindThrowable.yield(ValueFactory.valueOf("paused"));
			}

			@Override
			public Varargs resume(Varargs args) {
				return resumedResult;
			}
		};
	}

	@Test
	public void applySuccessRestoresStateAndConvertsResult() throws Throwable {
		Context ctx = new Context();
		LuaValue previousError = ValueFactory.valueOf("previous");
		ctx.thread.setErrorFunc(previousError);

		Varargs values = ValueFactory.varargsOf(ValueFactory.valueOf(1), ValueFactory.valueOf(2));
		ProtectedCall call = new ProtectedCall(ctx.frame, ValueFactory.valueOf("unused"));
		ProtectedCall.Result result = call.apply(ctx.state, new SuspendedFunction<>() {
			@Override
			public Varargs call(LuaState state) {
				return values;
			}

			@Override
			public Varargs resume(Varargs args) {
				return args;
			}
		});

		assertTrue(result.isSuccess());
		assertEquals(2, result.result().count());
		assertEquals(1, result.result().arg(1).checkInteger());
		assertEquals(2, result.result().arg(2).checkInteger());

		Varargs boolAndResult = result.asBoolAndResult();
		assertEquals(3, boolAndResult.count());
		assertTrue(boolAndResult.arg(1).toBoolean());
		assertEquals(1, boolAndResult.arg(2).checkInteger());
		assertEquals(2, boolAndResult.arg(3).checkInteger());

		Varargs resultOrFailure = result.asResultOrFailure();
		assertEquals(2, resultOrFailure.count());
		assertEquals(1, resultOrFailure.arg(1).checkInteger());
		assertEquals(2, resultOrFailure.arg(2).checkInteger());

		assertEquals(0, ctx.frame.flags & FLAG_YPCALL);
		assertSame(previousError, ctx.thread.getErrorFunc());
		assertSame(ctx.frame, ctx.debug.getStack());
	}

	@Test
	public void applyFailureRunsHandlerAndCleansUp() throws Throwable {
		Context ctx = new Context();
		LuaValue previousError = ValueFactory.valueOf("previous");
		ctx.thread.setErrorFunc(previousError);
		LuaValue handler = compileFunction(ctx.state, "function(e) return 'handled:' .. e end");

		ProtectedCall call = new ProtectedCall(ctx.frame, handler);
		ProtectedCall.Result result = call.apply(ctx.state, new SuspendedFunction<>() {
			@Override
			public Varargs call(LuaState state) throws LuaError {
				throw new LuaError("boom");
			}

			@Override
			public Varargs resume(Varargs args) {
				return args;
			}
		});

		assertFalse(result.isSuccess());
		assertEquals("handled:boom", result.result().first().checkString());

		Varargs boolAndResult = result.asBoolAndResult();
		assertEquals(2, boolAndResult.count());
		assertFalse(boolAndResult.arg(1).toBoolean());
		assertEquals("handled:boom", boolAndResult.arg(2).checkString());

		Varargs resultOrFailure = result.asResultOrFailure();
		assertEquals(2, resultOrFailure.count());
		assertTrue(resultOrFailure.arg(1).isNil());
		assertEquals("handled:boom", resultOrFailure.arg(2).checkString());

		assertEquals(0, ctx.frame.flags & FLAG_YPCALL);
		assertSame(previousError, ctx.thread.getErrorFunc());
		assertSame(ctx.frame, ctx.debug.getStack());
	}

	@Test
	public void errorInHandlerReturnsErrorInHandling() throws Throwable {
		Context ctx = new Context();
		AtomicInteger handlerCalls = new AtomicInteger();
		LuaValue handler = RegisteredFunction.ofV("bad-handler", (state, args) -> {
			handlerCalls.incrementAndGet();
			throw new LuaError("handler exploded");
		}).create();

		ProtectedCall call = new ProtectedCall(ctx.frame, handler);
		ProtectedCall.Result result = call.apply(ctx.state, new SuspendedFunction<>() {
			@Override
			public Varargs call(LuaState state) throws LuaError {
				throw new LuaError("original");
			}

			@Override
			public Varargs resume(Varargs args) {
				return args;
			}
		});

		assertFalse(result.isSuccess());
		assertEquals("error in error handling", result.result().first().checkString());
		assertEquals(1, handlerCalls.get());
		assertEquals(0, ctx.frame.flags & FLAG_YPCALL);
		assertSame(ctx.frame, ctx.debug.getStack());
	}

	@Test
	public void nestedProtectedCallIsRejected() throws Throwable {
		Context ctx = new Context();
		ctx.frame.flags |= FLAG_YPCALL;
		ProtectedCall call = new ProtectedCall(ctx.frame, null);
		assertThrows(IllegalStateException.class, () -> call.apply(ctx.state, yieldingTask(Constants.NONE)));
		ctx.frame.flags &= ~FLAG_YPCALL;

		ProtectedCall first = new ProtectedCall(ctx.frame, null);
		assertThrows(UnwindThrowable.class, () -> first.apply(ctx.state, yieldingTask(Constants.NONE)));
		assertTrue((ctx.frame.flags & FLAG_YPCALL) != 0);

		ProtectedCall second = new ProtectedCall(ctx.frame, null);
		assertThrows(IllegalStateException.class, () -> second.apply(ctx.state, yieldingTask(Constants.NONE)));
	}

	@Test
	public void yieldingTaskResumesToSuccessAndError() throws Throwable {
		Context success = new Context();
		LuaValue previous = ValueFactory.valueOf("previous");
		success.thread.setErrorFunc(previous);
		ProtectedCall successCall = new ProtectedCall(success.frame, null);
		assertThrows(UnwindThrowable.class, () -> successCall.apply(success.state, new SuspendedFunction<>() {
			@Override
			public Varargs call(LuaState state) throws UnwindThrowable {
				throw UnwindThrowable.yield(Constants.NONE);
			}

			@Override
			public Varargs resume(Varargs args) throws LuaError {
				assertEquals("resumed", args.first().checkString());
				return ValueFactory.varargsOf(ValueFactory.valueOf("done"), args.first());
			}
		}));
		assertTrue((success.frame.flags & FLAG_YPCALL) != 0);
		assertNull(success.thread.getErrorFunc());

		ProtectedCall.Result result = successCall.resume(success.state, ValueFactory.valueOf("resumed"));
		assertTrue(result.isSuccess());
		assertEquals("done", result.result().arg(1).checkString());
		assertEquals("resumed", result.result().arg(2).checkString());
		assertEquals(0, success.frame.flags & FLAG_YPCALL);
		assertSame(previous, success.thread.getErrorFunc());
		assertSame(success.frame, success.debug.getStack());

		Context failure = new Context();
		LuaValue handler = compileFunction(failure.state, "function(e) return 'handled:' .. e end");
		ProtectedCall failingCall = new ProtectedCall(failure.frame, handler);
		assertThrows(UnwindThrowable.class, () -> failingCall.apply(failure.state, new SuspendedFunction<>() {
			@Override
			public Varargs call(LuaState state) throws UnwindThrowable {
				throw UnwindThrowable.yield(Constants.NONE);
			}

			@Override
			public Varargs resume(Varargs args) throws LuaError {
				throw new LuaError("resume boom");
			}
		}));
		assertTrue((failure.frame.flags & FLAG_YPCALL) != 0);

		ProtectedCall.Result failed = failingCall.resume(failure.state, Constants.NONE);
		assertFalse(failed.isSuccess());
		assertEquals("handled:resume boom", failed.result().first().checkString());
		assertEquals(0, failure.frame.flags & FLAG_YPCALL);
		assertSame(failure.frame, failure.debug.getStack());
	}

	@Test
	public void errorHandlerYieldThenResumeErrorReusesErrorState() throws Throwable {
		Context ctx = new Context();
		AtomicInteger invokes = new AtomicInteger();
		ResumableVarArgFunction<Void> yieldingHandler = new ResumableVarArgFunction<>() {
			@Override
			protected Varargs invoke(LuaState state, DebugFrame di, Varargs args) throws UnwindThrowable {
				invokes.incrementAndGet();
				throw UnwindThrowable.yield(args);
			}

			@Override
			public Varargs resume(LuaState state, Void object, Varargs value) {
				return value;
			}
		};

		ProtectedCall call = new ProtectedCall(ctx.frame, yieldingHandler);
		assertThrows(UnwindThrowable.class, () -> call.apply(ctx.state, new SuspendedFunction<>() {
			@Override
			public Varargs call(LuaState state) throws LuaError {
				throw new LuaError("first failure");
			}

			@Override
			public Varargs resume(Varargs args) {
				return args;
			}
		}));
		assertEquals(1, invokes.get());

		ProtectedCall.Result result = call.resumeError(ctx.state, new LuaError("second failure"));
		assertFalse(result.isSuccess());
		assertEquals("error in error handling", result.result().first().checkString());
		assertEquals(1, invokes.get());
		assertEquals(0, ctx.frame.flags & FLAG_YPCALL);
		assertSame(ctx.frame, ctx.debug.getStack());
	}

	@Test
	public void failedTaskPopsExtraDebugFrames() throws Throwable {
		Context ctx = new Context();
		ProtectedCall call = new ProtectedCall(ctx.frame, null);
		ProtectedCall.Result result = call.apply(ctx.state, new SuspendedFunction<>() {
			@Override
			public Varargs call(LuaState state) throws LuaError {
				DebugState debug = DebugState.get(state);
				DebugFrame extra = debug.pushInfo();
				extra.func = RegisteredFunction.ofV("extra", (s, args) -> Constants.NONE).create();
				throw new LuaError("task failed");
			}

			@Override
			public Varargs resume(Varargs args) {
				return args;
			}
		});

		assertFalse(result.isSuccess());
		assertTrue(result.result().first().checkString().contains("task failed"));
		assertSame(ctx.frame, ctx.debug.getStack());
		assertNull(ctx.debug.getFrame(1));
		assertEquals(0, ctx.frame.flags & FLAG_YPCALL);
	}

	@Test
	public void applyWithLuaClosuresSucceedsAndFails() throws Throwable {
		Context ctx = new Context();
		CoreLibraries.standardGlobals(ctx.state);

		LuaClosure success = compile(ctx.state, "return 1 + 2");
		ProtectedCall successCall = new ProtectedCall(ctx.frame, null);
		ProtectedCall.Result successResult = successCall.apply(ctx.state, success, Constants.NONE);
		assertTrue(successResult.isSuccess());
		assertEquals(3, successResult.result().first().checkInteger());
		assertSame(ctx.frame, ctx.debug.getStack());

		LuaClosure failure = compile(ctx.state, "error('lua boom')");
		ProtectedCall failureCall = new ProtectedCall(ctx.frame, null);
		ProtectedCall.Result failureResult = failureCall.apply(ctx.state, failure, Constants.NONE);
		assertFalse(failureResult.isSuccess());
		assertTrue(failureResult.result().first().checkString().contains("lua boom"));
		assertSame(ctx.frame, ctx.debug.getStack());
	}
}
