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
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package org.squiddev.cobalt.function;

import org.squiddev.cobalt.*;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.compiler.LuaC;
import org.squiddev.cobalt.debug.DebugState;
import org.squiddev.cobalt.debug.Upvalue;

import java.io.InputStream;

import static org.squiddev.cobalt.debug.DebugFrame.*;
import static org.squiddev.cobalt.function.LuaInterpreter.execute;

/**
 * Extension of {@link LuaFunction} which executes Lua bytecode.
 * <p>
 * A {@link LuaInterpretedFunction} combines a {@link Prototype} with upvalues, the first of which holds the
 * function's environment.
 * <p>
 * Instances are created by:
 * <ul>
 * <li>Loading a chunk via {@link LoadState#load(LuaState, InputStream, String, LuaValue)}, which returns a
 * {@link LuaClosure}</li>
 * <li>Applying {@link LoadState#interpretedFunction(Prototype, LuaValue)} to a compiled prototype</li>
 * <li>The {@code OP_CLOSURE} bytecode instruction during execution</li>
 * </ul>
 * <p>
 * For example, compiling a prototype and creating an interpreted closure from it:
 * <pre>{@code
 * Prototype p = LuaC.compile(state, in, "script.lua");
 * LuaClosure f = LoadState.interpretedFunction(p, state.globals());
 * }</pre>
 * <p>
 * A loaded closure can be run on the main thread, or invoked through {@link Dispatch} from suspendable code:
 * <pre>{@code
 * Varargs result = LuaThread.runMain(state, f);
 * Varargs result2 = Dispatch.invoke(state, f, args);
 * }</pre>
 * <p>
 * Because {@link LuaInterpretedFunction} is a {@link LuaFunction} and therefore a {@link LuaValue}, it can be
 * called with {@link Dispatch#call(LuaState, LuaValue)} and the other {@link Dispatch} overloads.
 *
 * @see LuaValue
 * @see LuaFunction
 * @see LoadState
 * @see LuaC
 */
public final class LuaInterpretedFunction extends LuaClosure implements Resumable<Object> {
	private static final Upvalue[] NO_UPVALUES = new Upvalue[0];

	final Prototype p;
	/** The closure's upvalues. */
	public final Upvalue[] upvalues;

	/**
	 * Supply the initial environment
	 *
	 * @param p The prototype to run
	 */
	public LuaInterpretedFunction(Prototype p) {
		this.p = p;
		this.upvalues = p.upvalues() > 0 ? new Upvalue[p.upvalues()] : NO_UPVALUES;
	}

	/**
	 * Initialize all upvalues of this closure to {@code nil}.
	 */
	public void nilUpvalues() {
		int nups = p.upvalues();
		if (nups > 0) {
			Upvalue[] upvalues = this.upvalues;
			for (int i = 0; i < nups; i++) {
				upvalues[i] = new Upvalue(Constants.NIL);
			}
		}
	}

	@Override
	public Upvalue getUpvalue(int i) {
		return upvalues[i];
	}

	@Override
	public void setUpvalue(int i, Upvalue upvalue) {
		upvalues[i] = upvalue;
	}

	@Override
	public Prototype getPrototype() {
		return p;
	}

	@Override
	public Varargs resume(LuaState state, Object object, Varargs value) throws LuaError, UnwindThrowable {
		DebugState ds = DebugState.get(state);
		var frame = ds.getStackUnsafe();

		if ((frame.flags & (FLAG_ANY_HOOK | FLAG_INTERRUPTED)) != 0) {
			// We're resuming in from a hook
			assert ds.inhook || (frame.flags & FLAG_INTERRUPTED) != 0;

			if ((frame.flags & FLAG_INTERRUPTED) != 0) {
				// This occurs when the insn/line debug hook yield, we continue execution, and then we suspend instead.
				// In this case, we just clear the flag and then resume execution - like with the insn/line hook,
				// everything else should be handled by the interpreter.
				frame.flags &= ~FLAG_INTERRUPTED;
			} else if ((frame.flags & (FLAG_INSN_HOOK | FLAG_LINE_HOOK)) != 0) {
				// Yielded within instruction hook, do nothing - we'll handle this inside the interpreter.
			} else {
				throw new AssertionError("Incorrect debug flag set");
			}
		} else {
			LuaInterpreter.resume(state, frame, this, value);
		}

		return execute(state, frame, this);
	}
}
