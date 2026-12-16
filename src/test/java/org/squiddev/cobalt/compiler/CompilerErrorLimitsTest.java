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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package org.squiddev.cobalt.compiler;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaString;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.Prototype;
import org.squiddev.cobalt.ValueFactory;
import org.squiddev.cobalt.Varargs;
import org.squiddev.cobalt.lib.CoreLibraries;
import org.squiddev.cobalt.unwind.SuspendedFunction;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CompilerErrorLimitsTest {
	private static CompileException compileError(String source) {
		LuaState state = new LuaState();
		return assertThrows(CompileException.class, () ->
			LuaC.compile(state, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "=compiler-test")
		);
	}

	private static Prototype compile(String source) throws CompileException, LuaError {
		LuaState state = new LuaState();
		return LuaC.compile(state, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "=compiler-test");
	}

	private static Varargs run(LuaState state, String source) throws CompileException, LuaError {
		return LuaThread.runMain(
			state,
			LoadState.load(state, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "=mode-test", state.globals())
		);
	}

	private static void assertErrorContains(String source, String messagePart) {
		CompileException error = compileError(source);
		assertTrue(error.getMessage().contains(messagePart), "expected '" + messagePart + "' in: " + error.getMessage());
	}

	@Test
	public void lexerReportsUnfinishedAndMalformedTokens() {
		assertErrorContains("return [[abc", "unfinished long string");
		assertErrorContains("--[=[abc", "unfinished long comment");
		assertErrorContains("return [==abc", "invalid long string delimiter");
		assertErrorContains("return \"abc", "unfinished string");
		assertErrorContains("return \"abc\n\"", "unfinished string");
		assertErrorContains("return \"\\xZZ\"", "hexadecimal digit expected");
		assertErrorContains("return \"\\999\"", "escape sequence too large");
		assertErrorContains("return \"\\uX\"", "missing '{'");
		assertErrorContains("return \"\\u{110000}\"", "UTF-8 value too large");
		assertErrorContains("return 0x", "malformed number");
	}

	@Test
	public void compilerRejectsTooManyLocalsAndUpvalues() throws Exception {
		StringBuilder locals = new StringBuilder("local ");
		for (int i = 0; i <= 200; i++) {
			if (i > 0) locals.append(',');
			locals.append('a').append(i);
		}
		assertErrorContains(locals.toString(), "main function has more than 200 local variables");

		StringBuilder boundaryLocals = new StringBuilder("local ");
		for (int i = 0; i < 200; i++) {
			if (i > 0) boundaryLocals.append(',');
			boundaryLocals.append('a').append(i);
		}
		assertEquals(200, compile(boundaryLocals.toString()).maxStackSize);

		StringBuilder upvalueSource = new StringBuilder();
		for (int i = 0; i < 62; i++) {
			upvalueSource.append("local a").append(i).append(" = 0\n");
		}
		upvalueSource.append("return function() return ");
		for (int i = 0; i < 62; i++) {
			if (i > 0) upvalueSource.append(',');
			upvalueSource.append('a').append(i);
		}
		upvalueSource.append(" end");
		assertErrorContains(upvalueSource.toString(), "has more than 60 upvalues");
	}

	@Test
	public void compilerRejectsExcessiveStackAndSyntaxLevels() {
		StringBuilder expressions = new StringBuilder("return 1");
		for (int i = 0; i < 259; i++) expressions.append(",1");
		assertErrorContains(expressions.toString(), "function or expression too complex");

		String nestedBlocks = "do ".repeat(201) + "end ".repeat(201);
		assertErrorContains(nestedBlocks, "syntax levels");
	}

	@Test
	public void checkModeAcceptsMatchingModesAndRejectsMismatches() throws CompileException {
		LoadState.checkMode(null, "text");
		LoadState.checkMode(ValueFactory.valueOf("bt"), "text");
		LoadState.checkMode(ValueFactory.valueOf("bt"), "binary");
		LoadState.checkMode(ValueFactory.valueOf("t"), "text");
		LoadState.checkMode(ValueFactory.valueOf("b"), "binary");

		CompileException textAsBinary = assertThrows(CompileException.class, () ->
			LoadState.checkMode(ValueFactory.valueOf("b"), "text")
		);
		assertTrue(textAsBinary.getMessage().contains("text chunk (mode is b)"));

		CompileException binaryAsText = assertThrows(CompileException.class, () ->
			LoadState.checkMode(ValueFactory.valueOf("t"), "binary")
		);
		assertTrue(binaryAsText.getMessage().contains("binary chunk (mode is t)"));
	}

	@Test
	public void compileModeAndBytecodeFormatChecks() throws Exception {
		Prototype prototype = compile("return 42");
		ByteArrayOutputStream dumped = new ByteArrayOutputStream();
		LuaBytecodeFormat.instance().writeFunction(dumped, prototype, false);
		byte[] binary = dumped.toByteArray();
		assertEquals(0x1B, binary[0]);

		LuaState noBinary = new LuaState();
		CoreLibraries.standardGlobals(noBinary);
		CompileException noFormat = assertThrows(CompileException.class, () ->
			LuaC.compile(noBinary, new ByteArrayInputStream(binary), "=binary")
		);
		assertTrue(noFormat.getMessage().contains("attempt to load a binary chunk"));

		Varargs textMode = run(noBinary, "local f, err = load('return 1', '=text', 'b'); return f, err");
		assertTrue(textMode.arg(1).isNil());
		assertTrue(textMode.arg(2).checkString().contains("text chunk (mode is b)"));

		noBinary.globals().rawset(ValueFactory.valueOf("bin"), LuaString.valueOf(binary));
		Varargs binaryAsText = run(noBinary, "local f, err = load(bin, '=bin', 't'); return f, err");
		assertTrue(binaryAsText.arg(1).isNil());
		assertTrue(binaryAsText.arg(2).checkString().contains("binary chunk (mode is t)"));

		LuaState withBinary = LuaState.builder().bytecodeFormat(LuaBytecodeFormat.instance()).build();
		CoreLibraries.standardGlobals(withBinary);
		withBinary.globals().rawset(ValueFactory.valueOf("bin"), LuaString.valueOf(binary));
		Varargs loaded = run(withBinary, "local f, err = load(bin, '=bin', 'b'); return type(f), err");
		assertEquals("function", loaded.arg(1).checkString());
		assertTrue(loaded.arg(2).isNil());

		Prototype direct = LuaC.compile(withBinary, new ByteArrayInputStream(binary), "=binary");
		assertEquals(prototype.maxStackSize, direct.maxStackSize);
		assertEquals(prototype.code.length, direct.code.length);
	}

	@Test
	public void luaBytecodeFormatReadFunctionMapsCompileErrors() throws Throwable {
		Prototype prototype = compile("return 42");
		ByteArrayOutputStream dumped = new ByteArrayOutputStream();
		LuaBytecodeFormat.instance().writeFunction(dumped, prototype, false);
		byte[] valid = dumped.toByteArray();

		byte[] afterSignature = Arrays.copyOfRange(valid, 1, valid.length);
		InputReader validReader = new LuaC.InputStreamReader(new ByteArrayInputStream(afterSignature));
		SuspendedFunction<Prototype> validFunction = LuaBytecodeFormat.instance().readFunction(ValueFactory.valueOf("=valid"), validReader);
		assertEquals(prototype.maxStackSize, validFunction.call(new LuaState()).maxStackSize);

		byte[] badVersion = valid.clone();
		badVersion[4] = (byte) 0x51;
		InputReader badReader = new LuaC.InputStreamReader(new ByteArrayInputStream(Arrays.copyOfRange(badVersion, 1, badVersion.length)));
		SuspendedFunction<Prototype> badFunction = LuaBytecodeFormat.instance().readFunction(ValueFactory.valueOf("=bad"), badReader);
		CompileException error = assertThrows(CompileException.class, () -> badFunction.call(new LuaState()));
		assertTrue(error.getMessage().contains("version mismatch"));

		byte[] badSignature = valid.clone();
		badSignature[1] = 'X';
		InputReader signatureReader = new LuaC.InputStreamReader(new ByteArrayInputStream(Arrays.copyOfRange(badSignature, 1, badSignature.length)));
		SuspendedFunction<Prototype> signatureFunction = LuaBytecodeFormat.instance().readFunction(ValueFactory.valueOf("=bad"), signatureReader);
		CompileException signatureError = assertThrows(CompileException.class, () -> signatureFunction.call(new LuaState()));
		assertTrue(signatureError.getMessage().contains("bad signature"));
	}
}
