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
package org.squiddev.cobalt.table;

import org.junit.jupiter.api.Test;
import org.squiddev.cobalt.*;
import org.squiddev.cobalt.compiler.LoadState;
import org.squiddev.cobalt.function.LibFunction;
import org.squiddev.cobalt.lib.CoreLibraries;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.squiddev.cobalt.Constants.NIL;
import static org.squiddev.cobalt.ValueFactory.valueOf;

public class TableOptimizationTest {
	private static final Field METATABLE_FLAGS;

	static {
		try {
			METATABLE_FLAGS = LuaTable.class.getDeclaredField("metatableFlags");
			METATABLE_FLAGS.setAccessible(true);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	private static int flags(LuaTable table) throws ReflectiveOperationException {
		return METATABLE_FLAGS.getInt(table);
	}

	@Test
	public void testCachedMetamethodInvalidation() throws Exception {
		LuaState state = new LuaState();
		LuaTable target = new LuaTable();
		LuaTable mt = new LuaTable();
		target.setMetatable(state, mt);

		LuaValue f1 = LibFunction.create(s -> NIL);
		LuaValue f2 = LibFunction.create(s -> NIL);

		// Cache the absence of __index and __len.
		assertEquals(NIL, mt.rawget(CachedMetamethod.INDEX));
		assertEquals(NIL, mt.rawget(CachedMetamethod.LEN));
		int cached = flags(mt);
		assertTrue((cached & (1 << CachedMetamethod.INDEX.ordinal())) != 0);
		assertTrue((cached & (1 << CachedMetamethod.LEN.ordinal())) != 0);

		// An unrelated write must preserve cached absences, including through trySet/newKey.
		mt.rawset("other", valueOf(1));
		TableOperations.setValue(mt, valueOf("other2"), valueOf(2));
		assertEquals(cached, flags(mt));

		// Writing __index invalidates only __index, leaving __len cached.
		TableOperations.setValue(mt, CachedMetamethod.INDEX.getKey(), f1);
		assertEquals(f1, mt.rawget(CachedMetamethod.INDEX));
		int afterIndex = flags(mt);
		assertTrue((afterIndex & (1 << CachedMetamethod.INDEX.ordinal())) == 0);
		assertTrue((afterIndex & (1 << CachedMetamethod.LEN.ordinal())) != 0);

		// Clearing the field makes it absent again, and reinserting it (through the existing node) works.
		TableOperations.setValue(mt, CachedMetamethod.INDEX.getKey(), NIL);
		assertEquals(NIL, mt.rawget(CachedMetamethod.INDEX));
		mt.rawset(CachedMetamethod.INDEX.getKey(), f2);
		assertEquals(f2, mt.rawget(CachedMetamethod.INDEX));

		// New keys inserted into an empty table invalidate the matching cache too.
		LuaTable fresh = new LuaTable();
		assertEquals(NIL, fresh.rawget(CachedMetamethod.NEWINDEX));
		TableOperations.setValue(fresh, CachedMetamethod.NEWINDEX.getKey(), f1);
		assertEquals(f1, fresh.rawget(CachedMetamethod.NEWINDEX));
	}

	@Test
	public void testTrySetInsertionAndRehash() throws Exception {
		LuaTable t = new LuaTable();
		for (int i = 0; i < 100; i++) {
			TableOperations.setValue(t, valueOf("key_" + i), valueOf(i));
		}
		for (int i = 0; i < 100; i++) {
			assertEquals(valueOf(i), t.rawget("key_" + i));
		}
		assertEquals(100, t.size());

		// Deletion and reinsertion through trySet.
		TableOperations.setValue(t, valueOf("key_50"), NIL);
		assertEquals(NIL, t.rawget("key_50"));
		TableOperations.setValue(t, valueOf("key_50"), valueOf(500));
		assertEquals(valueOf(500), t.rawget("key_50"));

		// Insertion starting from an empty hash part rehashes and retries.
		LuaTable small = new LuaTable(0, 1);
		TableOperations.setValue(small, LuaString.valueOf("a"), valueOf(1));
		TableOperations.setValue(small, LuaString.valueOf("b"), valueOf(2));
		TableOperations.setValue(small, LuaString.valueOf("c"), valueOf(3));
		assertEquals(valueOf(1), small.rawget("a"));
		assertEquals(valueOf(2), small.rawget("b"));
		assertEquals(valueOf(3), small.rawget("c"));

		// Table keys collide frequently and exercise collision chains.
		LuaTable collisions = new LuaTable(0, 1);
		LuaValue[] keys = new LuaValue[64];
		for (int i = 0; i < keys.length; i++) {
			keys[i] = new LuaTable();
			TableOperations.setValue(collisions, keys[i], valueOf(i));
		}
		for (int i = 0; i < keys.length; i++) {
			assertEquals(valueOf(i), collisions.rawget(keys[i]));
		}
	}

	@Test
	public void testTrySetNormalizationAndWeakTables() throws Exception {
		LuaTable t = new LuaTable();
		TableOperations.setValue(t, LuaDouble.valueOf(-0.0), valueOf("zero"));
		assertEquals(valueOf("zero"), t.rawget(0));
		TableOperations.setValue(t, valueOf(0), valueOf("updated"));
		assertEquals(valueOf("updated"), t.rawget(LuaDouble.valueOf(-0.0)));

		LuaTable weak = new LuaTable();
		LuaTable mt = new LuaTable();
		mt.rawset("__mode", valueOf("v"));
		weak.setMetatable(null, mt);

		LuaValue value = new LuaTable();
		TableOperations.setValue(weak, valueOf("v"), value);
		assertSame(value, weak.rawget("v"));
		TableOperations.setValue(weak, valueOf("v"), NIL);
		assertEquals(NIL, weak.rawget("v"));
		TableOperations.setValue(weak, valueOf(1), value);
		assertSame(value, weak.rawget(1));

		// Invalid keys still report Lua errors rather than IllegalArgumentException.
		assertTrySetLuaError(t, NIL);
		assertTrySetLuaError(t, LuaDouble.valueOf(Double.NaN));
	}

	private static void assertTrySetLuaError(LuaTable table, LuaValue key) {
		RuntimeException e = assertThrows(RuntimeException.class, () -> TableOperations.setValue(table, key, valueOf(1)));
		Throwable cause = e;
		while (cause != null && !(cause instanceof LuaError)) cause = cause.getCause();
		assertNotNull(cause, "Expected LuaError in cause chain");
	}

	@Test
	public void testMoveArrayCopyAndFallback() {
		LuaTable t = new LuaTable(6, 0);
		for (int i = 1; i <= 6; i++) t.rawset(i, valueOf(i * 10));

		// Overlapping forward move.
		t.move(1, 3, 4);
		int[] expectedForward = {10, 20, 10, 20, 30, 40};
		for (int i = 1; i <= 6; i++) assertEquals(valueOf(expectedForward[i - 1]), t.rawget(i));

		// Overlapping backward move.
		t = new LuaTable(6, 0);
		for (int i = 1; i <= 6; i++) t.rawset(i, valueOf(i * 10));
		t.move(3, 1, 4);
		int[] expectedBackward = {30, 40, 50, 60, 50, 60};
		for (int i = 1; i <= 6; i++) assertEquals(valueOf(expectedBackward[i - 1]), t.rawget(i));

		// Preserve holes and fall back for hash/negative ranges.
		t = new LuaTable(5, 0);
		t.rawset(1, valueOf("a"));
		t.rawset(5, valueOf("e"));
		t.move(1, 2, 4);
		assertEquals(valueOf("a"), t.rawget(1));
		assertEquals(valueOf("a"), t.rawget(2));
		assertEquals(NIL, t.rawget(5));
		t.rawset(-2, valueOf("neg"));
		t.move(-2, 3, 1);
		assertEquals(valueOf("neg"), t.rawget(3));

		// Weak values take the regular path so weak references remain valid.
		LuaTable weak = new LuaTable(5, 0);
		LuaTable mt = new LuaTable();
		mt.rawset("__mode", valueOf("v"));
		weak.setMetatable(null, mt);
		LuaValue[] values = new LuaValue[5];
		for (int i = 0; i < 5; i++) {
			values[i] = new LuaTable();
			weak.rawset(i + 1, values[i]);
		}
		weak.move(1, 2, 4);
		assertSame(values[0], weak.rawget(2));
		assertSame(values[1], weak.rawget(3));
		assertSame(values[2], weak.rawget(4));
		assertSame(values[3], weak.rawget(5));
	}

	@Test
	public void testTableLibraryMoveAndSortFastPaths() throws Throwable {
		runLua("""
			local t = {1, 2, 3, 4, 5}
			table.move(t, 1, 4, 2)
			assert(t[1] == 1 and t[2] == 1 and t[3] == 2 and t[4] == 3 and t[5] == 4)

			local src, dst = {10, 20, 30}, {}
			table.move(src, 1, 3, 2, dst)
			assert(dst[2] == 10 and dst[3] == 20 and dst[4] == 30)

			local a = {5, 1, 4, 2, 3}
			table.sort(a)
			assert(a[1] == 1 and a[2] == 2 and a[3] == 3 and a[4] == 4 and a[5] == 5)

			local s = {"delta", "alpha", "charlie", "bravo"}
			table.sort(s)
			assert(s[1] == "alpha" and s[2] == "bravo" and s[3] == "charlie" and s[4] == "delta")

			-- Duplicates fall back to heap sort, mixed values still error.
			local d = {2, 1, 2}
			table.sort(d)
			assert(d[1] == 1 and d[2] == 2 and d[3] == 2)
			local mixed = {1, "a"}
			local ok, err = pcall(table.sort, mixed)
			assert(not ok and err:match("attempt to compare"))
			""");
	}

	private static void runLua(String code) throws Throwable {
		LuaState state = LuaState.builder().build();
		CoreLibraries.standardGlobals(state);
		LuaThread.runMain(state, LoadState.load(
			state,
			new ByteArrayInputStream(code.getBytes(StandardCharsets.UTF_8)),
			"=table-optimization-test",
			state.globals()
		));
	}
}
