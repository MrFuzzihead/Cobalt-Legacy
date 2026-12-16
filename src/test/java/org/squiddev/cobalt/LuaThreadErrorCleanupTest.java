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
import org.squiddev.cobalt.debug.DebugHelpers;
import org.squiddev.cobalt.debug.DebugState;
import org.squiddev.cobalt.function.LuaClosure;
import org.squiddev.cobalt.function.LuaFunction;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class LuaThreadErrorCleanupTest {
	private static LuaClosure compile(LuaState state, String source) throws CompileException, LuaError {
		return LoadState.load(state, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "=thread-error", state.globals());
	}

	@Test
	public void uncaughtThreadErrorRetainsTracebackButClosesUpvaluesAndRejectsReuse() throws Exception {
		LuaState state = new LuaState();
		CoreLibraries.debugGlobals(state);
		LuaClosure chunk = compile(state, """
			local x = 41
			G = function() return x + 1 end
			error("boom")
			""");
		LuaThread thread = new LuaThread(state, chunk);

		LuaError error = assertThrows(LuaError.class, () -> LuaThread.run(thread, Constants.NONE));
		assertTrue(error.getMessage().contains("boom"));
		assertTrue(error.getMessage().contains("stack traceback:"));
		assertEquals(LuaThread.Status.DEAD, thread.getStatus());
		assertFalse(thread.isAlive());

		// Dead coroutine frames are intentionally retained so debug.traceback can inspect them.
		DebugState debug = thread.getDebugState();
		DebugFrame top = debug.getStack();
		assertNotNull(top);
		assertNotNull(top.func);
		String traceback = DebugHelpers.traceback(thread, 0);
		assertTrue(traceback.contains("stack traceback:"));

		// Error death closes upvalues, keeping captured values usable after the stack is gone.
		LuaValue globalG = state.globals().rawget(ValueFactory.valueOf("G"));
		LuaFunction closure = globalG.checkFunction();
		Varargs callResult = LuaThread.runMain(state, closure);
		assertEquals(42, callResult.first().checkInteger());

		// A dead errored thread cannot be resumed again.
		state.globals().rawset(ValueFactory.valueOf("deadThread"), thread);
		Varargs resumeResult = LuaThread.runMain(
			state,
			compile(state, "local ok, err = coroutine.resume(deadThread); return ok, err")
		);
		assertFalse(resumeResult.arg(1).toBoolean());
		assertTrue(resumeResult.arg(2).checkString().contains("cannot resume dead coroutine"));
	}
}
