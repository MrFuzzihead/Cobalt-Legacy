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
import org.squiddev.cobalt.Prototype;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class BytecodeLoaderTest {
	private static final int CODE_COUNT = 29;
	private static final int CONSTANTS_COUNT = 33;
	private static final int UPVALUES_COUNT = 41;
	private static final int SOURCE_SIZE = 45;
	private static final int UPVALUE_NAMES_COUNT = 57;

	private static void writeInt(ByteArrayOutputStream out, int value) {
		out.write(value & 0xFF);
		out.write((value >>> 8) & 0xFF);
		out.write((value >>> 16) & 0xFF);
		out.write((value >>> 24) & 0xFF);
	}

	private static void writeHeader(ByteArrayOutputStream out) {
		// Full binary signature: LuaC.compile consumes the leading 0x1b byte.
		out.write(0x1B);
		out.write('L'); out.write('u'); out.write('a');
		out.write(LuaBytecodeFormat.LUAC_VERSION);
		out.write(LuaBytecodeFormat.LUAC_FORMAT);
		out.write(1); // little endian
		out.write(4); // sizeof(int)
		out.write(4); // sizeof(size_t)
		out.write(4); // sizeof(Instruction)
		out.write(8); // sizeof(lua_Number)
		out.write(0); // number format
		for (byte b : LuaBytecodeFormat.LUAC_TAIL) out.write(b);
	}

	private static byte[] body(byte[] child) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		writeInt(out, 0); // lineDefined
		writeInt(out, 0); // lastLineDefined
		out.write(0); // numParams
		out.write(0); // isVarArg
		out.write(2); // maxStackSize
		writeInt(out, 0); // code
		writeInt(out, 0); // constants
		writeInt(out, child == null ? 0 : 1); // children
		if (child != null) out.writeBytes(child);
		writeInt(out, 0); // upvalues
		writeInt(out, 0); // source
		writeInt(out, 0); // lineInfo
		writeInt(out, 0); // locals
		writeInt(out, 0); // upvalue names
		return out.toByteArray();
	}

	private static byte[] validChunk() {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		writeHeader(out);
		out.writeBytes(body(null));
		return out.toByteArray();
	}

	private static byte[] chunkWithDepth(int depth) {
		byte[] child = null;
		for (int i = 0; i < depth; i++) child = body(child);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		writeHeader(out);
		out.writeBytes(child);
		return out.toByteArray();
	}

	private static void setInt(byte[] bytes, int offset, int value) {
		bytes[offset] = (byte) value;
		bytes[offset + 1] = (byte) (value >>> 8);
		bytes[offset + 2] = (byte) (value >>> 16);
		bytes[offset + 3] = (byte) (value >>> 24);
	}

	private static Prototype compile(byte[] bytes) throws CompileException, LuaError {
		LuaState state = LuaState.builder().bytecodeFormat(LuaBytecodeFormat.instance()).build();
		return LuaC.compile(state, new ByteArrayInputStream(bytes), "test");
	}

	private static void assertInvalid(byte[] bytes) {
		assertThrows(CompileException.class, () -> compile(bytes));
	}

	@Test
	public void validMinimalChunkLoads() throws Exception {
		Prototype prototype = compile(validChunk());
		assertEquals(2, prototype.maxStackSize);
	}

	@Test
	public void badSignatureIsCompileException() {
		byte[] bytes = validChunk();
		bytes[1] = 'X';
		assertInvalid(bytes);
	}

	@Test
	public void badSizeOfSizeTIsRejected() {
		byte[] bytes = validChunk();
		bytes[8] = 3;
		assertInvalid(bytes);
	}

	@Test
	public void negativeCodeCountIsRejected() {
		byte[] bytes = validChunk();
		setInt(bytes, CODE_COUNT, -1);
		assertInvalid(bytes);
	}

	@Test
	public void hugeCodeCountWithTruncatedDataIsRejected() {
		byte[] bytes = validChunk();
		setInt(bytes, CODE_COUNT, Integer.MAX_VALUE);
		byte[] truncated = new byte[CODE_COUNT + 4];
		System.arraycopy(bytes, 0, truncated, 0, truncated.length);
		assertThrows(CompileException.class, () -> compile(truncated));
	}

	@Test
	public void invalidStackAndParameterCountsAreRejected() {
		byte[] bytes = validChunk();
		bytes[28] = (byte) 251; // maxStackSize > LuaC.MAXSTACK
		assertInvalid(bytes);

		bytes = validChunk();
		bytes[26] = 1; // numParams
		bytes[28] = 0; // maxStackSize
		assertInvalid(bytes);
	}

	@Test
	public void badConstantTagIsRejected() {
		byte[] bytes = validChunk();
		setInt(bytes, CONSTANTS_COUNT, 1);
		bytes[CONSTANTS_COUNT + 4] = 0x7F;
		assertInvalid(bytes);
	}

	@Test
	public void badStringLengthsAreRejected() {
		byte[] bytes = validChunk();
		setInt(bytes, SOURCE_SIZE, -1);
		assertInvalid(bytes);

		bytes = validChunk();
		setInt(bytes, SOURCE_SIZE, 1);
		bytes[SOURCE_SIZE + 4] = 'A'; // missing terminating NUL
		assertInvalid(bytes);
	}

	@Test
	public void deeplyNestedFunctionsAreRejected() throws Exception {
		assertEquals(2, compile(chunkWithDepth(10)).maxStackSize);
		assertEquals(2, compile(chunkWithDepth(200)).maxStackSize);
		assertInvalid(chunkWithDepth(201));
	}

	@Test
	public void tooManyUpvalueNamesIsRejected() {
		byte[] bytes = validChunk();
		setInt(bytes, UPVALUE_NAMES_COUNT, 1);
		assertInvalid(bytes);
	}
}
