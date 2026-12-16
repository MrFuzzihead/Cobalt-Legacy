package org.squiddev.cobalt.lib;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.squiddev.cobalt.LuaError;
import org.squiddev.cobalt.LuaState;
import org.squiddev.cobalt.LuaString;
import org.squiddev.cobalt.LuaValue;
import org.squiddev.cobalt.Varargs;
import org.squiddev.cobalt.function.Dispatch;
import org.squiddev.cobalt.interrupt.InterruptAction;
import org.squiddev.cobalt.interrupt.InterruptHandler;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.squiddev.cobalt.Constants.NONE;
import static org.squiddev.cobalt.ValueFactory.valueOf;
import static org.squiddev.cobalt.ValueFactory.varargsOf;

public class StringMatchTest {
	private static LuaState state(InterruptHandler handler) throws LuaError {
		LuaState.Builder builder = LuaState.builder();
		if (handler != null) builder.interruptHandler(handler);
		return builder.build();
	}

	@Test
	public void normalMatchingEdgeCases() throws Throwable {
		LuaState state = state(null);

		Varargs found = StringMatch.find(state, varargsOf(valueOf("abc123"), valueOf("%d+")));
		assertEquals(4, found.arg(1).checkInteger());
		assertEquals(6, found.arg(2).checkInteger());

		Varargs matched = StringMatch.match(state, varargsOf(valueOf("key=value"), valueOf("(%w+)=(%w+)")));
		assertEquals("key", matched.arg(1).checkString());
		assertEquals("value", matched.arg(2).checkString());

		Varargs empty = StringMatch.find(state, varargsOf(valueOf(""), valueOf("")));
		assertEquals(1, empty.arg(1).checkInteger());
		assertEquals(0, empty.arg(2).checkInteger());

		Varargs balanced = StringMatch.match(state, varargsOf(valueOf("x(a(b)c)y"), valueOf("%b()")));
		assertEquals("(a(b)c)", balanced.arg(1).checkString());

		Varargs frontier = StringMatch.find(state, varargsOf(valueOf("  word"), valueOf("%f[%a]%a+")));
		assertEquals(3, frontier.arg(1).checkInteger());
		assertEquals(6, frontier.arg(2).checkInteger());

		Varargs submatch = StringMatch.match(state, varargsOf(valueOf("abcabc"), valueOf("(abc)%1")));
		assertEquals("abc", submatch.arg(1).checkString());

		StringMatch.GSubState gsub = new StringMatch.GSubState(
			state, valueOf("hello world"), valueOf("%w+"), valueOf("X"), Integer.MAX_VALUE
		);
		Varargs replaced = StringMatch.gsubRun(state, gsub, null);
		assertEquals("X X", replaced.arg(1).checkString());
		assertEquals(2, replaced.arg(2).checkInteger());

		LuaValue iterator = StringMatch.gmatch(state, varargsOf(valueOf("a1b22"), valueOf("%d+"))).first();
		assertEquals("1", Dispatch.invoke(state, iterator, NONE).first().checkString());
		assertEquals("22", Dispatch.invoke(state, iterator, NONE).first().checkString());
		assertTrue(Dispatch.invoke(state, iterator, NONE).first().isNil());
	}

	@Test
	@Timeout(10)
	public void backtrackingStepLimitAborts() throws Throwable {
		LuaState state = state(null);
		LuaString input = valueOf("a".repeat(80));
		LuaString pattern = valueOf("a*a*a*a*a*a*a*a*a*a*b");
		LuaError error = assertThrows(LuaError.class, () -> StringMatch.match(state, varargsOf(input, pattern)));
		assertTrue(error.getMessage().contains("pattern too complex"), error.getMessage());
	}

	@Test
	public void interruptPollingThrowsDuringLongMatch() throws Throwable {
		AtomicInteger calls = new AtomicInteger();
		LuaState state = state(() -> {
			calls.incrementAndGet();
			throw new LuaError("Timed out");
		});
		state.interrupt();

		LuaError error = assertThrows(LuaError.class, () -> StringMatch.find(
			state, varargsOf(valueOf("a".repeat(1000)), valueOf("a+"))
		));
		assertEquals("Timed out", error.getMessage());
		assertEquals(1, calls.get());
	}

	@Test
	public void suspendPollingResumesAndCompletesLongMatch() throws Throwable {
		AtomicInteger calls = new AtomicInteger();
		LuaState state = state(() -> calls.getAndIncrement() == 0 ? InterruptAction.SUSPEND : InterruptAction.CONTINUE);
		state.interrupt();

		Varargs found = StringMatch.find(state, varargsOf(valueOf("a".repeat(1000)), valueOf("a+")));
		assertEquals(1, found.arg(1).checkInteger());
		assertEquals(1000, found.arg(2).checkInteger());
		// Polling is batched rather than per character, and a suspended interrupt is re-armed until handled.
		assertEquals(2, calls.get());
	}

	@Test
	public void outerGsubAndGmatchLoopsPollInterrupts() throws Throwable {
		AtomicInteger gsubCalls = new AtomicInteger();
		LuaState gsubState = state(() -> {
			gsubCalls.incrementAndGet();
			throw new LuaError("Timed out");
		});
		gsubState.interrupt();
		StringMatch.GSubState gsub = new StringMatch.GSubState(
			gsubState, valueOf("a".repeat(1000)), valueOf("b"), valueOf("X"), Integer.MAX_VALUE
		);
		LuaError gsubError = assertThrows(LuaError.class, () -> StringMatch.gsubRun(gsubState, gsub, null));
		assertEquals("Timed out", gsubError.getMessage());
		assertEquals(1, gsubCalls.get());

		AtomicInteger gmatchCalls = new AtomicInteger();
		LuaState gmatchState = state(() -> {
			gmatchCalls.incrementAndGet();
			throw new LuaError("Timed out");
		});
		gmatchState.interrupt();
		LuaValue iterator = StringMatch.gmatch(
			gmatchState, varargsOf(valueOf("a".repeat(1000)), valueOf("b"))
		).first();
		LuaError gmatchError = assertThrows(LuaError.class, () -> Dispatch.invoke(gmatchState, iterator, NONE));
		assertEquals("Timed out", gmatchError.getMessage());
		assertEquals(1, gmatchCalls.get());
	}
}
