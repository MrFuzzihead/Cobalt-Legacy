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

import org.checkerframework.checker.nullness.qual.Nullable;
import org.squiddev.cobalt.*;
import org.squiddev.cobalt.debug.DebugFrame;
import org.squiddev.cobalt.debug.DebugState;
import org.squiddev.cobalt.lib.BaseLib;
import org.squiddev.cobalt.lib.TableLib;
import org.squiddev.cobalt.unwind.SuspendedFunction;
import org.squiddev.cobalt.unwind.SuspendedTask;

/**
 * Subclass of {@link LuaFunction} common to Java functions exposed to Lua.
 * <p>
 * Library functions are grouped into library classes and installed as tables of functions. To simplify creating
 * them, {@link LibFunction} provides factory methods such as {@link #create(OneArg)} and
 * {@link #createV(ManyArgs)}, backed by the argument-count-specific subclasses
 * ({@link ZeroArgFunction}, {@link OneArgFunction}, {@link TwoArgFunction}, {@link ThreeArgFunction}, and
 * {@link VarArgFunction}). Java callbacks receive the current {@link LuaState} and validate arguments with methods
 * such as {@link LuaValue#checkDouble()}, {@link LuaValue#checkString()}, and {@link LuaValue#checkTable()}.
 * <p>
 * {@link RegisteredFunction} binds named callbacks into a table, and
 * {@link #setGlobalLibrary(LuaState, String, LuaValue)} exposes a library in both the globals and the registry's
 * loaded table. For example, a library with two one-argument functions:
 * <pre>{@code
 * import org.squiddev.cobalt.*;
 * import org.squiddev.cobalt.function.LibFunction;
 * import org.squiddev.cobalt.function.RegisteredFunction;
 *
 * public final class HyperbolicLib {
 *     public static void add(LuaState state) throws LuaError {
 *         LuaTable library = RegisteredFunction.bind(new RegisteredFunction[]{
 *             RegisteredFunction.of("sinh", (LuaState s, LuaValue x) ->
 *                 ValueFactory.valueOf(Math.sinh(x.checkDouble()))),
 *             RegisteredFunction.of("cosh", (LuaState s, LuaValue x) ->
 *                 ValueFactory.valueOf(Math.cosh(x.checkDouble()))),
 *         });
 *         LibFunction.setGlobalLibrary(state, "hyperbolic", library);
 *     }
 * }
 * }</pre>
 * The library can then be used from Lua as {@code require("hyperbolic").sinh(0.5)}. See the source code in
 * {@link BaseLib} or {@link TableLib} for more examples.
 */
public sealed abstract class LibFunction extends LuaFunction
	permits ZeroArgFunction, OneArgFunction, TwoArgFunction, ThreeArgFunction, VarArgFunction {
	/**
	 * The common name for this function, useful for debugging.
	 * <p>
	 * Binding functions initialize this to the name to which it is bound.
	 */
	@Nullable String name;

	/**
	 * Default constructor for use by subclasses
	 */
	LibFunction() {
	}

	@Override
	public String debugName() {
		return name != null ? name : super.toString();
	}


	/**
	 * Call {@code this} with 0 arguments, including metatag processing,
	 * and return only the first return value.
	 * <p>
	 * If {@code this} is a {@link LuaFunction}, call it,
	 * and return only its first return value, dropping any others.
	 * Otherwise, look for the {@link Constants#CALL} metatag and call that.
	 * <p>
	 * If the return value is a {@link Varargs}, only the 1st value will be returned.
	 * To get multiple values, use {@link #invoke(LuaState, Varargs)} instead.
	 *
	 * @param state The current lua state
	 * @return First return value {@code (this())}, or {@link Constants#NIL} if there were none.
	 * @throws LuaError        If the invoked function throws an error.
	 * @throws UnwindThrowable If this function transfers control to another coroutine.
	 * @see #call(LuaState, LuaValue)
	 * @see #call(LuaState, LuaValue, LuaValue)
	 * @see #call(LuaState, LuaValue, LuaValue, LuaValue)
	 * @see #invoke(LuaState, Varargs)
	 */
	protected abstract LuaValue call(LuaState state) throws LuaError, UnwindThrowable;

	/**
	 * Call {@code this} with 1 argument, including metatag processing,
	 * and return only the first return value.
	 * <p>
	 * If {@code this} is a {@link LuaFunction}, call it,
	 * and return only its first return value, dropping any others.
	 * Otherwise, look for the {@link Constants#CALL} metatag and call that.
	 * <p>
	 * If the return value is a {@link Varargs}, only the 1st value will be returned.
	 * To get multiple values, use {@link #invoke(LuaState, Varargs)} instead.
	 *
	 * @param state The current lua state
	 * @param arg   First argument to supply to the called function
	 * @return First return value {@code (this(arg))}, or {@link Constants#NIL} if there were none.
	 * @throws LuaError        If the invoked function throws an error.
	 * @throws UnwindThrowable If this function transfers control to another coroutine.
	 * @see #call(LuaState)
	 * @see #call(LuaState, LuaValue, LuaValue)
	 * @see #call(LuaState, LuaValue, LuaValue, LuaValue)
	 * @see #invoke(LuaState, Varargs)
	 */
	protected abstract LuaValue call(LuaState state, LuaValue arg) throws LuaError, UnwindThrowable;

	/**
	 * Call {@code this} with 2 arguments, including metatag processing,
	 * and return only the first return value.
	 * <p>
	 * If {@code this} is a {@link LuaFunction}, call it,
	 * and return only its first return value, dropping any others.
	 * Otherwise, look for the {@link Constants#CALL} metatag and call that.
	 * <p>
	 * If the return value is a {@link Varargs}, only the 1st value will be returned.
	 * To get multiple values, use {@link #invoke(LuaState, Varargs)} instead.
	 *
	 * @param state The current lua state
	 * @param arg1  First argument to supply to the called function
	 * @param arg2  Second argument to supply to the called function
	 * @return First return value {@code (this(arg1, arg2))}, or {@link Constants#NIL} if there were none.
	 * @throws LuaError        If the invoked function throws an error.
	 * @throws UnwindThrowable If this function transfers control to another coroutine.
	 * @see #call(LuaState)
	 * @see #call(LuaState, LuaValue)
	 * @see #call(LuaState, LuaValue, LuaValue, LuaValue)
	 */
	protected abstract LuaValue call(LuaState state, LuaValue arg1, LuaValue arg2) throws LuaError, UnwindThrowable;

	/**
	 * Call {@code this} with 3 arguments, including metatag processing,
	 * and return only the first return value.
	 * <p>
	 * If {@code this} is a {@link LuaFunction}, call it,
	 * and return only its first return value, dropping any others.
	 * Otherwise, look for the {@link Constants#CALL} metatag and call that.
	 * <p>
	 * If the return value is a {@link Varargs}, only the 1st value will be returned.
	 * To get multiple values, use {@link #invoke(LuaState, Varargs)} instead.
	 *
	 * @param state The current lua state
	 * @param arg1  First argument to supply to the called function
	 * @param arg2  Second argument to supply to the called function
	 * @param arg3  Second argument to supply to the called function
	 * @return First return value {@code (this(arg1, arg2, arg3))}, or {@link Constants#NIL} if there were none.
	 * @throws LuaError        If the invoked function throws an error.
	 * @throws UnwindThrowable If this function transfers control to another coroutine.
	 * @see #call(LuaState)
	 * @see #call(LuaState, LuaValue)
	 * @see #call(LuaState, LuaValue, LuaValue)
	 */
	protected abstract LuaValue call(LuaState state, LuaValue arg1, LuaValue arg2, LuaValue arg3) throws LuaError, UnwindThrowable;

	/**
	 * Call {@code this} with variable arguments, including metatag processing,
	 * and retain all return values in a {@link Varargs}.
	 * <p>
	 * If {@code this} is a {@link LuaFunction}, call it, and return all values.
	 * Otherwise, look for the {@link Constants#CALL} metatag and call that.
	 * <p>
	 * To get a particular return value, us {@link Varargs#arg(int)}
	 *
	 * @param state The current lua state
	 * @param args  Varargs containing the arguments to supply to the called function
	 * @return All return values as a {@link Varargs} instance.
	 * @throws LuaError        If the invoked function throws an error.
	 * @throws UnwindThrowable If this function transfers control to another coroutine.
	 * @see ValueFactory#varargsOf(LuaValue[])
	 * @see #call(LuaState, LuaValue)
	 */
	protected abstract Varargs invoke(LuaState state, Varargs args) throws LuaError, UnwindThrowable;

	/**
	 * Expose a library table in both the globals and the registry's loaded table.
	 *
	 * @param state   The Lua state.
	 * @param name    The library name.
	 * @param library The library table.
	 * @throws LuaError If setting the library fails.
	 */
	public static void setGlobalLibrary(LuaState state, String name, LuaValue library) throws LuaError {
		state.globals().rawset(name, library);
		state.registry().getSubTable(Constants.LOADED).rawset(name, library);
	}

	// region Factories
		/**
	 * Create a library function from a {@link ZeroArg} callback.
	 *
	 * @param fn The callback to wrap.
	 * @return The library function.
	 */
	public static LibFunction create(ZeroArg fn) {
		return new ZeroArgFunction(fn);
	}

		/**
	 * Create a library function from a {@link OneArg} callback.
	 *
	 * @param fn The callback to wrap.
	 * @return The library function.
	 */
	public static LibFunction create(OneArg fn) {
		return new OneArgFunction(fn);
	}

		/**
	 * Create a library function from a {@link TwoArg} callback.
	 *
	 * @param fn The callback to wrap.
	 * @return The library function.
	 */
	public static LibFunction create(TwoArg fn) {
		return new TwoArgFunction(fn);
	}

		/**
	 * Create a library function from a {@link ThreeArg} callback.
	 *
	 * @param fn The callback to wrap.
	 * @return The library function.
	 */
	public static LibFunction create(ThreeArg fn) {
		return new ThreeArgFunction(fn);
	}

		/**
	 * Create a library function from a {@link ManyArgs} callback.
	 *
	 * @param fn The callback to wrap.
	 * @return The library function.
	 */
	public static LibFunction createV(ManyArgs fn) {
		return new VarArgFunction() {
			@Override
			protected Varargs invoke(LuaState state, Varargs args) throws LuaError {
				return fn.invoke(state, args);
			}
		};
	}

	/**
	 * Create a resumable library function from a {@link Suspended} callback.
	 *
	 * @param fn The callback to wrap.
	 * @return The library function.
	 */
	public static LibFunction createS(Suspended fn) {
		return new ResumableVarArgFunction<SuspendedTask<Varargs>>() {
			@Override
			protected Varargs invoke(LuaState state, DebugFrame frame, Varargs args) throws LuaError, UnwindThrowable {
				return fn.invoke(state, DebugState.get(state).getStackUnsafe(), args);
			}

			@Override
			public Varargs resume(LuaState state, SuspendedTask<Varargs> object, Varargs value) throws LuaError, UnwindThrowable {
				return object.resume(value);
			}
		};
	}

	/** A callback taking no arguments. */
	public interface ZeroArg {
		/**
		 * Invoke the callback.
		 *
		 * @param state The current Lua state.
		 * @return The result.
		 * @throws LuaError On a runtime error.
		 */
		LuaValue call(LuaState state) throws LuaError;
	}

	/** A callback taking one argument. */
	public interface OneArg {
		/**
		 * Invoke the callback.
		 *
		 * @param state The current Lua state.
		 * @param arg   The argument.
		 * @return The result.
		 * @throws LuaError On a runtime error.
		 */
		LuaValue call(LuaState state, LuaValue arg) throws LuaError;
	}

	/** A callback taking two arguments. */
	public interface TwoArg {
		/**
		 * Invoke the callback.
		 *
		 * @param state The current Lua state.
		 * @param arg1  The first argument.
		 * @param arg2  The second argument.
		 * @return The result.
		 * @throws LuaError On a runtime error.
		 */
		LuaValue call(LuaState state, LuaValue arg1, LuaValue arg2) throws LuaError;
	}

	/** A callback taking three arguments. */
	public interface ThreeArg {
		/**
		 * Invoke the callback.
		 *
		 * @param state The current Lua state.
		 * @param arg1  The first argument.
		 * @param arg2  The second argument.
		 * @param arg3  The third argument.
		 * @return The result.
		 * @throws LuaError On a runtime error.
		 */
		LuaValue call(LuaState state, LuaValue arg1, LuaValue arg2, LuaValue arg3) throws LuaError;
	}

	/** A callback taking a varargs list. */
	public interface ManyArgs {
		/**
		 * Invoke the callback.
		 *
		 * @param state The current Lua state.
		 * @param args  The arguments.
		 * @return The results.
		 * @throws LuaError On a runtime error.
		 */
		Varargs invoke(LuaState state, Varargs args) throws LuaError;
	}

	/**
	 * A {@link ResumableVarArgFunction} implementation which works with {@link SuspendedTask}/{@link SuspendedFunction}.
	 */
	public interface Suspended {
		/**
		 * Invoke the callback.
		 *
		 * @param state The current Lua state.
		 * @param di    The current debug frame.
		 * @param args  The arguments.
		 * @return The results.
		 * @throws LuaError        On a runtime error.
		 * @throws UnwindThrowable If the callback yields.
		 */
		Varargs invoke(LuaState state, DebugFrame di, Varargs args) throws LuaError, UnwindThrowable;
	}
	// endregion
}
