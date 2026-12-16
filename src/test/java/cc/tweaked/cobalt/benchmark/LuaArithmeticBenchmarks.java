package cc.tweaked.cobalt.benchmark;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.infra.Blackhole;
import org.squiddev.cobalt.LuaError;

/**
 * End-to-end Lua arithmetic loops, including numeric-string coercion.
 */
@State(Scope.Thread)
public class LuaArithmeticBenchmarks {
	private LuaProgram arithmeticLoop;
	private LuaProgram coercionLoop;

	@Setup
	public void setup() throws Exception {
		arithmeticLoop = LuaProgram.create("""
			local total = 0
			for i = 1, 10000 do
				total = total + i * 2 - i / 2
				if i % 3 == 0 then total = total + 2 ^ 3 end
			end
			return total
			""");
		coercionLoop = LuaProgram.create("""
			local total = 0
			for i = 1, 5000 do
				total = total + ("10.5" + i) * ("2" - 1)
			end
			return total
			""");
	}

	@TearDown
	public void tearDown() {
		if (arithmeticLoop != null) arithmeticLoop.close();
		if (coercionLoop != null) coercionLoop.close();
	}

	@Benchmark
	public void luaArithmeticLoop(Blackhole bh) throws LuaError {
		bh.consume(arithmeticLoop.run());
	}

	@Benchmark
	public void luaCoercionLoop(Blackhole bh) throws LuaError {
		bh.consume(coercionLoop.run());
	}
}
