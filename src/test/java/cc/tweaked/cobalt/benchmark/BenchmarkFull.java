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
