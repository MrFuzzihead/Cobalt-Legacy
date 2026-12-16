package cc.tweaked.cobalt.benchmark;

import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

/**
 * Runs benchmarks with a minimal number of warmup runs and forks, allowing for quick iteration while developing.
 * <p>
 * The measured benchmark is excluded from this runner; see {@link BenchmarkFull} for the full run.
 */
public final class BenchmarkFast {
	private BenchmarkFast() {
	}

	public static void main(String... args) throws RunnerException {
		Options opts = BenchmarkOptions.configure(
			new OptionsBuilder()
				.warmupIterations(1)
				.warmupTime(TimeValue.milliseconds(250))
				.measurementIterations(2)
				.measurementTime(TimeValue.milliseconds(250))
				.forks(1)
				.exclude("cc.tweaked.cobalt.benchmark.WarmupBenchmarks.*"),
			"fast.json"
		).build();
		new Runner(opts).run();
	}
}
