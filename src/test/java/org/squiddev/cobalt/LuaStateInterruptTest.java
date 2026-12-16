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
import org.squiddev.cobalt.compiler.LuaC;
import org.squiddev.cobalt.interrupt.InterruptAction;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class LuaStateInterruptTest {
	@Test
	public void suspendWithoutActiveFrameDoesNotCrash() throws Throwable {
		AtomicInteger calls = new AtomicInteger();
		LuaState state = LuaState.builder()
			.interruptHandler(() -> {
				calls.incrementAndGet();
				return InterruptAction.SUSPEND;
			})
			.build();

		state.interrupt();
		LuaC.InputStreamReader reader = new LuaC.InputStreamReader(
			state, new ByteArrayInputStream("return 1".getBytes(StandardCharsets.UTF_8))
		);
		assertEquals('r', reader.read());

		assertEquals(1, calls.get());
		assertFalse(state.isInterrupted());
	}

	@Test
	public void interruptDuringHandlerIsNotLost() throws Throwable {
		AtomicInteger calls = new AtomicInteger();
		LuaState[] stateRef = new LuaState[1];
		LuaState state = LuaState.builder()
			.interruptHandler(() -> {
				if (calls.getAndIncrement() == 0) stateRef[0].interrupt();
				return InterruptAction.CONTINUE;
			})
			.build();
		stateRef[0] = state;

		state.interrupt();
		LuaC.InputStreamReader reader = new LuaC.InputStreamReader(state, new ByteArrayInputStream(new byte[]{'x'}));
		assertEquals('x', reader.read());
		assertEquals(1, calls.get());
		assertTrue(state.isInterrupted());

		reader = new LuaC.InputStreamReader(state, new ByteArrayInputStream(new byte[]{'y'}));
		assertEquals('y', reader.read());
		assertEquals(2, calls.get());
		assertFalse(state.isInterrupted());
	}
}
