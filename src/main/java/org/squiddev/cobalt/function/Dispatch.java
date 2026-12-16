package org.squiddev.cobalt.function;

import org.squiddev.cobalt.*;
import org.squiddev.cobalt.debug.DebugFrame;
import org.squiddev.cobalt.debug.DebugState;

import static org.squiddev.cobalt.debug.DebugFrame.FLAG_FRESH;

/**
 * Support for calling Lua functions (and other Lua values).
 */
public final class Dispatch {
	private Dispatch() {
	}

	/**
	 * Call a Lua value with no arguments.
	 *
	 * @param state    The current Lua state.
	 * @param function The function or callable value to invoke.
	 * @return The first result.
	 * @throws LuaError        On a runtime error.
	 * @throws UnwindThrowable If the function yields.
	 */
	public static LuaValue call(LuaState state, LuaValue function) throws LuaError, UnwindThrowable {
		return call(state, function, -1);
	}

	/**
	 * Call a Lua value with no arguments.
	 *
	 * @param state    The current Lua state.
	 * @param function The function or callable value to invoke.
	 * @param stack    The stack slot of the function, or a negative value if unknown.
	 * @return The first result.
	 * @throws LuaError        On a runtime error.
	 * @throws UnwindThrowable If the function yields.
	 */
	public static LuaValue call(LuaState state, LuaValue function, int stack) throws LuaError, UnwindThrowable {
		return function instanceof LuaFunction func
			? callImpl(state, func)
			: callImpl(state, getCallMetamethod(state, function, stack), function);
	}

	/**
	 * Call a Lua value with one argument.
	 *
	 * @param state    The current Lua state.
	 * @param function The function or callable value to invoke.
	 * @param arg      The argument.
	 * @return The first result.
	 * @throws LuaError        On a runtime error.
	 * @throws UnwindThrowable If the function yields.
	 */
	public static LuaValue call(LuaState state, LuaValue function, LuaValue arg) throws LuaError, UnwindThrowable {
		return call(state, function, arg, -1);
	}

	/**
	 * Call a Lua value with one argument.
	 *
	 * @param state    The current Lua state.
	 * @param function The function or callable value to invoke.
	 * @param arg      The argument.
	 * @param stack    The stack slot of the function, or a negative value if unknown.
	 * @return The first result.
	 * @throws LuaError        On a runtime error.
	 * @throws UnwindThrowable If the function yields.
	 */
	public static LuaValue call(LuaState state, LuaValue function, LuaValue arg, int stack) throws LuaError, UnwindThrowable {
		return function instanceof LuaFunction func
			? callImpl(state, func, arg)
			: callImpl(state, getCallMetamethod(state, function, stack), function, arg);
	}

	/**
	 * Call a Lua value with two arguments.
	 *
	 * @param state    The current Lua state.
	 * @param function The function or callable value to invoke.
	 * @param arg1     The first argument.
	 * @param arg2     The second argument.
	 * @return The first result.
	 * @throws LuaError        On a runtime error.
	 * @throws UnwindThrowable If the function yields.
	 */
	public static LuaValue call(LuaState state, LuaValue function, LuaValue arg1, LuaValue arg2) throws LuaError, UnwindThrowable {
		return call(state, function, arg1, arg2, -1);
	}

	/**
	 * Call a Lua value with two arguments.
	 *
	 * @param state    The current Lua state.
	 * @param function The function or callable value to invoke.
	 * @param arg1     The first argument.
	 * @param arg2     The second argument.
	 * @param stack    The stack slot of the function, or a negative value if unknown.
	 * @return The first result.
	 * @throws LuaError        On a runtime error.
	 * @throws UnwindThrowable If the function yields.
	 */
	public static LuaValue call(LuaState state, LuaValue function, LuaValue arg1, LuaValue arg2, int stack) throws LuaError, UnwindThrowable {
		return function instanceof LuaFunction func
			? callImpl(state, func, arg1, arg2)
			: callImpl(state, getCallMetamethod(state, function, stack), function, arg1, arg2);

	}

	/**
	 * Call a Lua value with three arguments.
	 *
	 * @param state    The current Lua state.
	 * @param function The function or callable value to invoke.
	 * @param arg1     The first argument.
	 * @param arg2     The second argument.
	 * @param arg3     The third argument.
	 * @return The first result.
	 * @throws LuaError        On a runtime error.
	 * @throws UnwindThrowable If the function yields.
	 */
	public static LuaValue call(LuaState state, LuaValue function, LuaValue arg1, LuaValue arg2, LuaValue arg3) throws LuaError, UnwindThrowable {
		return call(state, function, arg1, arg2, arg3, -1);
	}

	/**
	 * Call a Lua value with three arguments.
	 *
	 * @param state    The current Lua state.
	 * @param function The function or callable value to invoke.
	 * @param arg1     The first argument.
	 * @param arg2     The second argument.
	 * @param arg3     The third argument.
	 * @param stack    The stack slot of the function, or a negative value if unknown.
	 * @return The first result.
	 * @throws LuaError        On a runtime error.
	 * @throws UnwindThrowable If the function yields.
	 */
	public static LuaValue call(LuaState state, LuaValue function, LuaValue arg1, LuaValue arg2, LuaValue arg3, int stack) throws LuaError, UnwindThrowable {
		return function instanceof LuaFunction func
			? callImpl(state, func, arg1, arg2, arg3)
			: invokeImpl(state, getCallMetamethod(state, function, stack), ValueFactory.varargsOf(function, arg1, arg2, arg3)).first();
	}

	/**
	 * Invoke a Lua value with the given arguments.
	 *
	 * @param state    The current Lua state.
	 * @param function The function or callable value to invoke.
	 * @param args     The arguments.
	 * @return All results.
	 * @throws LuaError        On a runtime error.
	 * @throws UnwindThrowable If the function yields.
	 */
	public static Varargs invoke(LuaState state, LuaValue function, Varargs args) throws LuaError, UnwindThrowable {
		return invoke(state, function, args, -1);
	}

	/**
	 * Invoke a Lua value with the given arguments.
	 *
	 * @param state    The current Lua state.
	 * @param function The function or callable value to invoke.
	 * @param args     The arguments.
	 * @param stack    The stack slot of the function, or a negative value if unknown.
	 * @return All results.
	 * @throws LuaError        On a runtime error.
	 * @throws UnwindThrowable If the function yields.
	 */
	public static Varargs invoke(LuaState state, LuaValue function, Varargs args, int stack) throws LuaError, UnwindThrowable {
		return function instanceof LuaFunction func
			? invokeImpl(state, func, args)
			: invokeImpl(state, getCallMetamethod(state, function, stack), ValueFactory.varargsOf(function, args));
	}

	private static LuaValue callImpl(LuaState state, LuaFunction function) throws UnwindThrowable, LuaError {
		DebugState ds = DebugState.get(state);
		DebugFrame di = ds.pushJavaInfo();

		LuaValue result;
		if (function instanceof LuaInterpretedFunction closure) {
			LuaInterpreter.setupCall(ds, di, closure, FLAG_FRESH);
			result = LuaInterpreter.execute(state, di, closure).first();
		} else {
			di.func = function;
			try {
				ds.onCall(di);
			} catch (UnwindThrowable e) {
				di.extras = Constants.NONE;
				throw e;
			}
			result = ((LibFunction) function).call(state);
		}

		ds.onReturn(di, result);
		return result;
	}

	private static LuaValue callImpl(LuaState state, LuaFunction function, LuaValue arg1) throws UnwindThrowable, LuaError {
		DebugState ds = DebugState.get(state);
		DebugFrame di = ds.pushJavaInfo();

		LuaValue result;
		if (function instanceof LuaInterpretedFunction closure) {
			LuaInterpreter.setupCall(ds, di, closure, arg1, FLAG_FRESH);
			result = LuaInterpreter.execute(state, di, closure).first();
		} else {
			di.func = function;
			try {
				ds.onCall(di);
			} catch (UnwindThrowable e) {
				di.extras = arg1;
				throw e;
			}
			result = ((LibFunction) function).call(state, arg1);
		}

		ds.onReturn(di, result);
		return result;
	}

	private static LuaValue callImpl(LuaState state, LuaFunction function, LuaValue arg1, LuaValue arg2) throws UnwindThrowable, LuaError {
		DebugState ds = DebugState.get(state);
		DebugFrame di = ds.pushJavaInfo();

		LuaValue result;
		if (function instanceof LuaInterpretedFunction closure) {
			LuaInterpreter.setupCall(ds, di, closure, arg1, arg2, FLAG_FRESH);
			result = LuaInterpreter.execute(state, di, closure).first();
		} else {
			di.func = function;
			try {
				ds.onCall(di);
			} catch (UnwindThrowable e) {
				di.extras = ValueFactory.varargsOf(arg1, arg2);
				throw e;
			}
			result = ((LibFunction) function).call(state, arg1, arg2);
		}

		ds.onReturn(di, result);
		return result;
	}

	private static LuaValue callImpl(LuaState state, LuaFunction function, LuaValue arg1, LuaValue arg2, LuaValue arg3) throws UnwindThrowable, LuaError {
		DebugState ds = DebugState.get(state);
		DebugFrame di = ds.pushJavaInfo();

		LuaValue result;
		if (function instanceof LuaInterpretedFunction closure) {
			LuaInterpreter.setupCall(ds, di, closure, arg1, arg2, arg3, FLAG_FRESH);
			result = LuaInterpreter.execute(state, di, closure).first();
		} else {
			di.func = function;
			try {
				ds.onCall(di);
			} catch (UnwindThrowable e) {
				di.extras = ValueFactory.varargsOf(arg1, arg2, arg3);
				throw e;
			}
			result = ((LibFunction) function).call(state, arg1, arg2, arg3);
		}

		ds.onReturn(di, result);
		return result;
	}

	private static Varargs invokeImpl(LuaState state, LuaFunction function, Varargs args) throws UnwindThrowable, LuaError {
		DebugState ds = DebugState.get(state);
		DebugFrame di = ds.pushJavaInfo();

		Varargs result;
		if (function instanceof LuaInterpretedFunction closure) {
			LuaInterpreter.setupCall(ds, di, closure, args, FLAG_FRESH);
			result = LuaInterpreter.execute(state, di, closure);
		} else {
			di.func = function;
			try {
				ds.onCall(di);
			} catch (UnwindThrowable e) {
				di.extras = args;
				throw e;
			}
			result = ((LibFunction) function).invoke(state, args);
		}

		ds.onReturn(di, result);
		return result;
	}

	/**
	 * Resume a suspended function frame.
	 *
	 * @param state The current Lua state.
	 * @param frame The frame to resume.
	 * @return All results.
	 * @throws UnwindThrowable If the function yields.
	 * @throws LuaError        On a runtime error.
	 */
	public static Varargs invokeFrame(LuaState state, DebugFrame frame) throws UnwindThrowable, LuaError {
		var function = frame.func;
		return function instanceof LuaInterpretedFunction c
			? LuaInterpreter.execute(state, frame, c)
			: ((LibFunction) function).invoke(state, frame.extras);
	}

	/**
	 * Get the {@code __call} metamethod for the given object, asserting it is a function.
	 *
	 * @param state The current Lua state.
	 * @param value The value to look up. This should <strong>NOT</strong> be a {@link LuaFunction}.
	 * @param stack The current stack slot, or {@code 0}.
	 * @return The function to invoke.
	 * @throws LuaError If there is no metamethod.
	 */
	public static LuaFunction getCallMetamethod(LuaState state, LuaValue value, int stack) throws LuaError {
		assert !(value instanceof LuaFunction);

		LuaValue func = value.metatag(state, Constants.CALL);
		if (!(func instanceof LuaFunction metaFunc)) {
			throw ErrorFactory.operandError(state, value, "call", stack);
		}

		return metaFunc;
	}
}
