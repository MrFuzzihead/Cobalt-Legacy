package org.squiddev.cobalt.function;

import org.squiddev.cobalt.LuaTable;

import java.util.function.Supplier;

/**
 * Utility class for registering multiple functions for a library. This behaves similarly to Lua's {@code luaL_Reg}.
 */
public class RegisteredFunction {
	private final String name;
	private final Supplier<LibFunction> factory;

	private RegisteredFunction(String name, Supplier<LibFunction> factory) {
		this.name = name;
		this.factory = factory;
	}

	/**
	 * Create a new instance of this function.
	 *
	 * @return The created function.
	 */
	public LibFunction create() {
		LibFunction function = factory.get();
		function.name = name;
		return function;
	}

	/**
	 * Create a table containing the given registered functions.
	 *
	 * @param functions The functions to bind.
	 * @return The library table.
	 */
	public static LuaTable bind(RegisteredFunction[] functions) {
		LuaTable table = new LuaTable(0, functions.length);
		bind(table, functions);
		return table;
	}

	/**
	 * Bind the given registered functions into a table.
	 *
	 * @param table     The table to populate.
	 * @param functions The functions to bind.
	 */
	public static void bind(LuaTable table, RegisteredFunction[] functions) {
		for (RegisteredFunction def : functions) {
			table.rawset(def.name, def.create());
		}
	}

		/**
	 * Create a registered function from a factory.
	 *
	 * @param name The function name.
	 * @param fn   The function factory.
	 * @return The registered function.
	 */
	public static RegisteredFunction ofFactory(String name, Supplier<LibFunction> fn) {
		return new RegisteredFunction(name, fn);
	}

		/**
	 * Create a registered zero-argument function.
	 *
	 * @param name The function name.
	 * @param fn   The callback.
	 * @return The registered function.
	 */
	public static RegisteredFunction of(String name, LibFunction.ZeroArg fn) {
		return new RegisteredFunction(name, () -> LibFunction.create(fn));
	}

		/**
	 * Create a registered one-argument function.
	 *
	 * @param name The function name.
	 * @param fn   The callback.
	 * @return The registered function.
	 */
	public static RegisteredFunction of(String name, LibFunction.OneArg fn) {
		return new RegisteredFunction(name, () -> LibFunction.create(fn));
	}

		/**
	 * Create a registered two-argument function.
	 *
	 * @param name The function name.
	 * @param fn   The callback.
	 * @return The registered function.
	 */
	public static RegisteredFunction of(String name, LibFunction.TwoArg fn) {
		return new RegisteredFunction(name, () -> LibFunction.create(fn));
	}

		/**
	 * Create a registered three-argument function.
	 *
	 * @param name The function name.
	 * @param fn   The callback.
	 * @return The registered function.
	 */
	public static RegisteredFunction of(String name, LibFunction.ThreeArg fn) {
		return new RegisteredFunction(name, () -> LibFunction.create(fn));
	}

		/**
	 * Create a registered vararg function.
	 *
	 * @param name The function name.
	 * @param fn   The callback.
	 * @return The registered function.
	 */
	public static RegisteredFunction ofV(String name, LibFunction.ManyArgs fn) {
		return new RegisteredFunction(name, () -> LibFunction.createV(fn));
	}

		/**
	 * Create a registered suspendable function.
	 *
	 * @param name The function name.
	 * @param fn   The callback.
	 * @return The registered function.
	 */
	public static RegisteredFunction ofS(String name, LibFunction.Suspended fn) {
		return new RegisteredFunction(name, () -> LibFunction.createS(fn));
	}
}
