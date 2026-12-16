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
import org.squiddev.cobalt.compiler.LuaBytecodeFormat;
import org.squiddev.cobalt.compiler.LuaC;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Seeded mutation property for the binary chunk loader.
 */
@Timeout(value = 15, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
public class SeededBytecodeMutationPropertyTest {
	private static final long SEED = 0x5EEDB17EC0DEL;
	private static final int MUTANT_COUNT = 450;
	private static final int HEADER_SIZE = 18;
	private static final int[] BODY_COUNT_OFFSETS = {29, 33, 37, 41, 45};
	private static final int[] BOUNDARY_BYTES = {0, 1, 0x7F, 0x80, 0xFF};
	private static final int[] BOUNDARY_INTS = {-1, 0, 1, 63, 64, 0x7FFFFFFF, 0x40000000};

	private static byte[] compileValidChunk(byte[] source) throws Exception {
		LuaState state = LuaState.builder().bytecodeFormat(LuaBytecodeFormat.instance()).build();
		Prototype prototype = LuaC.compile(state, new ByteArrayInputStream(source), "=seeded-bytecode-source");
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		LuaBytecodeFormat.instance().writeFunction(out, prototype, false);
		return out.toByteArray();
	}

	private static byte[] mutate(Random random, byte[] valid, int mutantIndex) {
		byte[] bytes = valid.clone();
		int kind = mutantIndex % 5;
		switch (kind) {
			case 0 -> {
				int length = random.nextInt(valid.length);
				byte[] truncated = new byte[length];
				System.arraycopy(valid, 0, truncated, 0, length);
				return truncated;
			}
			case 1 -> {
				int flips = 1 + random.nextInt(4);
				for (int i = 0; i < flips; i++) {
					int position = random.nextInt(bytes.length);
					bytes[position] ^= (byte) (1 << random.nextInt(8));
				}
			}
			case 2 -> {
				int writes = 1 + random.nextInt(4);
				for (int i = 0; i < writes; i++) {
					bytes[random.nextInt(bytes.length)] = (byte) random.nextInt(256);
				}
			}
			case 3 -> {
				int position = random.nextInt(HEADER_SIZE);
				bytes[position] = (byte) BOUNDARY_BYTES[random.nextInt(BOUNDARY_BYTES.length)];
			}
			default -> {
				int offset = BODY_COUNT_OFFSETS[random.nextInt(BODY_COUNT_OFFSETS.length)];
				int value = BOUNDARY_INTS[random.nextInt(BOUNDARY_INTS.length)];
				if (offset + 4 <= bytes.length) {
					bytes[offset] = (byte) value;
					bytes[offset + 1] = (byte) (value >>> 8);
					bytes[offset + 2] = (byte) (value >>> 16);
					bytes[offset + 3] = (byte) (value >>> 24);
				} else {
					bytes[random.nextInt(bytes.length)] = (byte) value;
				}
			}
		}
		return bytes;
	}

	@Test
	public void seededBytecodeMutantsFailWithCompileErrorsOnly() throws Exception {
		byte[] source = """
			local function fib(n)
				local a, b = 0, 1
				for i = 1, n do
					a, b = b, a + b
				end
				return a
			end
			local t = {1, 2, 3, label = "hello"}
			local s = "abc" .. 12
			return fib(10), t.label, #s, (1 + 2) * 3
			""".getBytes(StandardCharsets.UTF_8);

		byte[] valid = compileValidChunk(source);
		LuaState state = LuaState.builder().bytecodeFormat(LuaBytecodeFormat.instance()).build();

		Prototype validPrototype = LuaC.compile(state, new ByteArrayInputStream(valid), "=seeded-bytecode-valid");
		assertNotNull(validPrototype);

		Random random = new Random(SEED);
		int compiled = 0;
		int rejected = 0;
		for (int mutantIndex = 0; mutantIndex < MUTANT_COUNT; mutantIndex++) {
			byte[] mutant = mutate(random, valid, mutantIndex);
			try {
				Prototype prototype = LuaC.compile(state, new ByteArrayInputStream(mutant), "=seeded-bytecode-mutant");
				assertNotNull(prototype, "mutant " + mutantIndex + " compiled to null");
				compiled++;
			} catch (CompileException | LuaError expected) {
				rejected++;
			} catch (Throwable unexpected) {
				throw new AssertionError(
					"mutant " + mutantIndex + " (kind " + (mutantIndex % 5) + ", length " + mutant.length
						+ ") threw unchecked " + unexpected.getClass().getName() + ": " + unexpected.getMessage(),
					unexpected
				);
			}
		}

		if (compiled + rejected != MUTANT_COUNT) {
			throw new AssertionError("unexpected mutant accounting: compiled=" + compiled + ", rejected=" + rejected);
		}
	}
}
