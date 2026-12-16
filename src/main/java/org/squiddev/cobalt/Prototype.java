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
package org.squiddev.cobalt;

import org.checkerframework.checker.nullness.qual.Nullable;
import org.squiddev.cobalt.function.LocalVariable;
import org.squiddev.cobalt.function.LuaInterpretedFunction;

/**
 * Prototype representing compiled lua code.
 * <p>
 * This is both a straight translation of the corresponding C type,
 * and the main data structure for execution of compiled lua bytecode.
 * <p>
 * See documentation on {@link LuaInterpretedFunction} for information on how to load
 * and execute a {@link Prototype}.
 *
 * @see LuaInterpretedFunction
 */
public final class Prototype {
	/** The source name of this prototype. */
	public final LuaString source;
	/** The shortened source name used in messages and tracebacks. */
	public final LuaString shortSource;

	/**
	 * Constants used by the function
	 */
	public final LuaValue[] constants;

	/** The prototype's bytecode instructions. */
	public final int[] code;

	/**
	 * Functions defined inside the function
	 */
	public final Prototype[] children;

	private final UpvalueInfo[] upvalues;

	/** The first line defined by this function. */
	public final int lineDefined;
	/** The last line defined by this function. */
	public final int lastLineDefined;
	/** The number of fixed parameters. */
	public final int parameters;
	/** Whether this function accepts varargs. */
	public final boolean isVarArg;
	/** The maximum stack size required by this function. */
	public final int maxStackSize;

	/**
	 * Map from opcodes to source lines
	 */
	public final int[] lineInfo;

	/** Map from opcodes to source columns. */
	public final int[] columnInfo;

	/**
	 * Information about local variables
	 */
	public final LocalVariable[] locals;

	/**
	 * Create a new function prototype.
	 *
	 * @param source          The source name.
	 * @param shortSource     The shortened source name.
	 * @param constants       The constant pool.
	 * @param code            The bytecode instructions.
	 * @param children        Nested function prototypes.
	 * @param parameters      The number of fixed parameters.
	 * @param isVarArg        Whether the function accepts varargs.
	 * @param maxStackSize    The maximum stack size.
	 * @param upvalues        Upvalue descriptions.
	 * @param lineDefined     The first line defined.
	 * @param lastLineDefined The last line defined.
	 * @param lineInfo        Source line for each instruction.
	 * @param columnInfo      Source column for each instruction.
	 * @param locals          Local variable information.
	 */
	public Prototype(
		LuaString source, LuaString shortSource,
		LuaValue[] constants, int[] code, Prototype[] children, int parameters, boolean isVarArg, int maxStackSize, UpvalueInfo[] upvalues,
		int lineDefined, int lastLineDefined, int[] lineInfo, int[] columnInfo, LocalVariable[] locals
	) {
		this.source = source;
		this.shortSource = shortSource;

		this.constants = constants;
		this.code = code;
		this.children = children;
		this.parameters = parameters;
		this.isVarArg = isVarArg;
		this.maxStackSize = maxStackSize;
		this.upvalues = upvalues;

		this.lineDefined = lineDefined;
		this.lastLineDefined = lastLineDefined;
		this.lineInfo = lineInfo;
		this.columnInfo = columnInfo;
		this.locals = locals;
	}

	/**
	 * Get the shortened source name.
	 *
	 * @return The short source name.
	 */
	public LuaString shortSource() {
		return shortSource;
	}

	public String toString() {
		return source + ":" + lineDefined + "-" + lastLineDefined;
	}

	/**
	 * Get the name of a local variable.
	 *
	 * @param number the local variable number to look up
	 * @param pc     the program counter
	 * @return the name, or null if not found
	 */
	public @Nullable LuaString getLocalName(int number, int pc) {
		int i;
		for (i = 0; i < locals.length && locals[i].startpc <= pc; i++) {
			if (pc < locals[i].endpc) {  /* is variable active? */
				number--;
				if (number == 0) return locals[i].name;
			}
		}
		return null;  // not found
	}

	/**
	 * Get the number of upvalues.
	 *
	 * @return The upvalue count.
	 */
	public int upvalues() {
		return upvalues.length;
	}

	/**
	 * Get information about an upvalue.
	 *
	 * @param upvalue The upvalue index.
	 * @return The upvalue information.
	 */
	public UpvalueInfo getUpvalue(int upvalue) {
		return upvalues[upvalue];
	}

	/**
	 * Get the name of an upvalue.
	 *
	 * @param index The upvalue index.
	 * @return The upvalue name, or {@code null} if unavailable.
	 */
	public @Nullable LuaString getUpvalueName(int index) {
		return index >= 0 && index < upvalues.length ? upvalues[index].name() : null;
	}

	/**
	 * Get the line of the instruction at the given offset.
	 *
	 * @param pc The program counter.
	 * @return The line, or {@code -1} if not set.
	 */
	public int lineAt(int pc) {
		return pc >= 0 && pc < lineInfo.length ? lineInfo[pc] : -1;
	}

	/**
	 * Get the column of the instruction at the given offset.
	 *
	 * @param pc The program counter.
	 * @return The column, or {@code -1} if not set.
	 */
	public int columnAt(int pc) {
		return pc >= 0 && pc < columnInfo.length ? columnInfo[pc] : -1;
	}

	/**
	 * Information about an upvalue.
	 *
	 * @param name      The name of this upvalue.
	 * @param fromLocal Whether this upvalue comes from a local (if true) or an upvalue (if false).
	 * @param byteIndex The short index of this upvalue. Use {@link #index()} when an int index is needed.
	 */
	public record UpvalueInfo(@Nullable LuaString name, boolean fromLocal, byte byteIndex) {
			/**
		 * Get the unsigned index of this upvalue.
		 *
		 * @return The upvalue index.
		 */
		public int index() {
			return byteIndex & 0xFF;
		}
	}
}
