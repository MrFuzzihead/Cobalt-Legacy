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
import org.squiddev.cobalt.Constants;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaValue;
import org.squiddev.cobalt.Prototype;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BytecodeLoaderLimitsTest {
	private static final int BODY_START = 18;
	private static final int PARAMS_OFFSET = 26;
	private static final int MAX_STACK_OFFSET = 28;
	private static final int CODE_COUNT = 29;
	private static final int CONSTANTS_COUNT = 33;
	private static final int CHILDREN_COUNT = 37;
	private static final int UPVALUES_COUNT = 41;
	private static final int SOURCE_SIZE = 45;
	private static final int LINE_INFO_COUNT = 49;
	private static final int LOCALS_COUNT = 53;
	private static final int UPVALUE_NAMES_COUNT = 57;

	private static void writeInt(ByteArrayOutputStream out, int value, boolean littleEndian) {
		if (littleEndian) {
			out.write(value & 0xFF);
			out.write((value >>> 8) & 0xFF);
			out.write((value >>> 16) & 0xFF);
			out.write((value >>> 24) & 0xFF);
		} else {
			out.write((value >>> 24) & 0xFF);
			out.write((value >>> 16) & 0xFF);
			out.write((value >>> 8) & 0xFF);
			out.write(value & 0xFF);
		}
	}

	private static void writeLong(ByteArrayOutputStream out, long value, boolean littleEndian) {
		if (littleEndian) {
			writeInt(out, (int) value, true);
			writeInt(out, (int) (value >>> 32), true);
		} else {
			writeInt(out, (int) (value >>> 32), false);
			writeInt(out, (int) value, false);
		}
	}

	private static void writeHeader(ByteArrayOutputStream out, boolean littleEndian, int sizeofSizeT) {
		out.write(0x1B);
		out.write('L');
		out.write('u');
		out.write('a');
		out.write(LuaBytecodeFormat.LUAC_VERSION);
		out.write(LuaBytecodeFormat.LUAC_FORMAT);
		out.write(littleEndian ? 1 : 0);
		out.write(4);
		out.write(sizeofSizeT);
		out.write(4);
		out.write(8);
		out.write(0);
		for (byte b : LuaBytecodeFormat.LUAC_TAIL) out.write(b);
	}

	private static void writeMinimalBody(ByteArrayOutputStream out, boolean littleEndian, int sizeofSizeT) {
		writeInt(out, 0, littleEndian); // lineDefined
		writeInt(out, 0, littleEndian); // lastLineDefined
		out.write(0); // numParams
		out.write(0); // isVarArg
		out.write(2); // maxStackSize
		writeInt(out, 0, littleEndian); // code
		writeInt(out, 0, littleEndian); // constants
		writeInt(out, 0, littleEndian); // children
		writeInt(out, 0, littleEndian); // upvalues
		if (sizeofSizeT == 8) writeLong(out, 0, littleEndian); else writeInt(out, 0, littleEndian);
		writeInt(out, 0, littleEndian); // lineInfo
		writeInt(out, 0, littleEndian); // locals
		writeInt(out, 0, littleEndian); // upvalue names
	}

	private static byte[] chunk(boolean littleEndian, int sizeofSizeT) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		writeHeader(out, littleEndian, sizeofSizeT);
		writeMinimalBody(out, littleEndian, sizeofSizeT);
		return out.toByteArray();
	}

	private static byte[] validChunk() {
		return chunk(true, 4);
	}

	private static void setInt(byte[] bytes, int offset, int value) {
		bytes[offset] = (byte) value;
		bytes[offset + 1] = (byte) (value >>> 8);
		bytes[offset + 2] = (byte) (value >>> 16);
		bytes[offset + 3] = (byte) (value >>> 24);
	}

	private static void setLong(byte[] bytes, int offset, long value) {
		setInt(bytes, offset, (int) value);
		setInt(bytes, offset + 4, (int) (value >>> 32));
	}

	private static Prototype compile(byte[] bytes) throws CompileException, LuaError {
		LuaState state = LuaState.builder().bytecodeFormat(LuaBytecodeFormat.instance()).build();
		return LuaC.compile(state, new ByteArrayInputStream(bytes), "test");
	}

	private static CompileException assertInvalid(byte[] bytes, String messagePart) {
		CompileException error = assertThrows(CompileException.class, () -> compile(bytes));
		assertTrue(error.getMessage().contains(messagePart), "expected '" + messagePart + "' in: " + error.getMessage());
		return error;
	}

	@Test
	public void headerValidationRejectsMalformedFields() {
		byte[] bytes = validChunk();
		bytes[4] = (byte) 0x51;
		assertInvalid(bytes, "version mismatch");

		bytes = validChunk();
		bytes[5] = 1;
		assertInvalid(bytes, "incompatible");

		bytes = validChunk();
		bytes[7] = 8;
		assertInvalid(bytes, "incompatible");

		bytes = validChunk();
		bytes[8] = 5;
		assertInvalid(bytes, "incompatible");

		bytes = validChunk();
		bytes[9] = 8;
		assertInvalid(bytes, "incompatible");

		bytes = validChunk();
		bytes[10] = 4;
		assertInvalid(bytes, "incompatible");

		bytes = validChunk();
		bytes[11] = 1;
		assertInvalid(bytes, "incompatible");

		bytes = validChunk();
		bytes[12] = 0;
		assertInvalid(bytes, "incompatible");

		bytes = validChunk();
		bytes[17] ^= 1;
		assertInvalid(bytes, "incompatible");
	}

	@Test
	public void truncatedHeadersAreRejected() {
		byte[] bytes = validChunk();
		for (int length = 1; length < BODY_START; length++) {
			byte[] truncated = new byte[length];
			System.arraycopy(bytes, 0, truncated, 0, length);
			assertInvalid(truncated, length < 4 ? "bad signature" : "unexpected end of file");
		}
	}

	@Test
	public void validHeaderEndianAndSizeTVariantsLoad() throws Exception {
		assertEquals(2, compile(chunk(true, 8)).maxStackSize);
		assertEquals(2, compile(chunk(false, 4)).maxStackSize);
	}

	@Test
	public void validConstantsOfEveryTagLoad() throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		writeHeader(out, true, 4);
		writeInt(out, 0, true);
		writeInt(out, 0, true);
		out.write(0);
		out.write(0);
		out.write(2);
		writeInt(out, 0, true); // code
		writeInt(out, 5, true); // constants
		out.write(Constants.TNIL);
		out.write(Constants.TBOOLEAN);
		out.write(1);
		out.write(Constants.TBOOLEAN);
		out.write(0);
		out.write(Constants.TNUMBER);
		writeLong(out, Double.doubleToLongBits(1.5), true);
		out.write(Constants.TSTRING);
		writeInt(out, 3, true);
		out.write('h');
		out.write('i');
		out.write(0);
		writeInt(out, 0, true); // children
		writeInt(out, 0, true); // upvalues
		writeInt(out, 0, true); // source
		writeInt(out, 0, true); // lineInfo
		writeInt(out, 0, true); // locals
		writeInt(out, 0, true); // upvalue names

		Prototype prototype = compile(out.toByteArray());
		assertEquals(5, prototype.constants.length);
		assertTrue(prototype.constants[0].isNil());
		assertTrue(prototype.constants[1].toBoolean());
		assertFalse(prototype.constants[2].toBoolean());
		assertEquals(1.5, prototype.constants[3].checkDouble());
		assertEquals("hi", prototype.constants[4].checkString());
	}

	@Test
	public void bigEndianNumberConstantLoads() throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		writeHeader(out, false, 4);
		writeInt(out, 0, false);
		writeInt(out, 0, false);
		out.write(0);
		out.write(0);
		out.write(2);
		writeInt(out, 0, false); // code
		writeInt(out, 1, false); // constants
		out.write(Constants.TNUMBER);
		writeLong(out, Double.doubleToLongBits(1.5), false);
		writeInt(out, 0, false);
		writeInt(out, 0, false);
		writeInt(out, 0, false);
		writeInt(out, 0, false);
		writeInt(out, 0, false);
		writeInt(out, 0, false);

		Prototype prototype = compile(out.toByteArray());
		assertEquals(1, prototype.constants.length);
		assertEquals(1.5, prototype.constants[0].checkDouble());
	}

	@Test
	public void negativeCountsAreRejected() {
		byte[] bytes = validChunk();
		setInt(bytes, CONSTANTS_COUNT, -1);
		assertInvalid(bytes, "invalid constant count");

		bytes = validChunk();
		setInt(bytes, CHILDREN_COUNT, -1);
		assertInvalid(bytes, "invalid function count");

		bytes = validChunk();
		setInt(bytes, UPVALUES_COUNT, -1);
		assertInvalid(bytes, "invalid upvalue count");

		bytes = validChunk();
		setInt(bytes, LINE_INFO_COUNT, -1);
		assertInvalid(bytes, "invalid array size");

		bytes = validChunk();
		setInt(bytes, LOCALS_COUNT, -1);
		assertInvalid(bytes, "invalid local count");

		bytes = validChunk();
		setInt(bytes, UPVALUE_NAMES_COUNT, -1);
		assertInvalid(bytes, "invalid upvalue name count");
	}

	@Test
	public void nullStringConstantIsRejected() {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		writeHeader(out, true, 4);
		writeInt(out, 0, true);
		writeInt(out, 0, true);
		out.write(0);
		out.write(0);
		out.write(2);
		writeInt(out, 0, true); // code
		writeInt(out, 1, true); // constants
		out.write(Constants.TSTRING);
		writeInt(out, 0, true); // null string
		writeInt(out, 0, true);
		writeInt(out, 0, true);
		writeInt(out, 0, true);
		writeInt(out, 0, true);
		writeInt(out, 0, true);
		writeInt(out, 0, true);

		assertInvalid(out.toByteArray(), "bad constant");
	}

	@Test
	public void hugeSizeTStringIsRejected() {
		byte[] bytes = chunk(true, 8);
		setLong(bytes, SOURCE_SIZE, (long) Integer.MAX_VALUE + 1L);
		assertInvalid(bytes, "invalid string size");
	}

	@Test
	public void truncatedStringDataIsRejected() {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		writeHeader(out, true, 4);
		writeInt(out, 0, true);
		writeInt(out, 0, true);
		out.write(0);
		out.write(0);
		out.write(2);
		writeInt(out, 0, true); // code
		writeInt(out, 1, true); // constants
		out.write(Constants.TSTRING);
		writeInt(out, 100, true);

		assertInvalid(out.toByteArray(), "unexpected end of file");
	}

	@Test
	public void truncatedArraysAreRejected() {
		byte[] bytes = validChunk();
		setInt(bytes, CONSTANTS_COUNT, 1);
		byte[] truncated = new byte[CONSTANTS_COUNT + 4];
		System.arraycopy(bytes, 0, truncated, 0, truncated.length);
		assertInvalid(truncated, "unexpected end of file");

		bytes = validChunk();
		setInt(bytes, CHILDREN_COUNT, 1);
		truncated = new byte[CHILDREN_COUNT + 4];
		System.arraycopy(bytes, 0, truncated, 0, truncated.length);
		assertInvalid(truncated, "unexpected end of file");

		bytes = validChunk();
		setInt(bytes, UPVALUES_COUNT, 1);
		truncated = new byte[UPVALUES_COUNT + 4];
		System.arraycopy(bytes, 0, truncated, 0, truncated.length);
		assertInvalid(truncated, "unexpected end of file");

		bytes = validChunk();
		setInt(bytes, LOCALS_COUNT, 1);
		truncated = new byte[LOCALS_COUNT + 4];
		System.arraycopy(bytes, 0, truncated, 0, truncated.length);
		assertInvalid(truncated, "unexpected end of file");
	}

	@Test
	public void boundaryStackAndParameterCountsLoad() throws Exception {
		byte[] bytes = validChunk();
		bytes[MAX_STACK_OFFSET] = (byte) 250;
		Prototype maxStack = compile(bytes);
		assertEquals(250, maxStack.maxStackSize);
		assertEquals(0, maxStack.parameters);

		bytes = validChunk();
		bytes[PARAMS_OFFSET] = (byte) 250;
		bytes[MAX_STACK_OFFSET] = (byte) 250;
		Prototype maxParams = compile(bytes);
		assertEquals(250, maxParams.maxStackSize);
		assertEquals(250, maxParams.parameters);
	}
}
