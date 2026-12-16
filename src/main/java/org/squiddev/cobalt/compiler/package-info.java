/**
 * Lua compiler, loader, and binary bytecode support.
 * <p>
 * {@link org.squiddev.cobalt.compiler.LuaC} compiles source or reads binary chunks into prototypes, while
 * {@link org.squiddev.cobalt.compiler.LoadState} loads a chunk using the compiler configured on a
 * {@link org.squiddev.cobalt.LuaState}. By default that is
 * {@link org.squiddev.cobalt.compiler.LoadState#interpretedFunction(org.squiddev.cobalt.Prototype, org.squiddev.cobalt.LuaValue)}.
 * Binary chunks require a {@link org.squiddev.cobalt.compiler.BytecodeFormat}, such as
 * {@link org.squiddev.cobalt.compiler.LuaBytecodeFormat#instance()}, to be configured on the state.
 */
package org.squiddev.cobalt.compiler;
