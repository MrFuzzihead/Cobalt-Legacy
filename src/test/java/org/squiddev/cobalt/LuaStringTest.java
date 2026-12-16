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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
}
