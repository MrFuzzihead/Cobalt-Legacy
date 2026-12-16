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
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package org.squiddev.cobalt;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.compiler.LuaC;
import org.squiddev.cobalt.debug.DebugFrame;
import org.squiddev.cobalt.function.LocalVariable;
import org.squiddev.cobalt.function.LuaInterpretedFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.squiddev.cobalt.ValueFactory.valueOf;

public class OperationHelperTest {
	private static final LuaString SOURCE = LuaString.valueOf("=test");
	private static final LuaString SHORT_SOURCE = LuaString.valueOf("test");

	private static Prototype prototype(int[] code, int maxStackSize, String... locals) {
		LocalVariable[] variables = new LocalVariable[locals.length];
		for (int i = 0; i < locals.length; i++) {
			variables[i] = new LocalVariable(LuaString.valueOf(locals[i]), 0, 1);
		}

		return new Prototype(
			SOURCE, SHORT_SOURCE,
			new LuaValue[0], code, new Prototype[0], 0, false, maxStackSize,
			new Prototype.UpvalueInfo[0], 0, 0, new int[0], new int[0], variables
		);
	}

	private static DebugFrame pushFrame(LuaState state, Prototype prototype, LuaValue[] stack) throws LuaError {
		DebugFrame frame = state.getCurrentThread().getDebugState().pushInfo();
		LuaInterpretedFunction closure = new LuaInterpretedFunction(prototype);
		frame.func = closure;
		frame.closure = closure;
		frame.stack = stack;
		frame.pc = 0;
		return frame;
	}

	private static LuaError arithmeticError(LuaState state, LuaValue left, LuaValue right) {
		return assertThrows(LuaError.class, () -> OperationHelper.add(state, left, right));
	}

	private static LuaError unaryError(LuaState state, LuaValue value) {
		return assertThrows(LuaError.class, () -> OperationHelper.neg(state, value));
	}

	@Test
	public void arithmeticErrorNamesLeftAndRightOperands() throws LuaError {
		int code = LuaC.CREATE_ABC(Lua.OP_ADD, 0, 0, 1);

		LuaState leftState = new LuaState();
		pushFrame(leftState, prototype(new int[]{code}, 2, "lhs", "rhs"), new LuaValue[]{Constants.NIL, valueOf(1)});
		assertEquals("attempt to perform arithmetic on local 'lhs' (a nil value)", arithmeticError(leftState, Constants.NIL, valueOf(1)).getMessage());

		LuaState rightState = new LuaState();
		pushFrame(rightState, prototype(new int[]{code}, 2, "lhs", "rhs"), new LuaValue[]{valueOf(1), Constants.NIL});
		assertEquals("attempt to perform arithmetic on local 'rhs' (a nil value)", arithmeticError(rightState, valueOf(1), Constants.NIL).getMessage());
	}

	@Test
	public void unaryErrorsNameOperandRegister() throws LuaError {
		LuaState negState = new LuaState();
		pushFrame(negState, prototype(new int[]{LuaC.CREATE_ABC(Lua.OP_UNM, 0, 1, 0)}, 2, "unused", "operand"), new LuaValue[]{valueOf(1), Constants.NIL});
		assertEquals("attempt to perform arithmetic on local 'operand' (a nil value)", unaryError(negState, Constants.NIL).getMessage());

		LuaState lengthState = new LuaState();
		pushFrame(lengthState, prototype(new int[]{LuaC.CREATE_ABC(Lua.OP_LEN, 0, 0, 0)}, 1, "value"), new LuaValue[]{Constants.NIL});
		assertEquals(
			"attempt to get length of local 'value' (a nil value)",
			assertThrows(LuaError.class, () -> OperationHelper.length(lengthState, Constants.NIL)).getMessage()
		);
	}

	@Test
	public void outOfBoundsProgramCounterFallsBack() throws LuaError {
		int[] code = {LuaC.CREATE_ABC(Lua.OP_ADD, 0, 0, 1)};

		for (int pc : new int[]{code.length, -1}) {
			LuaState state = new LuaState();
			DebugFrame frame = pushFrame(state, prototype(code, 2, "lhs", "rhs"), new LuaValue[]{Constants.NIL, valueOf(1)});
			frame.pc = pc;
			assertEquals("attempt to perform arithmetic on a nil value", arithmeticError(state, Constants.NIL, valueOf(1)).getMessage());

			LuaState unaryState = new LuaState();
			DebugFrame unaryFrame = pushFrame(unaryState, prototype(code, 2, "lhs", "rhs"), new LuaValue[]{Constants.NIL, valueOf(1)});
			unaryFrame.pc = pc;
			assertEquals("attempt to perform arithmetic on a nil value", unaryError(unaryState, Constants.NIL).getMessage());
		}
	}

	@Test
	public void nonArithmeticOpcodeFallsBack() throws LuaError {
		LuaState arithmeticState = new LuaState();
		pushFrame(
			arithmeticState,
			prototype(new int[]{LuaC.CREATE_ABC(Lua.OP_MOVE, 0, 0, 1)}, 2, "lhs", "rhs"),
			new LuaValue[]{Constants.NIL, valueOf(1)}
		);
		assertEquals("attempt to perform arithmetic on a nil value", arithmeticError(arithmeticState, Constants.NIL, valueOf(1)).getMessage());

		LuaState unaryState = new LuaState();
		pushFrame(
			unaryState,
			prototype(new int[]{LuaC.CREATE_ABC(Lua.OP_ADD, 0, 0, 1)}, 2, "lhs", "rhs"),
			new LuaValue[]{Constants.NIL, valueOf(1)}
		);
		assertEquals("attempt to perform arithmetic on a nil value", unaryError(unaryState, Constants.NIL).getMessage());
	}

	@Test
	public void missingFrameOrClosureFallsBack() throws LuaError {
		LuaState noFrameState = new LuaState();
		assertEquals("attempt to perform arithmetic on a nil value", arithmeticError(noFrameState, Constants.NIL, valueOf(1)).getMessage());
		assertEquals("attempt to perform arithmetic on a nil value", unaryError(noFrameState, Constants.NIL).getMessage());

		LuaState noClosureState = new LuaState();
		DebugFrame frame = noClosureState.getCurrentThread().getDebugState().pushInfo();
		frame.pc = 0;
		assertEquals("attempt to perform arithmetic on a nil value", arithmeticError(noClosureState, Constants.NIL, valueOf(1)).getMessage());
		assertEquals("attempt to perform arithmetic on a nil value", unaryError(noClosureState, Constants.NIL).getMessage());
	}
}
