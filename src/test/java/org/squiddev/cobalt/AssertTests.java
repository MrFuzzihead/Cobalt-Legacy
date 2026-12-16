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
package org.squiddev.cobalt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedInvocationConstants;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.squiddev.cobalt.compiler.CompileException;
import org.squiddev.cobalt.compiler.LuaBytecodeFormat;
import org.squiddev.cobalt.function.LibFunction;
import org.squiddev.cobalt.lib.Bit32Lib;
import org.squiddev.cobalt.lib.Utf8Lib;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.squiddev.cobalt.ValueFactory.valueOf;

/**
 * Just runs various libraries in the main test suite
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class AssertTests {
	@TempDir
	Path tempDir;

	static List<String> tableFixtures() {
		return TestResources.discover("/assert/table/", ".lua", Set.of());
	}

	static List<String> mainFixtures() {
		return TestResources.discover("/assert/", ".lua", Set.of());
	}

	static List<String> lua51Fixtures() {
		// Skip api, big and main: these require a standalone interpreter or the C test harness.
		return TestResources.discover("/assert/lua5.1/", ".lua", Set.of("api", "big", "main"));
	}

	static List<String> lua53Fixtures() {
		return TestResources.discover("/assert/lua5.3/", ".lua", Set.of());
	}

	@ParameterizedTest(name = ParameterizedInvocationConstants.ARGUMENTS_WITH_NAMES_PLACEHOLDER)
	@MethodSource("tableFixtures")
	public void tables(String name) throws IOException, CompileException, LuaError, InterruptedException {
		try (ScriptHelper helpers = new ScriptHelper("/assert/table/", tempDir)) {
			helpers.setup();
			helpers.runWithDump(name);
		}
	}

	@ParameterizedTest(name = ParameterizedInvocationConstants.ARGUMENTS_WITH_NAMES_PLACEHOLDER)
	@MethodSource("mainFixtures")
	public void main(String name) throws IOException, CompileException, LuaError, InterruptedException {
		try (ScriptHelper helpers = new ScriptHelper("/assert/", tempDir)) {
			helpers.setup();
			helpers.runWithDump(name);
		}
	}

	@ParameterizedTest(name = ParameterizedInvocationConstants.ARGUMENTS_WITH_NAMES_PLACEHOLDER)
	@MethodSource("lua51Fixtures")
	public void lua51(String name) throws Exception {
		Files.createDirectories(tempDir.resolve("libs/P1"));

		try (ScriptHelper helpers = new ScriptHelper("/assert/lua5.1/", tempDir)) {
			helpers.setup(x -> x.bytecodeFormat(LuaBytecodeFormat.instance()));
			helpers.globals.rawset("mkdir", LibFunction.create((state, arg) -> valueOf(helpers.resolvePath(arg.checkString()).toFile().mkdirs())));

			// TODO: Move this into the debug library
			((LuaTable) helpers.globals.rawget("debug")).rawset("debug", LibFunction.create(s -> Constants.NIL));

			helpers.runWithDump(name);
		}
	}

	@ParameterizedTest(name = ParameterizedInvocationConstants.ARGUMENTS_WITH_NAMES_PLACEHOLDER)
	@MethodSource("lua53Fixtures")
	public void lua53(String name) throws Exception {
		try (ScriptHelper helpers = new ScriptHelper("/assert/lua5.3/", tempDir)) {
			helpers.setup(x -> x.bytecodeFormat(LuaBytecodeFormat.instance()));
			Bit32Lib.add(helpers.state);
			Utf8Lib.add(helpers.state);

			helpers.runWithDump(name);
		}
	}

	@Test
	public void discoveryGuards() {
		assertEquals(List.of("table-hash-01", "table-hash-02"), tableFixtures());
		assertEquals(12, mainFixtures().size());
		assertEquals(18, lua51Fixtures().size());
		assertFalse(lua51Fixtures().contains("api"));
		assertFalse(lua51Fixtures().contains("big"));
		assertFalse(lua51Fixtures().contains("main"));
		assertTrue(lua51Fixtures().contains("attrib"));
		assertEquals(List.of("db", "nextvar", "tpack", "vararg"), lua53Fixtures());
	}
}
