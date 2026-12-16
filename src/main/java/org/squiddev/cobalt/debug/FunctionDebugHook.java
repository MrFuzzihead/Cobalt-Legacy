package org.squiddev.cobalt.debug;

import org.squiddev.cobalt.*;
import org.squiddev.cobalt.function.Dispatch;
import org.squiddev.cobalt.function.LuaFunction;

import java.util.Objects;

/**
 * A debug hook which calls a Lua function with the hook name.
 *
 * @param function The function to call.
 */
public record FunctionDebugHook(LuaFunction function) implements DebugHook {
	/**
	 * Create a new function debug hook.
	 *
	 * @param function The function to call, which must not be null.
	 */
	public FunctionDebugHook {
		Objects.requireNonNull(function, "function cannot be null");
	}

	@Override
	public boolean inheritHook() {
		return false;
	}

	@Override
	public void onCall(LuaState state, DebugState ds, DebugFrame frame) throws LuaError, UnwindThrowable {
		Dispatch.call(state, function, CALL, Constants.NIL);
	}

	@Override
	public void onReturn(LuaState state, DebugState ds, DebugFrame frame) throws LuaError, UnwindThrowable {
		Dispatch.call(state, function, RETURN, Constants.NIL);
	}

	@Override
	public void onCount(LuaState state, DebugState ds, DebugFrame frame) throws LuaError, UnwindThrowable {
		Dispatch.call(state, function, COUNT, Constants.NIL);
	}

	@Override
	public void onLine(LuaState state, DebugState ds, DebugFrame frame, int newLine) throws LuaError, UnwindThrowable {
		Dispatch.call(state, function, LINE, ValueFactory.valueOf(newLine));
	}
}
