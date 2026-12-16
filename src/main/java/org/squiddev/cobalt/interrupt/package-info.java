/**
 * Cooperative interruption contracts for a running {@link org.squiddev.cobalt.LuaState}.
 * <p>
 * Configure an {@link org.squiddev.cobalt.interrupt.InterruptHandler} on the state builder and call
 * {@link org.squiddev.cobalt.LuaState#interrupt()} from another thread. The handler returns an
 * {@link org.squiddev.cobalt.interrupt.InterruptAction} to continue or suspend execution, or may throw a
 * {@link org.squiddev.cobalt.LuaError} to terminate the current execution.
 */
package org.squiddev.cobalt.interrupt;
