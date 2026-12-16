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
import org.squiddev.cobalt.compiler.LuaC;
import org.squiddev.cobalt.debug.DebugFrame;
import org.squiddev.cobalt.function.LuaInterpretedFunction;
import org.squiddev.cobalt.function.LocalVariable;
import org.squiddev.cobalt.function.ResumableVarArgFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ResumeStateTest {
	private static final class YieldingConcat extends ResumableVarArgFunction<Void> {
		@Override
		protected Varargs invoke(LuaState state, DebugFrame di, Varargs args) throws LuaError, UnwindThrowable {
			return LuaThread.yield(state, Constants.NONE);
		}

		@Override
		public Varargs resume(LuaState state, Void object, Varargs value) {
			return ValueFactory.valueOf("ok");
		}
	}

	@Test
	public void concatResumeRestoresTop() throws LuaError {
		LuaState state = LuaState.builder().build();

		// A hand-built prototype: LOADK R1 "a"; CONCAT R0 R0 R1; RETURN R0 0.
		// The CONCAT yields in __concat, then the RETURN with B=0 observes di.top.
		Prototype prototype = new Prototype(
			LuaString.valueOf("=concat"), LuaString.valueOf("concat"),
			new LuaValue[]{LuaString.valueOf("a")},
			new int[]{
				LuaC.CREATE_ABx(Lua.OP_LOADK, 1, 0),
				LuaC.CREATE_ABC(Lua.OP_CONCAT, 0, 0, 1),
				LuaC.CREATE_ABC(Lua.OP_RETURN, 0, 0, 0),
			},
			new Prototype[0], 1, false, 2,
			new Prototype.UpvalueInfo[0], 0, 0, new int[0], new int[0], new LocalVariable[0]
		);

		LuaTable metatable = new LuaTable();
		metatable.rawset(Constants.CONCAT, new YieldingConcat());
		LuaTable value = new LuaTable();
		value.setMetatable(state, metatable);

		LuaThread thread = new LuaThread(state, new LuaInterpretedFunction(prototype));
		LuaThread.run(thread, value);
		assertTrue(thread.isAlive());
		assertEquals(LuaThread.Status.SUSPENDED, thread.getStatus());

		Varargs result = LuaThread.run(thread, Constants.NONE);
		assertEquals(0, result.count());
	}
}
