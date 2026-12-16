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
import org.squiddev.cobalt.compiler.LuaBytecodeFormat;
import org.squiddev.cobalt.function.LuaFunction;
import org.squiddev.cobalt.function.RegisteredFunction;
import org.squiddev.cobalt.interrupt.InterruptAction;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class LuaStateIsolationTest {
	private static LuaFunction function(String name) {
		return RegisteredFunction.ofV(name, (state, args) -> Constants.NONE).create();
	}

	private static Varargs run(LuaState state, String source) throws CompileException, LuaError {
		return LuaThread.runMain(
			state,
			LoadState.load(state, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "=isolation", state.globals())
		);
	}

	@Test
	public void globalsRegistriesAndMetatablesAreIndependent() throws LuaError, CompileException {
		LuaState first = LuaState.builder().build();
		LuaState second = LuaState.builder().build();
		CoreLibraries.debugGlobals(first);
		CoreLibraries.debugGlobals(second);

		assertNotSame(first.globals(), second.globals());
		first.globals().rawset(ValueFactory.valueOf("onlyFirst"), ValueFactory.valueOf(1));
		assertTrue(second.globals().rawget(ValueFactory.valueOf("onlyFirst")).isNil());
		assertEquals(1, first.globals().rawget(ValueFactory.valueOf("onlyFirst")).checkInteger());

		assertNotSame(first.registry().get(), second.registry().get());
		first.registry().get().rawset(ValueFactory.valueOf("key"), ValueFactory.valueOf("value"));
		assertTrue(second.registry().get().rawget(ValueFactory.valueOf("key")).isNil());

		assertNotNull(first.stringMetatable);
		assertNotNull(second.stringMetatable);
		assertNotSame(first.stringMetatable, second.stringMetatable);
		first.stringMetatable.rawset(ValueFactory.valueOf("marker"), ValueFactory.valueOf("first"));
		assertTrue(second.stringMetatable.rawget(ValueFactory.valueOf("marker")).isNil());

		LuaTable customMeta = new LuaTable();
		first.globals().rawset(ValueFactory.valueOf("table"), new LuaTable());
		first.nilMetatable = customMeta;
		assertNull(second.nilMetatable);

		assertEquals(2, run(first, "return 1 + 1").first().checkInteger());
		assertTrue(run(second, "return onlyFirst").first().isNil());
		assertEquals(3, run(second, "return 1 + 2").first().checkInteger());
	}

	@Test
	public void interruptsReportersAndBytecodeFormatAreIndependent() {
		LuaState first = LuaState.builder()
			.interruptHandler(() -> InterruptAction.CONTINUE)
			.errorReporter((error, message) -> {
			})
			.bytecodeFormat(LuaBytecodeFormat.instance())
			.build();
		LuaState second = LuaState.builder().build();

		assertSame(LuaBytecodeFormat.instance(), first.getBytecodeFormat());
		assertNull(second.getBytecodeFormat());
		assertNotNull(first.registry());
		assertNotSame(first.registry(), second.registry());

		first.interrupt();
		assertTrue(first.isInterrupted());
		assertFalse(second.isInterrupted());

		List<String> messages = new ArrayList<>();
		LuaState reporting = LuaState.builder()
			.errorReporter((error, message) -> messages.add(message.get()))
			.build();
		LuaState silent = LuaState.builder().build();
		reporting.reportInternalError(new IllegalStateException("first"), () -> "reporting message");
		silent.reportInternalError(new IllegalStateException("second"), () -> "silent message");
		assertEquals(List.of("reporting message"), messages);
		assertFalse(second.isInterrupted());
	}

	@Test
	public void threadsAndHooksAreIndependent() throws LuaError {
		LuaState first = LuaState.builder().build();
		LuaState second = LuaState.builder().build();
		CoreLibraries.debugGlobals(first);
		CoreLibraries.debugGlobals(second);

		assertNotSame(first.getMainThread(), second.getMainThread());
		assertNotSame(first.getMainThread().getDebugState(), second.getMainThread().getDebugState());

		var hook = new org.squiddev.cobalt.debug.DebugHook() {
		};
		first.getMainThread().getDebugState().setHook(hook, true, false, false, 0);
		assertSame(hook, first.getMainThread().getDebugState().getHook());
		assertNull(second.getMainThread().getDebugState().getHook());

		LuaThread child = new LuaThread(first, function("child"));
		child.setErrorFunc(ValueFactory.valueOf("first-error"));
		assertSame(hook, child.getDebugState().getHook());
		assertNull(second.getMainThread().getDebugState().getHook());
		assertNull(second.getMainThread().getErrorFunc());
	}
}
