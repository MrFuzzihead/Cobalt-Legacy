package cc.tweaked.cobalt.benchmark;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;
import org.squiddev.cobalt.Constants;
import org.squiddev.cobalt.LuaTable;
import org.squiddev.cobalt.LuaValue;
import org.squiddev.cobalt.ValueFactory;

/**
 * Table insertion, update, deletion, resizing, and mixed-key hash churn benchmarks.
 */
@State(Scope.Thread)
public class TableChurnBenchmarks {
	private static final int SIZE = 128;

	private LuaTable insertTable;
	private LuaTable updateTable;
	private LuaTable deleteTable;
	private LuaTable resizeTable;
	private LuaTable mixedTable;
	private LuaValue[] mixedKeys;

	@Setup(Level.Invocation)
	public void setup() throws Exception {
		insertTable = new LuaTable();
		updateTable = new LuaTable();
		deleteTable = new LuaTable();
		for (int i = 1; i <= SIZE; i++) {
			LuaValue value = ValueFactory.valueOf(i);
			updateTable.rawset(i, value);
			deleteTable.rawset(i, value);
		}
		resizeTable = new LuaTable();

		mixedTable = new LuaTable();
		mixedKeys = new LuaValue[SIZE];
		for (int i = 0; i < SIZE; i++) {
			LuaValue key = switch (i % 4) {
				case 0 -> ValueFactory.valueOf("k" + i);
				case 1 -> ValueFactory.valueOf(1000 + i);
				case 2 -> ValueFactory.valueOf(i + 0.5);
				default -> new LuaTable();
			};
			mixedKeys[i] = key;
			mixedTable.rawset(key, ValueFactory.valueOf(i));
		}
	}

	@Benchmark
	public void rawsetInsertNew(Blackhole bh) {
		for (int i = 1; i <= SIZE; i++) insertTable.rawset(i, ValueFactory.valueOf(i));
		bh.consume(insertTable);
	}

	@Benchmark
	public void rawsetInsertStringKeys(Blackhole bh) {
		for (int i = 0; i < SIZE; i++) insertTable.rawset("key_" + i, ValueFactory.valueOf(i));
		bh.consume(insertTable);
	}

	@Benchmark
	public void rawsetUpdateExisting(Blackhole bh) {
		for (int round = 0; round < 8; round++) {
			for (int i = 1; i <= SIZE; i++) updateTable.rawset(i, ValueFactory.valueOf(round + i));
		}
		bh.consume(updateTable);
	}

	@Benchmark
	public void rawsetDelete(Blackhole bh) {
		for (int i = 1; i <= SIZE; i++) deleteTable.rawset(i, Constants.NIL);
		bh.consume(deleteTable);
	}

	@Benchmark
	public void rawsetResizeChurn(Blackhole bh) {
		for (int round = 0; round < 3; round++) {
			for (int i = 1; i <= 256; i++) resizeTable.rawset(i, ValueFactory.valueOf(i));
			for (int i = 1; i <= 256; i += 2) resizeTable.rawset(i, Constants.NIL);
			for (int i = 257; i <= 384; i++) resizeTable.rawset(i, ValueFactory.valueOf(i));
		}
		bh.consume(resizeTable);
	}

	@Benchmark
	public void mixedHashLookup(Blackhole bh) {
		for (int round = 0; round < 8; round++) {
			for (LuaValue key : mixedKeys) bh.consume(mixedTable.rawget(key));
		}
	}

	@Benchmark
	public void stringHashInsertAndLookup(Blackhole bh) {
		for (int i = 0; i < SIZE; i++) insertTable.rawset("key_" + i, ValueFactory.valueOf(i));
		for (int i = 0; i < SIZE; i++) bh.consume(insertTable.rawget("key_" + i));
	}
}
