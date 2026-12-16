package cc.tweaked.cobalt.benchmark;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaValue;
import org.squiddev.cobalt.OperationHelper;
import org.squiddev.cobalt.ValueFactory;

/**
 * Direct {@link OperationHelper} arithmetic benchmarks for integer, mixed, double, and numeric-string operands.
 */
@State(Scope.Thread)
public class ArithmeticBenchmarks {
	@Param({"int", "mixed", "double", "string"})
	public String operandKind;

	private LuaState state;
	private LuaValue left;
	private LuaValue right;

	@Setup
	public void setup() {
		state = LuaState.builder().build();
		switch (operandKind) {
			case "int" -> {
				left = ValueFactory.valueOf(100003);
				right = ValueFactory.valueOf(7);
			}
			case "mixed" -> {
				left = ValueFactory.valueOf(100003);
				right = ValueFactory.valueOf(3.5);
			}
			case "double" -> {
				left = ValueFactory.valueOf(100003.5);
				right = ValueFactory.valueOf(3.5);
			}
			case "string" -> {
				left = ValueFactory.valueOf("100003.5");
				right = ValueFactory.valueOf("3.5");
			}
			default -> throw new IllegalArgumentException("Unknown operand kind " + operandKind);
		}
	}

	@Benchmark
	public void add(Blackhole bh) throws Throwable {
		bh.consume(OperationHelper.add(state, left, right));
	}

	@Benchmark
	public void sub(Blackhole bh) throws Throwable {
		bh.consume(OperationHelper.sub(state, left, right));
	}

	@Benchmark
	public void mul(Blackhole bh) throws Throwable {
		bh.consume(OperationHelper.mul(state, left, right));
	}

	@Benchmark
	public void div(Blackhole bh) throws Throwable {
		bh.consume(OperationHelper.div(state, left, right));
	}

	@Benchmark
	public void mod(Blackhole bh) throws Throwable {
		bh.consume(OperationHelper.mod(state, left, right));
	}

	@Benchmark
	public void pow(Blackhole bh) throws Throwable {
		bh.consume(OperationHelper.pow(state, left, right));
	}

	@Benchmark
	public void unm(Blackhole bh) throws Throwable {
		bh.consume(OperationHelper.neg(state, left));
	}
}
