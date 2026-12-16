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
package org.squiddev.cobalt.compiler;


import cc.tweaked.cobalt.internal.unwind.AutoUnwind;
import cc.tweaked.cobalt.internal.unwind.SuspendedAction;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.squiddev.cobalt.*;
import org.squiddev.cobalt.compiler.LoadState.FunctionFactory;
import org.squiddev.cobalt.function.LuaClosure;

import java.io.IOException;
import java.io.InputStream;

import static org.squiddev.cobalt.ValueFactory.valueOf;
import static org.squiddev.cobalt.compiler.LoadState.checkMode;

/**
 * Compiler and bytecode reader for Lua.
 * <p>
 * Compiles Lua source files into a {@link Prototype} and reads binary chunks when the {@link LuaState} has a
 * {@link BytecodeFormat} configured. {@link LoadState} uses this class to obtain a prototype and then applies the
 * state's {@link FunctionFactory} (by default {@link LoadState#interpretedFunction(Prototype, LuaValue)}) to create
 * a {@link LuaClosure}.
 * <p>
 * For example:
 * <pre>{@code
 * LuaState state = LuaState.builder().build();
 * CoreLibraries.standardGlobals(state);
 * Prototype p = LuaC.compile(state, in, "main.lua");
 * LuaClosure chunk = LoadState.interpretedFunction(p, state.globals());
 * }</pre>
 *
 * @see FunctionFactory
 * @see LoadState
 * @see LuaState
 * @see Prototype
 */
public class LuaC {
	/** Maximum number of registers in a prototype. */
	public static final int MAXSTACK = 250;
	/** Maximum number of upvalues in a prototype. */
	public static final int LUAI_MAXUPVALUES = 60;
	/** Maximum number of local variables in a prototype. */
	public static final int LUAI_MAXVARS = 200;

	/**
	 * Set the opcode field of an instruction.
	 *
	 * @param i The instruction.
	 * @param o The opcode.
	 * @return The updated instruction.
	 */
	public static int SET_OPCODE(int i, int o) {
		return (i & ~Lua.MASK_OP) | ((o << Lua.POS_OP) & Lua.MASK_OP);
	}

	/**
	 * Set the A field of an instruction.
	 *
	 * @param i The instruction.
	 * @param u The new A value.
	 * @return The updated instruction.
	 */
	public static int SETARG_A(int i, int u) {
		return (i & ~Lua.MASK_A) | ((u << Lua.POS_A) & Lua.MASK_A);
	}

	/**
	 * Set the B field of an instruction.
	 *
	 * @param i The instruction.
	 * @param u The new B value.
	 * @return The updated instruction.
	 */
	public static int SETARG_B(int i, int u) {
		return (i & ~Lua.MASK_B) | ((u << Lua.POS_B) & Lua.MASK_B);
	}

	/**
	 * Set the C field of an instruction.
	 *
	 * @param i The instruction.
	 * @param u The new C value.
	 * @return The updated instruction.
	 */
	public static int SETARG_C(int i, int u) {
		return (i & ~Lua.MASK_C) | ((u << Lua.POS_C) & Lua.MASK_C);
	}

	/**
	 * Set the Bx field of an instruction.
	 *
	 * @param i The instruction.
	 * @param u The new Bx value.
	 * @return The updated instruction.
	 */
	public static int SETARG_Bx(int i, int u) {
		return (i & ~Lua.MASK_Bx) | ((u << Lua.POS_Bx) & Lua.MASK_Bx);
	}

	/**
	 * Set the signed Bx field of an instruction.
	 *
	 * @param i The instruction.
	 * @param u The new signed Bx value.
	 * @return The updated instruction.
	 */
	public static int SETARG_sBx(int i, int u) {
		return SETARG_Bx(i, u + Lua.MAXARG_sBx);
	}

	/**
	 * Create an ABC-format instruction.
	 *
	 * @param o The opcode.
	 * @param a The A operand.
	 * @param b The B operand.
	 * @param c The C operand.
	 * @return The instruction.
	 */
	public static int CREATE_ABC(int o, int a, int b, int c) {
		return ((o << Lua.POS_OP) & Lua.MASK_OP) |
			((a << Lua.POS_A) & Lua.MASK_A) |
			((b << Lua.POS_B) & Lua.MASK_B) |
			((c << Lua.POS_C) & Lua.MASK_C);
	}

	/**
	 * Create an ABx-format instruction.
	 *
	 * @param o  The opcode.
	 * @param a  The A operand.
	 * @param bc The Bx operand.
	 * @return The instruction.
	 */
	public static int CREATE_ABx(int o, int a, int bc) {
		return ((o << Lua.POS_OP) & Lua.MASK_OP) |
			((a << Lua.POS_A) & Lua.MASK_A) |
			((bc << Lua.POS_Bx) & Lua.MASK_Bx);
	}

	/**
	 * Create an Ax-format instruction.
	 *
	 * @param o The opcode.
	 * @param a The Ax operand.
	 * @return The instruction.
	 */
	public static int CREATE_Ax(int o, int a) {
		return ((o << Lua.POS_OP) & Lua.MASK_OP) |
			((a << Lua.POS_Ax) & Lua.MASK_Ax);
	}

	/**
	 * Reallocate an integer array, preserving as many elements as fit.
	 *
	 * @param v The old array, or {@code null}.
	 * @param n The new array size.
	 * @return The new array.
	 */
	public static int[] realloc(int[] v, int n) {
		int[] a = new int[n];
		if (v != null) System.arraycopy(v, 0, a, 0, Math.min(v.length, n));
		return a;
	}

	/**
	 * Reallocate a byte array, preserving as many elements as fit.
	 *
	 * @param v The old array, or {@code null}.
	 * @param n The new array size.
	 * @return The new array.
	 */
	public static byte[] realloc(byte[] v, int n) {
		byte[] a = new byte[n];
		if (v != null) System.arraycopy(v, 0, a, 0, Math.min(v.length, n));
		return a;
	}

	/**
	 * Reallocate a short array, preserving as many elements as fit.
	 *
	 * @param v The old array, or {@code null}.
	 * @param n The new array size.
	 * @return The new array.
	 */
	public static short[] realloc(short[] v, int n) {
		short[] a = new short[n];
		if (v != null) System.arraycopy(v, 0, a, 0, Math.min(v.length, n));
		return a;
	}

	private LuaC() {
	}

	/**
	 * Compile a prototype or load as a binary chunk
	 *
	 * @param state  The current Lua state.
	 * @param stream The stream to read
	 * @param name   Name of the chunk
	 * @return The compiled code
	 * @throws CompileException If there is a syntax error.
	 * @throws LuaError        If loading the chunk fails.
	 */
	public static Prototype compile(LuaState state, InputStream stream, String name) throws CompileException, LuaError {
		return compile(state, stream, valueOf(name));
	}

	/**
	 * Compile a prototype or load as a binary chunk.
	 *
	 * @param state  The current Lua state.
	 * @param stream The stream to read.
	 * @param name   Name of the chunk.
	 * @return The compiled code.
	 * @throws CompileException If there is a syntax error.
	 * @throws LuaError        If loading the chunk fails.
	 */
	public static Prototype compile(LuaState state, InputStream stream, LuaString name) throws CompileException, LuaError {
		Object result = SuspendedAction.noYield(() -> {
			try {
				return compile(state, new InputStreamReader(stream), name, null);
			} catch (CompileException e) {
				return e;
			}
		});

		if (result instanceof CompileException) throw (CompileException) result;
		return (Prototype) result;
	}

	/**
	 * Compile a prototype or load a binary chunk from a yielding input reader.
	 *
	 * @param state  The current Lua state.
	 * @param stream The input reader to read from.
	 * @param name   Name of the chunk.
	 * @param mode   The allowed chunk modes, or {@code null} to allow both.
	 * @return The compiled code.
	 * @throws CompileException If there is a syntax error or the mode is disallowed.
	 * @throws LuaError        If loading the chunk fails.
	 * @throws UnwindThrowable If reading from the stream yields.
	 */
	@AutoUnwind
	public static Prototype compile(LuaState state, InputReader stream, LuaString name, LuaString mode) throws CompileException, LuaError, UnwindThrowable {
		int firstByte = stream.read();
		if (firstByte == '\033') {
			checkMode(mode, "binary");
			var bytecode = state.getBytecodeFormat();
			if (bytecode == null) throw new CompileException("attempt to load a binary chunk");
			var reader = bytecode.readFunction(name, stream);
			return reader.call(state);
		} else {
			checkMode(mode, "text");
			return loadTextChunk(firstByte, stream, name);
		}
	}

	/**
	 * Parse the input
	 */
	@AutoUnwind
	private static Prototype loadTextChunk(int firstByte, InputReader stream, LuaString name) throws CompileException, LuaError, UnwindThrowable {
		Parser parser = new Parser(stream, firstByte, name, LoadState.getShortName(name));
		parser.lexer.skipShebang();
		return parser.mainFunction();
	}

	/**
	 * An input reader which reads from an {@link InputStream}.
	 */
	public static final class InputStreamReader extends InputReader {
		private final @Nullable LuaState state;
		private final InputStream stream;

		/**
		 * Create a reader for an input stream, without an associated Lua state.
		 *
		 * @param stream The stream to read from.
		 */
		public InputStreamReader(InputStream stream) {
			this(null, stream);
		}

		/**
		 * Create a reader for an input stream.
		 *
		 * @param state  The Lua state to check for interrupts, or {@code null}.
		 * @param stream The stream to read from.
		 */
		public InputStreamReader(@Nullable LuaState state, InputStream stream) {
			this.state = state;
			this.stream = stream;
		}

		@Override
		public int read() throws CompileException, UnwindThrowable, LuaError {
			if (state != null && state.isInterrupted()) state.handleInterrupt();

			try {
				return stream.read();
			} catch (IOException e) {
				String message = e.getMessage() == null ? e.toString() : e.getMessage();
				throw new CompileException("io error: " + message);
			}
		}

		@Override
		public int resume(Varargs varargs) throws CompileException, LuaError, UnwindThrowable {
			return read();
		}
	}
}
