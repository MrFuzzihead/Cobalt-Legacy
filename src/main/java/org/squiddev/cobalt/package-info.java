/**
 * Core Lua runtime types: values, tables, states, threads, errors, and operation helpers.
 * <p>
 * Create a state with {@link org.squiddev.cobalt.LuaState#builder()}, install standard libraries with
 * {@link org.squiddev.cobalt.lib.CoreLibraries}, load chunks with
 * {@link org.squiddev.cobalt.compiler.LoadState}, and run them with
 * {@link org.squiddev.cobalt.LuaThread#runMain(org.squiddev.cobalt.LuaState, org.squiddev.cobalt.function.LuaFunction)}.
 * Values are created with {@link org.squiddev.cobalt.ValueFactory}; function calls go through
 * {@link org.squiddev.cobalt.function.Dispatch}.
 */
package org.squiddev.cobalt;
