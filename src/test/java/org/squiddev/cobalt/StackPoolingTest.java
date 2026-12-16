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
import org.squiddev.cobalt.function.LuaClosure;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class StackPoolingTest {
	private static LuaClosure compile(LuaState state, String source) throws CompileException, LuaError {
		return LoadState.load(state, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "=stack-pooling", state.globals());
	}

	private static Varargs run(LuaState state, String source) throws CompileException, LuaError {
		return LuaThread.runMain(state, compile(state, source));
	}

	private static void assertAllNil(LuaValue[] stack) {
		for (int i = 0; i < stack.length; i++) {
			assertTrue(stack[i].isNil(), "Stack slot " + i + " was not cleared to nil");
		}
	}

	private static boolean containsInteger(LuaValue[] stack, int expected) {
		for (LuaValue value : stack) {
			if (value instanceof LuaInteger integer && integer.intValue() == expected) return true;
		}
		return false;
	}

	@Test
	public void closedStacksAreClearedAndReused() throws Exception {
		LuaState state = new LuaState();
		List<LuaValue[]> onCall = new ArrayList<>();
		List<LuaValue[]> onReturn = new ArrayList<>();
		List<Integer> nonNilOnReturn = new ArrayList<>();
		state.getMainThread().getDebugState().setHook(new DebugHook() {
			@Override
			public void onCall(LuaState state, DebugState ds, DebugFrame frame) {
				onCall.add(frame.stack);
			}

			@Override
			public void onReturn(LuaState state, DebugState ds, DebugFrame frame) {
				onReturn.add(frame.stack);
				int nonNil = 0;
				for (LuaValue value : frame.stack) {
					if (!value.isNil()) nonNil++;
				}
				nonNilOnReturn.add(nonNil);
			}
		}, true, false, true, 0);

		LuaClosure closure = compile(state, "local a, b, c = 1, 'two', true; return a");

		Varargs result = LuaThread.runMain(state, closure);
		assertEquals(1, result.first().checkInteger());
		assertEquals(1, onCall.size());
		assertEquals(1, onReturn.size());

		LuaValue[] stack = onCall.get(0);
		assertSame(stack, onReturn.get(0));
		LuaValue[] firstStack = stack;

		// The return hook observes the live stack before it is released.
		assertTrue(nonNilOnReturn.get(0) > 0, "Return hook should observe live stack values");

		// After the normal pop, every slot (including unused/hidden slots) must be cleared.
		assertAllNil(firstStack);

		onCall.clear();
		onReturn.clear();
		nonNilOnReturn.clear();
		LuaThread.runMain(state, closure);
		assertEquals(1, onCall.size());
		assertEquals(1, onReturn.size());
		assertSame(firstStack, onCall.get(0), "Same-length stack should be reused");
		assertAllNil(onCall.get(0));
		assertTrue(nonNilOnReturn.get(0) > 0);
		assertAllNil(firstStack);
	}

	@Test
	public void recursiveTailVarargAndUpvalueCallsRemainCorrect() throws Exception {
		LuaState state = new LuaState();
		Varargs result = run(state, """
			local function fib(n)
				if n < 2 then return n end
				return fib(n - 1) + fib(n - 2)
			end
			local function sum(n, acc)
				if n == 0 then return acc end
				return sum(n - 1, acc + n)
			end
			local function varfn(...)
				local a, b, c = ...
				return (a or 0) + (b or 0) + (c or 0)
			end
			local function tailCapture()
				local x = 88
				return (function() return x end)()
			end
			for _ = 1, 100 do
				if fib(10) ~= 55 then return false, "fib" end
				if sum(100, 0) ~= 5050 then return false, "sum" end
				if varfn(1, 2, 3) ~= 6 then return false, "varargs" end
				if varfn(4) ~= 4 then return false, "partial varargs" end
				if tailCapture() ~= 88 then return false, "upvalue" end
			end
			return true, tailCapture()
			""");

		assertTrue(result.arg(1).toBoolean());
		assertEquals(88, result.arg(2).checkInteger());
	}

	@Test
	public void suspendedCoroutineStacksSurviveRepeatedYields() throws Exception {
		LuaState state = new LuaState();
		CoreLibraries.standardGlobals(state);
		Varargs result = run(state, """
			local co = coroutine.create(function(a, b)
				local total = a + b
				for i = 1, 20 do
					total = total + coroutine.yield(i)
				end
				return total
			end)
			local ok, value = coroutine.resume(co, 10, 20)
			local sum = 0
			while coroutine.status(co) ~= "dead" do
				sum = sum + value
				ok, value = coroutine.resume(co, 1)
			end
			return sum, value, ok
			""");

		assertEquals(210, result.arg(1).checkInteger());
		assertEquals(50, result.arg(2).checkInteger());
		assertTrue(result.arg(3).toBoolean());
	}

	@Test
	public void erroredCoroutineStacksAreNotRecycled() throws Exception {
		LuaState state = new LuaState();
		CoreLibraries.standardGlobals(state);

		LuaClosure failing = compile(state, "local secret = 123456; error('boom')");
		LuaThread thread = new LuaThread(state, failing);
		assertThrows(LuaError.class, () -> LuaThread.run(thread, Constants.NONE));

		DebugState debug = thread.getDebugState();
		DebugFrame retainedFrame = null;
		LuaValue[] retained = null;
		for (int i = 0; ; i++) {
			DebugFrame frame = debug.getFrame(i);
			if (frame == null) break;
			if (frame.stack != null) {
				retainedFrame = frame;
				retained = frame.stack;
				break;
			}
		}
		assertNotNull(retainedFrame);
		assertNotNull(retained);
		assertTrue(containsInteger(retained, 123456));

		LuaClosure succeeding = compile(state, "local secret = 654321; return secret");
		for (int i = 0; i < 50; i++) {
			assertEquals(654321, LuaThread.runMain(state, succeeding).first().checkInteger());
		}

		assertSame(retained, retainedFrame.stack);
		assertTrue(containsInteger(retained, 123456));
	}

	@Test
	public void statesDoNotObserveUnclearedStackValues() throws Exception {
		LuaState first = new LuaState();
		List<LuaValue[]> firstReturn = new ArrayList<>();
		first.getMainThread().getDebugState().setHook(new DebugHook() {
			@Override
			public void onReturn(LuaState state, DebugState ds, DebugFrame frame) {
				firstReturn.add(frame.stack);
			}
		}, false, false, true, 0);

		Varargs firstResult = LuaThread.runMain(first, compile(first, "local secret = 'first-secret'; return secret"));
		assertEquals("first-secret", firstResult.first().checkString().toString());
		assertEquals(1, firstReturn.size());
		LuaValue[] firstStack = firstReturn.get(0);
		assertAllNil(firstStack);

		LuaState second = new LuaState();
		List<LuaValue[]> secondCall = new ArrayList<>();
		second.getMainThread().getDebugState().setHook(new DebugHook() {
			@Override
			public void onCall(LuaState state, DebugState ds, DebugFrame frame) {
				secondCall.add(frame.stack);
			}
		}, true, false, false, 0);

		Varargs secondResult = LuaThread.runMain(second, compile(second, "local secret = 'second-secret'; return secret"));
		assertEquals("second-secret", secondResult.first().checkString().toString());
		assertEquals(1, secondCall.size());
		assertAllNil(secondCall.get(0));
	}
}
