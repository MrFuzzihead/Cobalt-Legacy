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

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class LuaStringTest {
	@Test
	public void substring() {
		LuaString string = LuaString.valueOf("abcdef");
		assertEquals("abcdef", string.substring(0).toString());
		assertEquals("cdef", string.substring(2).toString());
		assertEquals("", string.substring(6).toString());
		assertThrows(IndexOutOfBoundsException.class, () -> string.substring(-1));
		assertThrows(IndexOutOfBoundsException.class, () -> string.substring(7));
	}

	@Test
	public void shortSlicesAreInterned() {
		byte[] source = new byte[32];
		Arrays.fill(source, (byte) 'a');
		assertSame(LuaString.valueOf(source, 1, 20), LuaString.valueOf(source, 1, 20));

		byte[] large = new byte[64];
		Arrays.fill(large, (byte) 'b');
		assertSame(LuaString.valueOf(large, 2, 20), LuaString.valueOf(large, 2, 20));
	}

	@Test
	public void concurrentStringUsage() throws Exception {
		// Share a rope and short strings across threads so flattening/publication is exercised concurrently.
		LuaString left = LuaString.valueOf("shared-");
		LuaString right = LuaString.valueOf("value");
		LuaString shared = LuaString.valueOfStrings(new LuaValue[]{left, right}, 0, 2, left.length() + right.length());

		ExecutorService pool = Executors.newFixedThreadPool(8);
		CountDownLatch start = new CountDownLatch(1);
		List<Future<?>> futures = new ArrayList<>();
		try {
			for (int thread = 0; thread < 8; thread++) {
				futures.add(pool.submit(() -> {
					start.await();
					for (int i = 0; i < 1000; i++) {
						assertEquals("shared-value", shared.toString());
						LuaString value = LuaString.valueOf("thread-" + (i % 32));
						assertEquals("thread-" + (i % 32), value.toString());
					}
					return null;
				}));
			}
			start.countDown();
			for (Future<?> future : futures) future.get();
		} finally {
			pool.shutdownNow();
		}
	}

	private static LuaString rope(LuaString... parts) {
		int length = 0;
		for (LuaString part : parts) length += part.length();
		return LuaString.valueOfStrings(parts, 0, parts.length, length);
	}

	private static LuaString offsetSlice(byte[] source, int offset, int length) {
		byte[] backing = new byte[length * 2];
		System.arraycopy(source, offset, backing, length / 2, length);
		return LuaString.valueOf(backing, length / 2, length);
	}

	private static LuaString compareFlatRopeAndHash(LuaString rope, LuaString flat) {
		assertEquals(flat, rope);
		assertEquals(rope, flat);
		assertEquals(0, flat.compareTo(rope));
		assertEquals(0, rope.compareTo(flat));
		assertEquals(flat.hashCode(), rope.hashCode());
		return rope;
	}

	@Test
	public void ropeCompareEqualsAndHashMatchFlat() {
		String text = "the quick brown fox jumps over the lazy dog while the happy dog sleeps peacefully";
		byte[] bytes = text.getBytes(StandardCharsets.ISO_8859_1);
		LuaString flat = LuaString.valueOf(text);
		LuaString rope = rope(
			offsetSlice(bytes, 0, 34),
			offsetSlice(bytes, 34, 33),
			offsetSlice(bytes, 67, bytes.length - 67)
		);
		assertEquals(bytes.length, rope.length());
		compareFlatRopeAndHash(rope, flat);

		// Nested ropes compare equal to a flat string and each other.
		LuaString nested = rope(
			offsetSlice(bytes, 0, 34),
			offsetSlice(bytes, 34, 33),
			offsetSlice(bytes, 67, bytes.length - 67)
		);
		LuaString firstHalf = rope(offsetSlice(bytes, 0, 34), offsetSlice(bytes, 34, 33));
		LuaString outer = rope(firstHalf, offsetSlice(bytes, 67, bytes.length - 67));
		compareFlatRopeAndHash(outer, flat);
		compareFlatRopeAndHash(outer, nested);
		assertEquals(outer, nested);
	}

	@Test
	public void ropeCompareHandlesUnsignedBytesPrefixesAndEmptyStrings() {
		byte[] highBytes = new byte[80];
		byte[] lowBytes = new byte[80];
		Arrays.fill(highBytes, (byte) 'a');
		Arrays.fill(lowBytes, (byte) 'a');
		highBytes[79] = (byte) 0x80;
		lowBytes[79] = (byte) 0x7F;
		LuaString highRope = rope(LuaString.valueOf(highBytes, 0, 40), LuaString.valueOf(highBytes, 40, 40));
		LuaString lowFlat = LuaString.valueOf(lowBytes);
		assertEquals(Byte.compareUnsigned((byte) 0x80, (byte) 0x7F), highRope.compareTo(lowFlat));
		assertTrue(lowFlat.compareTo(highRope) < 0);
		assertNotEquals(highRope, lowFlat);

		byte[] longBytes = new byte[80];
		Arrays.fill(longBytes, (byte) 'z');
		LuaString longer = rope(LuaString.valueOf(longBytes, 0, 40), LuaString.valueOf(longBytes, 40, 40));
		LuaString shorter = rope(
			LuaString.valueOf(longBytes, 0, 40),
			LuaString.valueOf(longBytes, 40, 39)
		);
		assertTrue(longer.compareTo(shorter) > 0);
		assertTrue(shorter.compareTo(longer) < 0);
		assertNotEquals(longer, shorter);

		LuaString empty = LuaString.valueOf("");
		assertEquals(empty, LuaString.valueOf(""));
		assertEquals(empty.hashCode(), LuaString.valueOf("").hashCode());
		assertTrue(longer.compareTo(empty) > 0);
		assertTrue(empty.compareTo(longer) < 0);
		assertNotEquals(empty, longer);
	}

	@Test
	public void longDeepRopeCompareEqualsAndHash() {
		StringBuilder builder = new StringBuilder();
		for (int i = 0; i < 1000; i++) builder.append((char) ('a' + (i % 26)));
		String text = builder.toString();
		byte[] bytes = text.getBytes(StandardCharsets.ISO_8859_1);
		LuaString flat = LuaString.valueOf(text);

		LuaString deep = offsetSlice(bytes, 0, 40);
		for (int offset = 40; offset < bytes.length; offset += 40) {
			deep = rope(deep, offsetSlice(bytes, offset, 40));
		}
		compareFlatRopeAndHash(deep, flat);
	}

	@Test
	public void concurrentRopeCompareHashAndFlatten() throws Exception {
		String text = "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ-extra-tail";
		byte[] bytes = text.getBytes(StandardCharsets.ISO_8859_1);
		LuaString flat = LuaString.valueOf(text);
		int flatHash = flat.hashCode();
		LuaString left = LuaString.valueOf(bytes, 0, 34);
		LuaString right = LuaString.valueOf(bytes, 34, bytes.length - 34);

		ExecutorService pool = Executors.newFixedThreadPool(4);
		try {
			for (int round = 0; round < 100; round++) {
				LuaString rope = rope(left, right);
				CountDownLatch start = new CountDownLatch(1);
				List<Future<?>> futures = new ArrayList<>();
				for (int thread = 0; thread < 4; thread++) {
					final int mode = thread;
					futures.add(pool.submit(() -> {
						start.await();
						for (int i = 0; i < 20; i++) {
							switch (mode) {
								case 0 -> assertEquals(text, rope.toString());
								case 1 -> assertTrue(rope.equals(flat));
								case 2 -> assertEquals(0, rope.compareTo(flat));
								default -> assertEquals(flatHash, rope.hashCode());
							}
						}
						return null;
					}));
				}
				start.countDown();
				for (Future<?> future : futures) future.get(30, TimeUnit.SECONDS);
			}
		} finally {
			pool.shutdownNow();
		}
	}
}
