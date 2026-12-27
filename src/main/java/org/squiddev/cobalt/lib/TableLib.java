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
package org.squiddev.cobalt.lib;

import cc.tweaked.cobalt.internal.unwind.AutoUnwind;
import cc.tweaked.cobalt.internal.unwind.SuspendedAction;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.squiddev.cobalt.*;
import org.squiddev.cobalt.debug.DebugFrame;
import org.squiddev.cobalt.function.Dispatch;
import org.squiddev.cobalt.function.LibFunction;
import org.squiddev.cobalt.function.LuaFunction;
import org.squiddev.cobalt.function.RegisteredFunction;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.squiddev.cobalt.Constants.*;
import static org.squiddev.cobalt.ValueFactory.valueOf;
import static org.squiddev.cobalt.ValueFactory.varargsOf;

/**
 * Subclass of {@link LibFunction} which implements the lua standard {@code table}
 * library.
 * <p>
 * This has been implemented to match as closely as possible the behavior in the corresponding library in C.
 *
 * @see LibFunction
 * @see CoreLibraries
 * @see <a href="http://www.lua.org/manual/5.1/manual.html#5.5">http://www.lua.org/manual/5.1/manual.html#5.5</a>
 */
public final class TableLib {
	private static final LuaValue N = LuaString.valueOf("n");

	private static final int TABLE_READ = 1;
	private static final int TABLE_WRITE = 1 << 1;
	private static final int TABLE_LEN = 1 << 2;
	// Bound preallocation requests from Lua to avoid OOM/overflow bombs.
	private static final int MAX_PREALLOC = 1 << 20;

	private TableLib() {
	}

	/**
	 * Register the table library in the given state.
	 *
	 * @param state The Lua state to register the library in.
	 * @throws LuaError If registering the library fails.
	 */
	public static void add(LuaState state) throws LuaError {
		LuaTable t = RegisteredFunction.bind(new RegisteredFunction[]{
			RegisteredFunction.of("getn", TableLib::getn),
			RegisteredFunction.of("maxn", TableLib::maxn),
			RegisteredFunction.of("create", TableLib::create),
			RegisteredFunction.ofS("remove", TableLib::remove),
			RegisteredFunction.ofS("concat", TableLib::concat),
			RegisteredFunction.ofS("insert", TableLib::insert),
			RegisteredFunction.ofS("move", TableLib::move),
			RegisteredFunction.ofV("pack", TableLib::pack),
			RegisteredFunction.ofS("sort", Sort::sort),
			RegisteredFunction.ofS("foreach", TableLib::foreach),
			RegisteredFunction.ofS("foreachi", TableLib::foreachi),
			RegisteredFunction.ofS("unpack", TableLib::unpack),
		});

		state.globals().rawset("unpack", t.rawget("unpack"));

		LibFunction.setGlobalLibrary(state, "table", t);
	}

	private static LuaValue checkTableLike(LuaState state, Varargs args, int index, int flags) throws LuaError {
		LuaValue value = args.arg(index);
		if (!(value instanceof LuaTable)) {
			LuaTable metatable = value.getMetatable(state);
			if (metatable != null
				// For each operation, check (flag => metatag!=nil).
				&& ((flags & TABLE_LEN) == 0 || !metatable.rawget(CachedMetamethod.LEN).isNil())
				&& ((flags & TABLE_READ) == 0 || !metatable.rawget(CachedMetamethod.INDEX).isNil())
				&& ((flags & TABLE_WRITE) == 0 || !metatable.rawget(CachedMetamethod.NEWINDEX).isNil())
			) {
				return value;
			}
		}

		return value.checkTable();
	}

	private static LuaValue getn(LuaState state, LuaValue arg) throws LuaError {
		// getn(table) -> number
		return valueOf(arg.checkTable().length());
	}

	private static LuaValue maxn(LuaState state, LuaValue arg) throws LuaError {
		// maxn(table) -> number
		LuaTable table = arg.checkTable();
		double max = 0;
		LuaValue k = NIL;
		while (true) {
			Varargs pair = table.next(k);
			if ((k = pair.first()).isNil()) break;
			if (k.type() == TNUMBER) max = Math.max(max, k.toDouble());
		}

		return valueOf(max);
	}

	private static LuaValue create(LuaState state, LuaValue arg1, LuaValue arg2) throws LuaError {
		// create(seq[, rest]) -> table
		int seq = arg1.checkInteger();
		int rest = arg2.optInteger(0);
		if (seq < 0 || seq > MAX_PREALLOC) throw ErrorFactory.argError(1, "out of range");
		if (rest < 0 || rest > MAX_PREALLOC) throw ErrorFactory.argError(2, "out of range");
		return new LuaTable(seq, rest);
	}

	private static void checkInsertPosition(int position, int size) throws LuaError {
		if (position < 1 || position > (long) size + 1) throw ErrorFactory.argError(2, "position out of bounds");
	}

	private static void checkRemovePosition(int position, int size) throws LuaError {
		if (position != size && (position < 1 || position > (long) size + 1)) {
			throw ErrorFactory.argError(2, "position out of bounds");
		}
	}

	private static Varargs remove(LuaState state, DebugFrame frame, Varargs args) throws LuaError, UnwindThrowable {
		// remove (table [, pos]) -> removed-ele
		LuaValue table = checkTableLike(state, args, 1, TABLE_READ | TABLE_WRITE | TABLE_LEN);

		if (table instanceof LuaTable tbl && tbl.getMetatable(state) == null) {
			// Optimized case where we can access the table directly.
			int size = tbl.length();
			int pos = args.arg(2).optInteger(size);
			checkRemovePosition(pos, size);

			LuaValue v = tbl.rawget(pos);
			if (pos < size) tbl.move(pos + 1, pos, size - pos);
			tbl.rawset(Math.max(pos, size), NIL);
			return v;
		}

		return SuspendedAction.run(frame, () -> {
			int size = OperationHelper.intLength(state, table);
			int pos = args.arg(2).optInteger(size);
			checkRemovePosition(pos, size);

			LuaValue v = OperationHelper.getTable(state, table, pos);
			int i = pos;
			for (; i < size; i++) {
				LuaValue value = OperationHelper.getTable(state, table, i + 1);
				OperationHelper.setTable(state, table, i, value);
			}
			OperationHelper.setTable(state, table, i, NIL);
			return v;
		});
	}

	/**
	 * Concatenate the contents of a table efficiently.
	 */
	private static Varargs concat(LuaState state, DebugFrame di, Varargs args) throws LuaError, UnwindThrowable {
		return SuspendedAction.run(di, () -> {
			LuaValue table = checkTableLike(state, args, 1, TABLE_READ | TABLE_LEN);
			int length = OperationHelper.intLength(state, table);

			LuaString separator = args.arg(2).optLuaString(EMPTYSTRING);
			int start = args.arg(3).optInteger(1);
			length = args.arg(4).optInteger(length);

			return concatImpl(state, table, separator, start, length);
		});
	}

	@AutoUnwind
	private static LuaValue concatImpl(LuaState state, LuaValue table, LuaString sep, int i, int j) throws LuaError, UnwindThrowable {
		// Resolve values and validate the total length before allocating the result buffer. This preserves one-shot
		// metamethod evaluation while ensuring an oversized concatenation fails with a Lua error instead of overflowing
		// Buffer's internal capacity arithmetic.
		List<LuaString> parts = new ArrayList<>();
		long totalLength = 0;
		if (i <= j) {
			LuaString first = checkConcatValue(OperationHelper.getTable(state, table, i), i);
			totalLength = checkedConcatLength(totalLength, first.length());
			parts.add(first);
			while (i < j) {
				i++;
				totalLength = checkedConcatLength(totalLength, sep.length());
				parts.add(sep);
				LuaString value = checkConcatValue(OperationHelper.getTable(state, table, i), i);
				totalLength = checkedConcatLength(totalLength, value.length());
				parts.add(value);
			}
		}

		Buffer sb = new Buffer((int) totalLength);
		for (LuaString part : parts) sb.append(part);
		return sb.toLuaString();
	}

	private static LuaString checkConcatValue(LuaValue value, int index) throws LuaError {
		if (!value.isString()) {
			throw new LuaError("invalid value (" + ErrorFactory.typeName(value) + ") at index " + index + " in table for 'concat'");
		}
		return value.checkLuaString();
	}

	private static long checkedConcatLength(long current, int extra) throws LuaError {
		long next = current + extra;
		if (next > Integer.MAX_VALUE) throw new LuaError("string length overflow");
		return next;
	}

	private static Varargs insert(LuaState state, DebugFrame frame, Varargs args) throws LuaError, UnwindThrowable {
		LuaValue table = checkTableLike(state, args, 1, TABLE_READ | TABLE_WRITE | TABLE_LEN);
		switch (args.count()) {
			case 2 -> {
				LuaValue value = args.arg(2);
				if (table instanceof LuaTable tbl && table.getMetatable(state) == null) {
					// Optimized case where we can access the table directly.
					tbl.rawset(tbl.length() + 1, value);
					return NONE;
				}

				return SuspendedAction.run(frame, () -> {
					int length = OperationHelper.intLength(state, table);
					OperationHelper.setTable(state, table, length + 1, value);
					return NONE;
				});
			}
			case 3 -> {
				int position = args.arg(2).checkInteger();
				LuaValue value = args.arg(3);

				if (table instanceof LuaTable tbl && table.getMetatable(state) == null) {
					// Optimized case where we can access the table directly.
					int size = tbl.length();
					checkInsertPosition(position, size);
					tbl.move(position, position + 1, size + 1 - position);
					tbl.rawset(position, value);
					return NONE;
				}

				return SuspendedAction.run(frame, () -> {
					int size = OperationHelper.intLength(state, table);
					checkInsertPosition(position, size);
					for (int i = size + 1; i > position; i--) {
						OperationHelper.setTable(state, table, i, OperationHelper.getTable(state, table, i - 1));
					}
					OperationHelper.setTable(state, table, position, value);
					return NONE;
				});
			}
			default -> {
				throw new LuaError("wrong number of arguments to \"insert\"");
			}
		}
	}

	private static Varargs move(LuaState state, DebugFrame frame, Varargs args) throws LuaError, UnwindThrowable {
		int from = args.arg(2).checkInteger();
		int end = args.arg(3).checkInteger();
		int to = args.arg(4).checkInteger();
		LuaValue source = checkTableLike(state, args, 1, TABLE_READ);
		LuaValue dest = checkTableLike(state, args, args.arg(5).isNil() ? 1 : 5, TABLE_WRITE);

		if (end < from) return dest;

		int count = end - from + 1;

		// Some additional overflow sanity checks.
		if (from < 1 && end >= Integer.MAX_VALUE + from) {
			throw ErrorFactory.argError(3, "too many elements to move");
		}
		if (to > Integer.MAX_VALUE - count + 1) {
			throw ErrorFactory.argError(4, "destination wrap around");
		}

		// If we're moving within the current table and have no metamethods, go through the table directly -
		// should be more optimal.
		if (source == dest && source instanceof LuaTable table && source.getMetatable(state) == null) {
			table.move(from, to, count);
			return table;
		}

		// Plain tables need no metamethod handling, so use raw accesses directly instead of the yielding path.
		if (source instanceof LuaTable src && src.getMetatable(state) == null
			&& dest instanceof LuaTable dst && dst.getMetatable(state) == null) {
			for (int i = 0; i < count; i++) dst.rawset(to + i, src.rawget(from + i));
			return dst;
		}

		// Otherwise do the "proper implementation.
		return SuspendedAction.run(frame, () -> {
			if (to >= from + count || to <= from || !OperationHelper.eq(state, source, dest)) {
				for (int i = 0; i < count; i++) {
					LuaValue value = OperationHelper.getTable(state, source, from + i);
					OperationHelper.setTable(state, dest, to + i, value);
				}
			} else {
				for (int i = count - 1; i >= 0; i--) {
					LuaValue value = OperationHelper.getTable(state, source, from + i);
					OperationHelper.setTable(state, dest, to + i, value);
				}
			}
			return dest;
		});
	}

	/**
	 * Implement {@code table.pack}.
	 *
	 * @param state The current Lua state.
	 * @param args  The values to pack.
	 * @return A table containing the values and an {@code n} field.
	 * @throws LuaError If packing fails.
	 */
	public static LuaValue pack(LuaState state, Varargs args) throws LuaError {
		int count = args.count();
		LuaTable table = new LuaTable(count, 1);
		for (int i = 1; i <= count; i++) table.rawset(i, args.arg(i));
		table.rawset(N, valueOf(count));
		return table;
	}

	// "sort" (table [, comp]) -> void
	private static class Sort {

		private static Varargs sort(LuaState state, DebugFrame di, Varargs args) throws LuaError, UnwindThrowable {
			LuaValue table = checkTableLike(state, args, 1, TABLE_READ | TABLE_WRITE | TABLE_LEN);

			if (table instanceof LuaTable plain && plain.getMetatable(state) == null && args.arg(2).isNil()) {
				int n = plain.length();
				if (n <= 1) return NONE;
				if (tryFastSort(plain, n)) return NONE;
			}

			return SuspendedAction.run(di, () -> {
				int n = OperationHelper.intLength(state, table);

				LuaFunction compare = args.arg(2).optFunction(null);
				if (n > 1) heapSort(state, table, n, compare);
				return NONE;
			});
		}

		/**
		 * Sort plain tables containing only integer values using a primitive sort without going through the yielding
		 * path. If the table contains duplicates, fall back to the heap sort so tie ordering is unchanged.
		 */
		private static boolean tryFastSort(LuaTable table, int n) {
			LuaValue[] values = new LuaValue[n];
			long[] keys = new long[n];
			for (int i = 0; i < n; i++) {
				LuaValue value = table.rawget(i + 1);
				if (!(value instanceof LuaInteger integer)) return false;
				values[i] = value;
				// Signed integer value in the high bits, original index in the low bits.
				keys[i] = ((long) integer.intValue() << 32) | i;
			}

			Arrays.sort(keys);

			// Equal values can be reordered by Arrays.sort differently to heapSort. Fall back in that case.
			for (int i = 1; i < n; i++) {
				if ((int) (keys[i - 1] >> 32) == (int) (keys[i] >> 32)) return false;
			}

			for (int i = 0; i < n; i++) table.rawset(i + 1, values[(int) keys[i]]);
			return true;
		}

		@AutoUnwind
		private static void heapSort(LuaState state, LuaValue table, int count, @Nullable LuaFunction compare) throws LuaError, UnwindThrowable {
			for (int start = count / 2 - 1; start >= 0; start--) {
				siftDown(state, table, start, count - 1, compare);
			}

			for (int end = count - 1; end > 0; ) {
				LuaValue endValue = OperationHelper.getTable(state, table, end + 1);
				LuaValue startValue = OperationHelper.getTable(state, table, 1);
				OperationHelper.setTable(state, table, end + 1, startValue);
				OperationHelper.setTable(state, table, 1, endValue);

				siftDown(state, table, 0, --end, compare);
			}
		}

		@AutoUnwind
		private static void siftDown(LuaState state, LuaValue table, int start, int end, @Nullable LuaFunction compare) throws LuaError, UnwindThrowable {
			LuaValue rootValue = OperationHelper.getTable(state, table, start + 1);

			for (int root = start; root * 2 + 1 <= end; ) {
				int child = root * 2 + 1;
				LuaValue childValue = OperationHelper.getTable(state, table, child + 1);

				if (child < end) {
					LuaValue other = OperationHelper.getTable(state, table, child + 2);
					if (compare(state, compare, childValue, other)) {
						child++;
						childValue = other;
					}
				}

				if (compare(state, compare, rootValue, childValue)) {
					OperationHelper.setTable(state, table, root + 1, childValue);
					OperationHelper.setTable(state, table, child + 1, rootValue);

					root = child; // Don't need to update rootValue, as we've now swapped!
				} else {
					return;
				}
			}
		}

		@AutoUnwind
		private static boolean compare(LuaState state, @Nullable LuaFunction compare, LuaValue a, LuaValue b) throws LuaError, UnwindThrowable {
			return compare == null
				? OperationHelper.lt(state, a, b)
				: Dispatch.call(state, compare, a, b).toBoolean();
		}

	}

	/**
	 * {@code foreach(table, func) -> void}: Call the supplied function once for each key-value pair
	 */
	private static Varargs foreach(LuaState state, DebugFrame di, Varargs args) throws LuaError, UnwindThrowable {
		LuaTable table = args.arg(1).checkTable();
		LuaFunction function = args.arg(2).checkFunction();

		return SuspendedAction.run(di, () -> {
			Varargs n;
			LuaValue k = NIL;
			while (!(k = (n = table.next(k)).first()).isNil()) {
				LuaValue r = Dispatch.call(state, function, k, n.arg(2));
				if (!r.isNil()) return r;
			}
			return NIL;
		});
	}

	/**
	 * {@code foreachi(table, func) -> void}: Call the supplied function once for each key-value pair in the contiguous
	 * array part
	 */
	private static Varargs foreachi(LuaState state, DebugFrame di, Varargs args) throws LuaError, UnwindThrowable {
		LuaTable table = args.arg(1).checkTable();
		LuaFunction function = args.arg(2).checkFunction();

		return SuspendedAction.run(di, () -> {
			LuaValue v;
			int k = 0;
			while (!(v = table.rawget(++k)).isNil()) {
				LuaValue r = Dispatch.call(state, function, valueOf(k), v);
				if (!r.isNil()) return r;
			}
			return NIL;
		});
	}

	/**
	 * {@code unpack(table[, start[, stop]])}
	 */
	private static int unpackSize(int start, int end) throws LuaError {
		long size = (long) end - start + 1;
		if (size < 0 || size > StringLib.MAX_RESULTS) throw new LuaError("too many results to unpack");
		return (int) size;
	}

	private static Varargs unpack(LuaState state, DebugFrame di, Varargs args) throws LuaError, UnwindThrowable {
		LuaValue table = args.arg(1);
		int start = args.arg(2).optInteger(1);
		LuaValue endValue = args.arg(3);

		if (table instanceof LuaTable tbl && table.getMetatable(state) == null) {
			// Do the fast path when we're a table with no metatable. In theory we could even turn this into an
			// array copy, but probably not worth it.
			int end = endValue.isNil() ? tbl.length() : endValue.checkInteger();
			if (start > end) return NONE;

			int size = unpackSize(start, end);
			LuaValue[] values = new LuaValue[size];
			for (int i = 0; i < size; i++) values[i] = tbl.rawget(start + i);
			return varargsOf(values);
		}

		// Exactly the same code as above, but using OperationHelper.
		return SuspendedAction.run(di, () -> {
			int end = endValue.isNil() ? OperationHelper.intLength(state, table) : endValue.checkInteger();
			if (start > end) return NONE;

			int size = unpackSize(start, end);
			LuaValue[] values = new LuaValue[size];
			for (int i = 0; i < size; i++) {
				values[i] = OperationHelper.getTable(state, table, start + i);
			}
			return varargsOf(values);
		});
	}
}
