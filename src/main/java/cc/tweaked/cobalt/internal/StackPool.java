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
package cc.tweaked.cobalt.internal;

import org.checkerframework.checker.nullness.qual.Nullable;
import org.squiddev.cobalt.Constants;
import org.squiddev.cobalt.LuaValue;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * Per-thread pool of Lua interpreter stacks.
 * <p>
 * Stacks are only returned to the pool when their frame is popped normally. Every slot is cleared to
 * {@link Constants#NIL} before the array is retained, so a reused stack cannot leak values across calls, states, or
 * threads. Arrays are matched by exact length, and retention is bounded both by array count and total slot count.
 */
public final class StackPool {
	/**
	 * The maximum stack length we will pool. Larger arrays are cleared and left to the garbage collector.
	 */
	private static final int MAX_POOLED_LENGTH = Constants.NILS.length;

	private static final int MAX_ARRAYS = 64;
	private static final int MAX_SLOTS = 4096;

	private static final ThreadLocal<@Nullable Pool> POOL = ThreadLocal.withInitial(Pool::new);

	private StackPool() {
	}

	private static Pool pool() {
		Pool pool = POOL.get();
		if (pool == null) {
			pool = new Pool();
			POOL.set(pool);
		}
		return pool;
	}

	/**
	 * Obtain a stack array of the given length, initialized to {@link Constants#NIL}.
	 *
	 * @param length The requested stack length.
	 * @return The stack array.
	 */
	public static LuaValue[] acquire(int length) {
		if (length > 0 && length <= MAX_POOLED_LENGTH) {
			Pool pool = pool();
			ArrayDeque<LuaValue[]> bucket = pool.buckets[length];
			if (bucket != null) {
				LuaValue[] stack = bucket.pollLast();
				if (stack != null) {
					pool.arrays--;
					pool.slots -= length;
					return stack;
				}
			}
		}

		LuaValue[] stack = new LuaValue[length];
		System.arraycopy(Constants.NILS, 0, stack, 0, length);
		return stack;
	}

	/**
	 * Release a stack array, clearing all slots to {@link Constants#NIL}.
	 *
	 * @param stack The stack to release. May be {@code null}.
	 */
	public static void release(LuaValue[] stack) {
		if (stack == null) return;

		Arrays.fill(stack, Constants.NIL);

		int length = stack.length;
		if (length <= 0 || length > MAX_POOLED_LENGTH) return;

		Pool pool = pool();
		if (pool.arrays >= MAX_ARRAYS || pool.slots + length > MAX_SLOTS) return;

		ArrayDeque<LuaValue[]> bucket = pool.buckets[length];
		if (bucket == null) {
			bucket = new ArrayDeque<>(4);
			pool.buckets[length] = bucket;
		}

		bucket.addLast(stack);
		pool.arrays++;
		pool.slots += length;
	}

	private static final class Pool {
		private final ArrayDeque<LuaValue[]>[] buckets;
		private int arrays;
		private int slots;

		@SuppressWarnings("unchecked")
		private Pool() {
			buckets = (ArrayDeque<LuaValue[]>[]) new ArrayDeque<?>[MAX_POOLED_LENGTH + 1];
		}
	}
}
