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
package cc.tweaked.cobalt.benchmark;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.infra.Blackhole;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaString;
import org.squiddev.cobalt.LuaValue;

import java.nio.charset.StandardCharsets;

/**
 * Benchmarks string comparison, hashing, equality, rope flattening, and concatenation chains.
 */
@State(Scope.Thread)
public class StringBenchmarks {
	private static final int COMPARE_ROUNDS = 100;

	private byte[] flatBytesA;
	private byte[] flatBytesB;
	private LuaString flatA;
	private LuaString flatB;
	private LuaString flatCopy;
	private LuaValue[] ropeParts;
	private int ropeLength;
	private LuaString ropeFlatEqual;
	private LuaProgram concatChain;

	@Setup
	public void setup() throws Exception {
		flatBytesA = "the-quick-brown-fox-jumps-over-the-lazy-dog-0123456789-abcdefghij".getBytes(StandardCharsets.UTF_8);
		flatBytesB = "the-quick-brown-fox-jumps-over-the-lazy-dog-0123456789-abcdeXghij".getBytes(StandardCharsets.UTF_8);
		flatA = LuaString.valueOf(flatBytesA);
		flatB = LuaString.valueOf(flatBytesB);
		flatCopy = LuaString.valueOf(flatBytesA.clone());
		flatA.hashCode();
		flatCopy.hashCode();

		String[] pieces = {"alpha-", "beta-", "gamma-", "delta-", "epsilon-", "zeta-", "eta-", "theta-"};
		ropeParts = new LuaValue[pieces.length];
		ropeLength = 0;
		for (int i = 0; i < pieces.length; i++) {
			ropeParts[i] = LuaString.valueOf(pieces[i]);
			ropeLength += pieces[i].length();
		}
		ropeFlatEqual = LuaString.valueOf("alpha-beta-gamma-delta-epsilon-zeta-eta-theta-");

		concatChain = LuaProgram.create("""
			local s = "start"
			for i = 1, 200 do
				s = s .. "abc" .. i
			end
			return s
			""");
	}

	@TearDown
	public void tearDown() {
		if (concatChain != null) concatChain.close();
	}

	private LuaString newRope() {
		return LuaString.valueOfStrings(ropeParts, 0, ropeParts.length, ropeLength);
	}

	@Benchmark
	public void compareToFlat(Blackhole bh) {
		int result = 0;
		for (int i = 0; i < COMPARE_ROUNDS; i++) result += flatA.compareTo(flatB);
		bh.consume(result);
	}

	@Benchmark
	public void compareToRope(Blackhole bh) {
		bh.consume(newRope().compareTo(ropeFlatEqual));
	}

	@Benchmark
	public void hashCodeFlatFresh(Blackhole bh) {
		bh.consume(LuaString.valueOf(flatBytesA).hashCode());
	}

	@Benchmark
	public void hashCodeRopeFresh(Blackhole bh) {
		bh.consume(newRope().hashCode());
	}

	@Benchmark
	public void equalsFlat(Blackhole bh) {
		bh.consume(flatA.equals(flatCopy));
	}

	@Benchmark
	public void equalsRopeFresh(Blackhole bh) {
		bh.consume(newRope().equals(ropeFlatEqual));
	}

	@Benchmark
	public void flattenRope(Blackhole bh) {
		bh.consume(newRope().toString());
	}

	@Benchmark
	public void luaConcatChain(Blackhole bh) throws LuaError {
		bh.consume(concatChain.run());
	}
}
