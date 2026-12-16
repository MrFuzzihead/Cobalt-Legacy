/**
 * Public contracts for suspendable computations.
 * <p>
 * {@link org.squiddev.cobalt.unwind.SuspendedTask} represents work paused at a yield, and
 * {@link org.squiddev.cobalt.unwind.SuspendedFunction} adds an initial call entry point. These types are used by the
 * runtime and libraries when implementing methods that call suspendable helpers; most embedders should run chunks
 * with {@link org.squiddev.cobalt.LuaThread#runMain(org.squiddev.cobalt.LuaState, org.squiddev.cobalt.function.LuaFunction)}.
 */
package org.squiddev.cobalt.unwind;
