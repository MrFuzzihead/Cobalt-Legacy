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
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedInvocationConstants;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.squiddev.cobalt.compiler.LuaBytecodeFormat;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CompareTest {
	@TempDir
	Path tempDir;

	static List<String> errorFixtures() {
		// args is a shared helper required by the error fixtures, not a standalone test.
		return TestResources.discoverPaired("/compare/errors/", ".lua", ".out", Set.of("args"));
	}

	static List<String> libraryFixtures() {
		return TestResources.discoverPaired("/compare/", ".lua", ".out", Set.of());
	}

	/**
	 * Test argument type check errors
	 * <p>
	 * Results are compared for exact match with
	 * the installed C-based lua environment.
	 */
	@ParameterizedTest(name = ParameterizedInvocationConstants.ARGUMENTS_WITH_NAMES_PLACEHOLDER)
	@MethodSource("errorFixtures")
	public void errors(String name) throws Exception {
		try (ScriptHelper helpers = new ScriptHelper("/compare/errors/", tempDir)) {
			helpers.setup(x -> x.bytecodeFormat(LuaBytecodeFormat.instance()));
			helpers.runComparisonTest(name);
		}
	}

	/**
	 * Compatibility tests for the LuaJ VM
	 * <p>
	 * Results are compared for exact match with
	 * the installed C-based lua environment.
	 */
	@ParameterizedTest(name = ParameterizedInvocationConstants.ARGUMENTS_WITH_NAMES_PLACEHOLDER)
	@MethodSource("libraryFixtures")
	public void libs(String name) throws Exception {
		try (ScriptHelper helpers = new ScriptHelper("/compare/", tempDir)) {
			helpers.setup(x -> x.bytecodeFormat(LuaBytecodeFormat.instance()));
			helpers.runComparisonTest(name);
		}
	}

	@Test
	public void discoveryGuards() {
		assertEquals(8, errorFixtures().size());
		assertFalse(errorFixtures().contains("args"));
		assertEquals(18, libraryFixtures().size());
		assertEquals("baselib", libraryFixtures().get(0));
		assertTrue(libraryFixtures().contains("string_pack"));
	}
}
