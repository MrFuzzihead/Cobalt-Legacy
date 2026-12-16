package cc.tweaked.cobalt.internal.unwind;

import org.checkerframework.checker.nullness.qual.Nullable;
import org.squiddev.cobalt.UnwindThrowable;

import java.io.Serial;

/**
 * Wraps a {@link UnwindThrowable}, allowing functions to accumulate state as they unwind.
 * <p>
 * This is a runtime contract used by the Gradle build-tools bytecode instrumentation for {@link AutoUnwind} methods
 * (and the generated suspend/resume wrappers); it is not dead code. It is marked deprecated only because user code
 * must not reference it directly. Use the public {@link org.squiddev.cobalt.unwind.SuspendedTask} and
 * {@link org.squiddev.cobalt.unwind.SuspendedFunction} contracts instead.
 *
 * @see AutoUnwind
 * @see UnwindState
 * @deprecated This should not be referenced from user code.
 */
@Deprecated
public class Pause extends Throwable {
	@Serial
	private static final long serialVersionUID = -398434492393581558L;

	/** The state at which execution should resume. */
	public final UnwindState resumeAt;
	/** The current unwinding state. */
	public Object state;

	/**
	 * Create a new pause wrapping an unwind cause.
	 *
	 * @param cause    The cause of the unwind.
	 * @param resumeAt The state at which execution should resume.
	 */
	public Pause(UnwindThrowable cause, UnwindState resumeAt) {
		super(null, cause, true, false);
		state = this.resumeAt = resumeAt;
	}

	@Override
	public synchronized @Nullable UnwindThrowable getCause() {
		return (UnwindThrowable) super.getCause();
	}

	@Override
	public synchronized Throwable fillInStackTrace() {
		return this;
	}

	/**
	 * Push a new state onto the unwinding chain.
	 *
	 * @param newState The state to push.
	 */
	public void pushState(UnwindState newState) {
		newState.child = state;
		state = newState;
	}
}
