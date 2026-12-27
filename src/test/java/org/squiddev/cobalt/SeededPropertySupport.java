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

import org.squiddev.cobalt.function.Dispatch;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.util.Random;

/**
 * Shared helpers for deterministic seeded property tests over the standard string library.
 */
final class SeededPropertySupport {
	private SeededPropertySupport() {
	}

	static LuaState standardState() throws LuaError {
		LuaState state = new LuaState();
		CoreLibraries.standardGlobals(state);
		return state;
	}

	static Varargs invokeString(LuaState state, String name, LuaValue... args) throws LuaError {
		return invokeLibrary(state, "string", name, args);
	}

	static Varargs invokeLibrary(LuaState state, String library, String name, LuaValue... args) throws LuaError {
		LuaValue function = state.globals().rawget(library).checkTable().rawget(name);
		return invokeFunction(state, function, ValueFactory.varargsOf(args));
	}

	static Varargs invokeGlobal(LuaState state, String name, LuaValue... args) throws LuaError {
		return invokeFunction(state, state.globals().rawget(name), ValueFactory.varargsOf(args));
	}

	static Varargs invokeFunction(LuaState state, LuaValue function, Varargs args) throws LuaError {
		try {
			return Dispatch.invoke(state, function, args);
		} catch (UnwindThrowable e) {
			throw new AssertionError("function yielded unexpectedly in a non-coroutine property test", e);
		}
	}

	static LuaString randomBytesString(Random random, int minLength, int maxLength) {
		int length = minLength + random.nextInt(maxLength - minLength + 1);
		byte[] bytes = new byte[length];
		random.nextBytes(bytes);
		return LuaString.valueOf(bytes);
	}

	static LuaString randomAsciiString(Random random, int minLength, int maxLength) {
		String alphabet = "abcd0123 ._%()[]{}'\"\\\n\t\0";
		int length = minLength + random.nextInt(maxLength - minLength + 1);
		byte[] bytes = new byte[length];
		for (int i = 0; i < length; i++) bytes[i] = (byte) alphabet.charAt(random.nextInt(alphabet.length()));
		return LuaString.valueOf(bytes);
	}

	static LuaValue randomPrimitive(Random random) {
		return switch (random.nextInt(8)) {
			case 0 -> ValueFactory.valueOf(random.nextInt(201) - 100);
			case 1 -> ValueFactory.valueOf((random.nextInt() - (1 << 30)) * 1.25);
			case 2 -> ValueFactory.valueOf(Double.longBitsToDouble(random.nextLong()));
			case 3 -> Constants.TRUE;
			case 4 -> Constants.FALSE;
			case 5 -> Constants.NIL;
			default -> randomBytesString(random, 0, 16);
		};
	}
}
