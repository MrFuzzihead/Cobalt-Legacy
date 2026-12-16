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
package org.squiddev.cobalt.compiler;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaString;
import org.squiddev.cobalt.LuaThread;
import org.squiddev.cobalt.Prototype;
import org.squiddev.cobalt.Varargs;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class LexHardeningTest {
	private static Prototype compile(String source) throws CompileException, LuaError {
		return LuaC.compile(
			new LuaState(),
			new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)),
			"=source"
		);
	}

	private static Varargs run(String source) throws CompileException, LuaError {
		LuaState state = new LuaState();
		return LuaThread.runMain(
			state,
			LoadState.load(state, new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)), "=source", state.globals())
		);
	}

	private static byte[] bytesOf(LuaString string) {
		byte[] bytes = new byte[string.length()];
		for (int i = 0; i < bytes.length; i++) bytes[i] = string.byteAt(i);
		return bytes;
	}

	private static Lex emptyLex() {
		LuaString name = LuaString.valueOf("=source");
		InputReader reader = new InputReader() {
			@Override
			public int read() {
				return -1;
			}

			@Override
			public int resume(Varargs varargs) {
				return -1;
			}
		};
		return new Lex(name, name, reader, -1);
	}

	@Test
	public void reservedWordsAndGoto() throws Exception {
		Map<String, String> snippets = new LinkedHashMap<>();
		snippets.put("and", "return true and false");
		snippets.put("break", "while true do break end");
		snippets.put("do", "do end");
		snippets.put("else", "if true then else end");
		snippets.put("elseif", "if false then elseif true then end");
		snippets.put("end", "if true then end");
		snippets.put("false", "return false");
		snippets.put("for", "for i = 1, 1 do end");
		snippets.put("function", "return function() end");
		snippets.put("if", "if true then end");
		snippets.put("in", "for k in pairs({}) do end");
		snippets.put("local", "local x = 1");
		snippets.put("nil", "return nil");
		snippets.put("not", "return not true");
		snippets.put("or", "return false or true");
		snippets.put("repeat", "repeat until true");
		snippets.put("return", "return 1");
		snippets.put("then", "if true then end");
		snippets.put("true", "return true");
		snippets.put("until", "repeat until true");
		snippets.put("while", "while false do end");
		for (Map.Entry<String, String> entry : snippets.entrySet()) {
			assertTrue(Lex.isReserved(LuaString.valueOf(entry.getKey())), entry.getKey());
			compile(entry.getValue());
		}

		assertFalse(Lex.isReserved(LuaString.valueOf("goto")));
		compile("do goto done ::done:: end");

		CompileException missing = assertThrows(CompileException.class, () -> compile("goto missing"));
		assertTrue(missing.getMessage().contains("no visible label 'missing' for <goto>"));
		CompileException outsideLoop = assertThrows(CompileException.class, () -> compile("break"));
		assertTrue(outsideLoop.getMessage().contains("break outside loop"));

		for (String name : List.of("andd", "elseifx", "functio", "functionx", "goto1", "goto_", "Goto", "AND", "while_", "nil0", "e")) {
			assertFalse(Lex.isReserved(LuaString.valueOf(name)), name);
			compile("local " + name + " = 1\nreturn " + name);
		}
	}

	@Test
	public void tokenBufferGrowthBoundaries() throws Exception {
		int[] lengths = {1, 2, 15, 31, 32, 33, 63, 64, 65, 66, 130, 131, 132, 257, 258, 259, 1024, 4097};
		for (int length : lengths) {
			String id = length == 1 ? "v" : "v" + "a".repeat(length - 2) + "z";
			String source = "local " + id + " = 1\nreturn " + id;
			Prototype prototype = compile(source);

			assertEquals(1, prototype.locals.length);
			LuaString name = prototype.locals[0].name;
			assertEquals(length, name.length());
			assertEquals(id, name.toString());
			assertEquals(1, prototype.lineInfo[0]);
			assertEquals(length + 11, prototype.columnInfo[0]);
			assertEquals(2, prototype.lineInfo[prototype.lineInfo.length - 1]);
			assertEquals(length + 8, prototype.columnInfo[prototype.columnInfo.length - 1]);

			Varargs result = run(source);
			assertEquals(1, result.arg(1).checkInteger());
		}
	}

	@Test
	public void longStringsAndCommentsPreserveBytesAndLines() throws Exception {
		String longText = "abcde".repeat(200);
		String comment = "--[==[" + "comment ".repeat(100) + "\n" + "more".repeat(100) + "]==]";
		String rawString = longText + "\n" + longText;
		String source = comment + "\nreturn [==[" + rawString + "]==]";

		byte[] expected = rawString.getBytes(StandardCharsets.UTF_8);
		LuaString value = (LuaString) run(source).arg(1);
		assertEquals(expected.length, value.length());
		assertArrayEquals(expected, bytesOf(value));

		CompileException unfinished = assertThrows(CompileException.class, () -> compile(comment + "\nreturn [[unfinished"));
		assertTrue(unfinished.getMessage().contains("unfinished long string (started at line 3)"));
		CompileException afterString = assertThrows(CompileException.class, () ->
			compile(comment + "\nlocal x = [==[" + rawString + "]==]\nreturn )")
		);
		assertTrue(afterString.getMessage().contains("source:5:"), afterString.getMessage());
	}

	@Test
	public void longQuotedStringWithEscapes() throws Exception {
		String source = "return \"" + "a".repeat(100) + "\\n\\x42\\u{20AC}" + "b".repeat(100) + "\"";
		byte[] expected = ("a".repeat(100) + "\nB\u20AC" + "b".repeat(100)).getBytes(StandardCharsets.UTF_8);
		LuaString value = (LuaString) run(source).arg(1);
		assertEquals(expected.length, value.length());
		assertArrayEquals(expected, bytesOf(value));
	}

	@Test
	public void nonAsciiStringsAndTokens() throws Exception {
		String text = "caf\u00e9 \u4e16\u754c";
		byte[] expected = text.getBytes(StandardCharsets.UTF_8);
		LuaString value = (LuaString) run("return \"" + text + "\"").arg(1);
		assertEquals(expected.length, value.length());
		assertArrayEquals(expected, bytesOf(value));

		assertFalse(Lex.isReserved(LuaString.valueOf("caf\u00e9")));
		assertFalse(Lex.isReserved(LuaString.valueOf(new byte[]{'a', 'n', 'd', (byte) 0xC3}, 0, 4)));

		// Non-ASCII bytes are not valid identifier bytes and are rejected by the parser.
		byte[] nonAscii = {(byte) 0xC3, (byte) 0xA9};
		LuaState state = new LuaState();
		assertThrows(CompileException.class, () ->
			LuaC.compile(state, new ByteArrayInputStream(nonAscii), "=source")
		);
	}

	@Test
	public void internerIsPerLexerAndThreadSafe() throws Exception {
		byte[] bytes = new byte[96];
		Arrays.fill(bytes, (byte) 'x');
		bytes[0] = 'y';
		bytes[bytes.length - 1] = 'z';

		Lex lex = emptyLex();
		LuaString fromBytes = lex.newString(bytes, 0, bytes.length);
		assertSame(fromBytes, lex.newString(bytes, 0, bytes.length));
		assertSame(fromBytes, lex.newString(new String(bytes, StandardCharsets.ISO_8859_1)));

		byte[] padded = new byte[bytes.length + 4];
		System.arraycopy(bytes, 0, padded, 2, bytes.length);
		assertSame(fromBytes, lex.newString(padded, 2, bytes.length));

		LuaString otherValue = emptyLex().newString(bytes, 0, bytes.length);
		assertNotSame(fromBytes, otherValue);
		assertEquals(fromBytes, otherValue);

		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Callable<LuaString> task = () -> {
				Lex threadLex = emptyLex();
				LuaString value = threadLex.newString(bytes, 0, bytes.length);
				for (int i = 0; i < 1000; i++) assertSame(value, threadLex.newString(bytes, 0, bytes.length));
				return value;
			};
			Future<LuaString> futureA = executor.submit(task);
			Future<LuaString> futureB = executor.submit(task);
			LuaString valueA = futureA.get(5, TimeUnit.SECONDS);
			LuaString valueB = futureB.get(5, TimeUnit.SECONDS);
			assertNotSame(valueA, valueB);
			assertEquals(valueA, valueB);
		} finally {
			executor.shutdownNow();
		}
	}
}
