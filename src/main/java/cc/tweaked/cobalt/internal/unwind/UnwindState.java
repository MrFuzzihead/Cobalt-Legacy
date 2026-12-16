package cc.tweaked.cobalt.internal.unwind;

import org.checkerframework.checker.nullness.qual.Nullable;
import org.squiddev.cobalt.Varargs;


/**
 * The state of an object being unwound.
 * <p>
 * This holds the resume point and saved arguments for instrumented {@link AutoUnwind} methods and is a runtime
 * contract used by the Gradle build-tools bytecode instrumentation, not dead code. It is marked deprecated only
 * because user code must not reference it directly.
 *
 * @see AutoUnwind
 * @see Pause
 * @deprecated This should not be referenced from user code.
 */
@Deprecated
public class UnwindState {
	public int state;
	public @Nullable Varargs resumeArgs;
	public @Nullable Object child;

	public static UnwindState getOrCreate(Object x) {
		return x == null ? new UnwindState() : (UnwindState) x;
	}
}
