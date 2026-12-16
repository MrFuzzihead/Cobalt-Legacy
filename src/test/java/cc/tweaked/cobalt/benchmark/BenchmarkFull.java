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

import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

/**
 * Runs all benchmarks within the {@code cc.tweaked.cobalt.benchmark} package with the full iteration settings.
 * <p>
 * {@link WarmupBenchmarks} is only used as an interpreter warmup and is not measured.
 */
public final class BenchmarkFull {
	private BenchmarkFull() {
	}

	public static void main(String... args) throws RunnerException {
		Options opts = BenchmarkOptions.configure(
			new OptionsBuilder()
				.warmupIterations(2)
				.warmupTime(TimeValue.milliseconds(500))
				.measurementIterations(3)
				.measurementTime(TimeValue.milliseconds(1000))
				.forks(2)
				.exclude("cc.tweaked.cobalt.benchmark.WarmupBenchmarks.*")
				.includeWarmup("cc.tweaked.cobalt.benchmark.WarmupBenchmarks.*"),
			"full.json"
		).build();
		new Runner(opts).run();
	}
}
