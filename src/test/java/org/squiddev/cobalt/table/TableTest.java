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
package org.squiddev.cobalt.table;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.*;
import org.squiddev.cobalt.function.LibFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.squiddev.cobalt.ValueFactory.valueOf;

public class TableTest {
	// List/array table behavior is covered by TableArrayTest. These tests cover hash-specific behavior.
	@Test
	public void testPresizeRehashes() throws LuaError {
		// Set presize correctly moves items from the hash part to the array part.
		// See https://github.com/SquidDev/Cobalt/pull/61.
		LuaTable t = new LuaTable();
		t.rawset(7, valueOf(123));
		t.presize(8);

		assertEquals(Constants.NIL, t.next(valueOf(7)));
	}

	@Test
	public void testInvalidPreallocationsAreRejected() {
		assertThrows(IllegalArgumentException.class, () -> new LuaTable(0, 1073741825));
		assertThrows(IllegalArgumentException.class, () -> new LuaTable(-1, 0));
		assertThrows(IllegalArgumentException.class, () -> new LuaTable(0, -1));
	}

	@Test
	public void testCachedMetamethod() throws LuaError {
		var t = new LuaTable();
		var f = LibFunction.create(s -> Constants.NIL);

		// The field is absent initially.
		assertEquals(Constants.NIL, t.rawget(CachedMetamethod.INDEX));

		// After setting the field, it is now present.
		TableOperations.setValue(t, CachedMetamethod.INDEX.getKey(), f);
		assertEquals(f, t.rawget(CachedMetamethod.INDEX));

		// If we clear it, the field is no longer there.
		TableOperations.setValue(t, CachedMetamethod.INDEX.getKey(), Constants.NIL);
		assertEquals(Constants.NIL, t.rawget(CachedMetamethod.INDEX));

		// HOWEVER, the node *is* still present. So setting it again will not create a new node. Ensure that we still
		// reset the cache.
		TableOperations.setValue(t, CachedMetamethod.INDEX.getKey(), f);
		assertEquals(f, t.rawget(CachedMetamethod.INDEX));
	}
}
