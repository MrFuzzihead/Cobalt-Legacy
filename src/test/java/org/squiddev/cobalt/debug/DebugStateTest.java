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
package org.squiddev.cobalt.debug;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaThread;

import static org.junit.jupiter.api.Assertions.assertNotNull;

public class DebugStateTest {
	@Test
	public void shrinkStackRetainsActiveFrame() throws LuaError {
		LuaState state = new LuaState();
		LuaThread thread = new LuaThread(state);
		DebugState debug = thread.getDebugState();

		for (int i = 0; i < 32768; i++) debug.pushInfo();
		debug.growStackIfError();
		for (int i = 0; i < 32767; i++) debug.popInfo();

		assertNotNull(debug.getFrame(0));

		debug.shrinkStackIfError();

		assertNotNull(debug.getStack());
		assertNotNull(debug.getFrame(0));

		// Growth must still work after shrinking to a small stack.
		assertNotNull(debug.pushInfo());
		debug.popInfo();
		debug.popInfo();
	}
}
