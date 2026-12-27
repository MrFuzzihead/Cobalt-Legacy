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
package org.squiddev.cobalt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.squiddev.cobalt.compiler.CompileException;
import org.squiddev.cobalt.compiler.LuaC;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic seeded parser fuzzing with mutated valid sources and random byte input (issues #79 and #84).
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class SeededParserPropertyTest {
	private static final long SEED = 0x5EEDFA25E2L;
	private static final int ITERATIONS = 800;
	private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_ \t\n\r(){}[];,.#=+-*/%<>~^'\"\\\0";

	private static final String[] VALID_SOURCES = {
		"local x, y = 1, 2\nreturn x + y",
		"return { a = 1, [2] = 'three', 4, 5 }",
		"local function f(a, ...)\n  return a, select('#', ...)\nend\nreturn f(1, 2, 3)",
		"for i = 1, 10, 2 do\n  if i % 2 == 0 then break end\nend",
		"local s = [[long\nstring]] -- comment\nreturn s",
		"local t = {}\nfor k, v in pairs(t) do t[k] = v end\nreturn t",
		"repeat local x = 1 until x == 1",
		"do\n  local f = function(self, ...) return self, ... end\n  return f(1, 2)\nend",
		"return 'a\\n\\x41\\u{1F600}' .. \"b\"",
		"local a = 0x1p4 + 1e-3 + 0x10\nreturn a",
		"goto done\n::done::\nreturn 1",
		"local ok, err = pcall(function() error('boom') end)\nreturn ok, err",
		"return { [\"x\"] = 1, y = 2 }.y",
		"while false do end\nreturn 1",
		"#!shebang\nreturn 42",
	};

	private static byte[] randomBytes(Random random, int maxLength) {
		byte[] bytes = new byte[random.nextInt(maxLength + 1)];
		for (int i = 0; i < bytes.length; i++) {
			if (random.nextInt(5) == 0) bytes[i] = (byte) random.nextInt(256);
			else bytes[i] = (byte) ALPHABET.charAt(random.nextInt(ALPHABET.length()));
		}
		return bytes;
	}

	private static byte[] mutate(Random random, int iteration) {
		byte[] source = VALID_SOURCES[random.nextInt(VALID_SOURCES.length)].getBytes(StandardCharsets.UTF_8);
		if (iteration % 5 == 0) return randomBytes(random, 96);

		int mutations = 1 + random.nextInt(4);
		for (int i = 0; i < mutations; i++) {
			byte[] next;
			switch (random.nextInt(5)) {
				case 0 -> {
					if (source.length == 0) source = new byte[]{(byte) 'a'};
					byte[] copy = source.clone();
					copy[random.nextInt(copy.length)] ^= (byte) (1 << random.nextInt(8));
					next = copy;
				}
				case 1 -> {
					byte value = (byte) ALPHABET.charAt(random.nextInt(ALPHABET.length()));
					next = new byte[source.length + 1];
					int position = random.nextInt(source.length + 1);
					System.arraycopy(source, 0, next, 0, position);
					next[position] = value;
					System.arraycopy(source, position, next, position + 1, source.length - position);
				}
				case 2 -> {
					if (source.length == 0) {
						next = source;
					} else {
						int start = random.nextInt(source.length);
						int end = start + 1 + random.nextInt(source.length - start);
						next = new byte[source.length - (end - start)];
						System.arraycopy(source, 0, next, 0, start);
						System.arraycopy(source, end, next, start, source.length - end);
					}
				}
				case 3 -> {
					if (source.length == 0) {
						next = source;
					} else {
						byte[] replacement = randomBytes(random, 4);
						int start = random.nextInt(source.length);
						int end = start + 1 + random.nextInt(source.length - start);
						next = new byte[start + replacement.length + (source.length - end)];
						System.arraycopy(source, 0, next, 0, start);
						System.arraycopy(replacement, 0, next, start, replacement.length);
						System.arraycopy(source, end, next, start + replacement.length, source.length - end);
					}
				}
				default -> {
					int length = random.nextInt(source.length + 1);
					next = new byte[length];
					System.arraycopy(source, 0, next, 0, length);
				}
			}
			source = next;
			if (source.length > 256) {
				byte[] truncated = new byte[128];
				System.arraycopy(source, 0, truncated, 0, truncated.length);
				source = truncated;
			}
		}
		return source;
	}

	@Test
	public void mutatedSourcesOnlyCompileOrRaiseCompileErrors() {
		LuaState state = new LuaState();
		Random random = new Random(SEED);

		for (int i = 0; i < ITERATIONS; i++) {
			byte[] source = mutate(random, i);
			try {
				Prototype prototype = LuaC.compile(state, new ByteArrayInputStream(source), "=seeded-parser-fuzz");
				assertNotNull(prototype);
				assertTrue(prototype.maxStackSize >= 0 && prototype.maxStackSize <= LuaC.MAXSTACK, "maxStackSize at iteration " + i);
			} catch (CompileException | LuaError expected) {
				// Invalid source is expected to fail with a Lua compile error.
			} catch (Throwable unexpected) {
				throw new AssertionError(
					"parser iteration " + i + " threw unchecked " + unexpected.getClass().getName()
						+ " for source " + escape(new String(source, StandardCharsets.ISO_8859_1)),
					unexpected
				);
			}
		}
	}

	private static String escape(String value) {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (c >= 32 && c < 127) out.append(c);
			else out.append(String.format("\\x%02x", (int) c & 0xFF));
		}
		return out.toString();
	}
}
