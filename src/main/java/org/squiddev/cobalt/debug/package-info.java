/**
 * Debugging support: call stack frames, hooks, tracebacks, and upvalues.
 * <p>
 * {@link org.squiddev.cobalt.debug.DebugState} tracks frames for a {@link org.squiddev.cobalt.LuaThread},
 * {@link org.squiddev.cobalt.debug.DebugFrame} exposes the state of a single call frame, and
 * {@link org.squiddev.cobalt.debug.DebugHelpers} provides traceback and name helpers used by the debug library.
 */
package org.squiddev.cobalt.debug;
