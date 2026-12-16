/*
 * Copyright 2010 the V8 project authors. All rights reserved.
 * Java Port Copyright 2021 sir-maniac. All Rights reserved.
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are
 * met:
 *
 *    * Redistributions of source code must retain the above copyright
 *       notice, this list of conditions and the following disclaimer.
 *     * Redistributions in binary form must reproduce the above
 *       copyright notice, this list of conditions and the following
 *       disclaimer in the documentation and/or other materials provided
 *       with the distribution.
 *     * Neither the name of Google Inc. nor the names of its
 *       contributors may be used to endorse or promote products derived
 *       from this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 *
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
 * LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
 * A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
 * OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
 * SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
 * LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
 * DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
 * THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
 * OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

package cc.tweaked.cobalt.internal.doubles;

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.signedness.qual.Unsigned;
import org.squiddev.cobalt.Buffer;

import static cc.tweaked.cobalt.internal.doubles.Assert.requireArg;

/**
 * Utilities for formatting doubles as decimal or hexadecimal strings.
 * <p>
 * This is a port of the V8 double-to-string conversion code.
 */
public final class DoubleToStringConverter {
	/**
	 * When calling toFixed with a double > 10^MAX_FIXED_DIGITS_BEFORE_POINT
	 * or a requested_digits parameter > MAX_FIXED_DIGITS_AFTER_POINT then the
	 * function returns false.
	 */
	private static final int MAX_FIXED_DIGITS_BEFORE_POINT = 308;
	private static final double FIRST_NON_FIXED = 1e308; // exponent must be the same as MAX_FIXED_DIGITS_BEFORE_POINT
	private static final int MAX_FIXED_DIGITS_AFTER_POINT = 100;

	/**
	 * When calling toExponential with a requested_digits
	 * parameter > MAX_EXPONENTIAL_DIGITS then the function returns false.
	 */
	private static final int MAX_EXPONENTIAL_DIGITS = 120;

	/**
	 * When calling toPrecision with a requested_digits
	 * parameter < MIN_PRECISION_DIGITS or requested_digits > MAX_PRECISION_DIGITS
	 * then the function returns false.
	 */
	private static final int MIN_PRECISION_DIGITS = 1;
	/**
	 * When calling toPrecision with a requested_digits
	 * parameter < MIN_PRECISION_DIGITS or requested_digits > MAX_PRECISION_DIGITS
	 * then the function returns false.
	 */
	private static final int MAX_PRECISION_DIGITS = 120;

	private static final int EXPONENTIAL_REP_CAPACITY = MAX_EXPONENTIAL_DIGITS + 2;
	private static final int FIXED_REP_CAPACITY = MAX_FIXED_DIGITS_BEFORE_POINT + MAX_FIXED_DIGITS_AFTER_POINT + 1;
	private static final int PRECISION_REP_CAPACITY = MAX_PRECISION_DIGITS + 1;

	/**
	 * Minimum width of the exponent, padding with "0"s if it is shorter than this.
	 */
	private static final int MIN_EXPONENT_WIDTH = 2;
	private static final int MAX_EXPONENT_LENGTH = 5;

	@SuppressWarnings("ImplicitNumericConversion")
	private static final int ASCII_ZERO = '0';

	/*
	 * When converting to precision mode the converter may add
	 * max_leading_padding_zeroes before returning the number in exponential
	 * format.
	 * <p>
	 * Example with maxLeadingZeroes = 6.<br>
	 * <code>
	 * toPrecision(0.0000012345, 2) -> "0.0000012"<br>
	 * toPrecision(0.00000012345, 2) -> "1.2e-7"<br>
	 * </code>
	 * <p>
	 * Similarily the converter may add up to
	 * maxTrailingZeroes in precision mode to avoid
	 * returning an exponential representation. A zero added by the
	 * <code>EMIT_TRAILING_ZERO_AFTER_POINT</code> flag is counted for this limit.
	 * <p>
	 * Examples for maxTrailingZeroes = 1:<br>
	 * <code>
	 * toPrecision(230.0, 2) -> "230"<br>
	 * toPrecision(230.0, 2) -> "230."  with EMIT_TRAILING_DECIMAL_POINT.<br>
	 * toPrecision(230.0, 2) -> "2.3e2" with EMIT_TRAILING_ZERO_AFTER_POINT.<br>
	 * </code>
	 */

	/**
	 * Maximum allowed leading zeros before switching to exponential representation
	 */
	private static final int MAX_LEADING_ZEROS = 4;

	/**
	 * Maximum allowed trailing zeros before switching to exponential representation
	 */
	private static final int MAX_TRAILING_ZEROS = 0;

	private static final ThreadLocal<@Nullable Scratch> SCRATCH = ThreadLocal.withInitial(Scratch::new);

	private DoubleToStringConverter() {
	}

	@SuppressWarnings("assignment")
	private static final class Scratch {
		final DecimalRepBuf decimalRep = new DecimalRepBuf(FIXED_REP_CAPACITY);
		final char[] exponentBuffer = new char[MAX_EXPONENT_LENGTH + 1];
		char[] hexSignificandBuffer = new char[16];
		int hexSignificandStart;
		int hexSignificandLength;

		boolean inUse;

		Symbols symbols = FormatOptions.DEFAULT.symbols();
		boolean explicitPlus;
		boolean spaceWhenPositive;
		boolean alternateForm;
		int width;
		boolean zeroPad;
		boolean leftAdjust;

		@Nullable Buffer buffer;
		byte @Nullable [] bytes;
		int bytesLength;

		void setOptions(FormatOptions options) {
			setOptions(
				options.symbols(), options.explicitPlus(), options.spaceWhenPositive(), options.alternateForm(),
				options.width(), options.zeroPad(), options.leftAdjust()
			);
		}

		void setOptions(Symbols symbols, boolean explicitPlus, boolean spaceWhenPositive, boolean alternateForm, int width, boolean zeroPad, boolean leftAdjust) {
			this.symbols = symbols;
			this.explicitPlus = explicitPlus;
			this.spaceWhenPositive = spaceWhenPositive;
			this.alternateForm = alternateForm;
			this.width = width;
			this.zeroPad = zeroPad;
			this.leftAdjust = leftAdjust;
		}

		void begin(Buffer buffer) {
			this.buffer = buffer;
			this.bytes = null;
			this.bytesLength = 0;
			decimalRep.reset();
		}

		void begin(byte[] bytes) {
			this.buffer = null;
			this.bytes = bytes;
			this.bytesLength = 0;
			decimalRep.reset();
		}

		void append(char c) {
			Buffer buffer = this.buffer;
			if (buffer != null) {
				buffer.append(c);
			} else {
				byte[] bytes = this.bytes;
				if (bytes == null) throw new IllegalStateException("Scratch is not active");
				bytes[bytesLength++] = c < 256 ? (byte) c : 63;
			}
		}

		void append(String str) {
			Buffer buffer = this.buffer;
			if (buffer != null) {
				buffer.append(str);
			} else {
				byte[] bytes = this.bytes;
				if (bytes == null) throw new IllegalStateException("Scratch is not active");
				for (int i = 0; i < str.length(); i++) {
					char c = str.charAt(i);
					bytes[bytesLength++] = c < 256 ? (byte) c : 63;
				}
			}
		}

		void append(char[] chars, int start, int length) {
			Buffer buffer = this.buffer;
			if (buffer != null) {
				buffer.append(chars, start, length);
			} else {
				byte[] bytes = this.bytes;
				if (bytes == null) throw new IllegalStateException("Scratch is not active");
				for (int i = start; i < start + length; i++) {
					char c = chars[i];
					bytes[bytesLength++] = c < 256 ? (byte) c : 63;
				}
			}
		}

		void ensureHexSignificandCapacity(int required) {
			if (hexSignificandBuffer.length < required) {
				hexSignificandBuffer = new char[Math.max(required, hexSignificandBuffer.length * 2)];
			}
		}
	}

	private static Scratch borrowScratch() {
		Scratch scratch = SCRATCH.get();
		if (scratch == null) {
			scratch = new Scratch();
			SCRATCH.set(scratch);
		}
		if (scratch.inUse) return new Scratch();
		scratch.inUse = true;
		return scratch;
	}

	private static void releaseScratch(Scratch scratch) {
		scratch.inUse = false;
		scratch.buffer = null;
		scratch.bytes = null;
	}

	/**
	 * If the value is a special value (NaN or Infinity) constructs the
	 * corresponding string using the configured infinity/nan-symbol.
	 * If either of them is NULL or the value is not special then the
	 * function returns false.
	 */
	private static void handleSpecialValues(double value, Scratch fo) {
		boolean sign = value < 0.0;

		int effectiveWidth = fo.width;
		if (sign || fo.explicitPlus || fo.spaceWhenPositive) effectiveWidth--;

		String symbol;
		boolean isInfinite = Double.isInfinite(value);
		if (isInfinite) {
			symbol = fo.symbols.infinitySymbol();
		} else if (Double.isNaN(value)) {
			symbol = fo.symbols.nanSymbol();
		} else {
			throw new IllegalStateException("Unreachable");
		}

		if (!fo.leftAdjust && symbol.length() < effectiveWidth) {
			addPadding(fo, ' ', effectiveWidth - symbol.length());
		}

		if (sign) {
			fo.append('-');
		} else if (fo.explicitPlus) {
			fo.append('+');
		} else if (fo.spaceWhenPositive) {
			fo.append(' ');
		}
		fo.append(symbol);

		if (fo.leftAdjust && symbol.length() < effectiveWidth) {
			addPadding(fo, ' ', effectiveWidth - symbol.length());
		}
	}

	/**
	 * Constructs an exponential representation (i.e. 1.234e56).
	 * The given exponent assumes a decimal point after the first decimal digit.
	 */
	private static void createExponentialRepresentation(
		final DecimalRepBuf decimalDigits,
		double value,
		int length,
		int exponent,
		Scratch fo
	) {
		requireArg(decimalDigits.length() != 0, "decimalDigits must not be empty");
		requireArg(length <= decimalDigits.length(), "length must be smaller than decimalDigits");

		assert (double) exponent < 1e4;
		char[] exponentBuffer = fo.exponentBuffer;
		int exponentStart = createExponentPart(exponent, MIN_EXPONENT_WIDTH, exponentBuffer);
		int exponentLength = exponentBuffer.length - exponentStart;

		boolean emitTrailingPoint = fo.alternateForm;

		int padWidth = 0;
		if (fo.width > 0) {
			int valueWidth = calculateExpWidth(length, fo, exponentLength, shouldEmitMinus(value), emitTrailingPoint);
			padWidth = fo.width - valueWidth;
		}

		if (padWidth > 0 && !fo.leftAdjust && !fo.zeroPad) {
			addPadding(fo, ' ', padWidth);
		}

		appendSign(value, fo);

		if (padWidth > 0 && !fo.leftAdjust && fo.zeroPad) {
			addPadding(fo, '0', padWidth);
		}

		fo.append(decimalDigits.charAt(0));
		if (length != 1) {
			fo.append('.');
			fo.append(decimalDigits.getBuffer(), 1, length - 1);
		} else if (fo.alternateForm) {
			fo.append('.');
		}
		fo.append((char) fo.symbols.exponentCharacter());
		fo.append(exponentBuffer, exponentStart, exponentLength);

		// zeroPad is ignored if leftAdjust is set
		if (padWidth > 0 && fo.leftAdjust) {
			addPadding(fo, ' ', padWidth);
		}
	}

	private static int createExponentPart(int exponent, int minLength, char[] buffer) {
		boolean sign = false;
		if (exponent < 0) {
			sign = true;
			exponent = -exponent;
		}

		// +1 to make room for '-' or '+'
		int firstCharPos = MAX_EXPONENT_LENGTH + 1;
		if (exponent == 0) {
			buffer[--firstCharPos] = '0';
		} else {
			while (exponent > 0) {
				buffer[--firstCharPos] = (char) (ASCII_ZERO + (exponent % 10));
				exponent /= 10;
			}
		}
		// Add prefix '0' to make exponent width >= MIN_EXPONENT_LENGTH
		// For example: convert 1e+9 -> 1e+09
		while ((MAX_EXPONENT_LENGTH + 1) - firstCharPos < minLength) {
			buffer[--firstCharPos] = '0';
		}

		buffer[--firstCharPos] = sign ? '-' : '+';

		return firstCharPos;
	}

	/**
	 * Creates a decimal representation (i.e 1234.5678).
	 * <p>
	 *
	 * @param digitsAfterPoint width of fractional part, must always be big enough to print all digits passed
	 */
	private static void createDecimalRepresentation(
		DecimalRepBuf decimalDigits,
		double value,
		int digitsAfterPoint,
		Scratch fo
	) {
		int decimalPoint = decimalDigits.getPointPosition();
		int digitsLength = decimalDigits.length();

		if (digitsLength > decimalPoint + digitsAfterPoint) {
			throw new IllegalArgumentException("too many digits for given digitAfterPoint");
		}

		int padWidth = 0;
		if (fo.width > 0) {
			int valueWidth = calculateDecimalWidth(decimalDigits, fo, digitsAfterPoint, shouldEmitMinus(value), fo.alternateForm);
			padWidth = fo.width - valueWidth;
		}

		// space padding before the number and sign
		if (padWidth > 0 && !fo.leftAdjust && !fo.zeroPad) {
			addPadding(fo, ' ', padWidth);
		}

		appendSign(value, fo);

		// zero padding after the sign, before the rest of the number
		if (padWidth > 0 && !fo.leftAdjust && fo.zeroPad) {
			addPadding(fo, '0', padWidth);
		}

		// Create a representation that is padded with zeros if needed.
		if (decimalPoint <= 0) {
			// "0.00000decimal_rep" or "0.000decimal_rep00".
			fo.append('0');
			if (digitsAfterPoint > 0) {
				fo.append('.');

				addPadding(fo, '0', -decimalPoint);
				assert digitsLength <= digitsAfterPoint - (-decimalPoint);
				fo.append(decimalDigits.getBuffer(), 0, decimalDigits.length());
				int remainingDigits = digitsAfterPoint - (-decimalPoint) - digitsLength;
				addPadding(fo, '0', remainingDigits);
			}
		} else if (decimalPoint >= digitsLength) {
			// "decimal_rep0000.00000" or "decimalRep.0000".
			fo.append(decimalDigits.getBuffer(), 0, decimalDigits.length());
			addPadding(fo, '0', decimalPoint - digitsLength);
			if (digitsAfterPoint > 0) {
				fo.append('.');
				addPadding(fo, '0', digitsAfterPoint);
			}
		} else {
			// "decima.l_rep000".
			assert digitsAfterPoint > 0;
			fo.append(decimalDigits.getBuffer(), 0, decimalPoint);
			fo.append('.');
			assert digitsLength - decimalPoint <= digitsAfterPoint;
			fo.append(decimalDigits.getBuffer(), decimalPoint, digitsLength - decimalPoint);
			int remainingDigits = digitsAfterPoint - (digitsLength - decimalPoint);
			addPadding(fo, '0', remainingDigits);
		}
		if (digitsAfterPoint == 0 && fo.alternateForm) {
			fo.append('.');
		}

		if (padWidth > 0 && fo.leftAdjust) {
			addPadding(fo, fo.zeroPad ? '0' : ' ', padWidth);
		}
	}

	/**
	 * Calculate the print width of the decimal digits.
	 */
	private static int calculateDecimalWidth(
		DecimalRepBuf decimalDigits, Scratch fo, int digitsAfterPoint, boolean emitMinus, boolean emitTrailingPoint
	) {
		int decimalPoint = decimalDigits.getPointPosition();
		int digitsLength = decimalDigits.length();

		int valueWidth;
		if (digitsLength == 0) {
			// empty decimalDigits means "0"
			valueWidth = 1 + (digitsAfterPoint > 0 ? 1 + digitsAfterPoint : 0);
		} else if (decimalPoint <= 0) {
			// "0." + digits after point
			valueWidth = 2 + digitsAfterPoint;
		} else {
			if (digitsLength > 0) {
				// digits before decimal + ("." + digits after point)
				valueWidth = decimalPoint + (digitsAfterPoint > 0 ? 1 + digitsAfterPoint : 0);
			} else {
				// no digits means "0" + ("." + digits after point)
				valueWidth = 1 + (digitsAfterPoint > 0 ? 1 + digitsAfterPoint : 0);
			}
		}
		if (digitsAfterPoint == 0 && emitTrailingPoint) valueWidth += 1; // trailing point
		if (emitMinus || fo.explicitPlus || fo.spaceWhenPositive) valueWidth++; // '-', '+', or ' '
		return valueWidth;
	}

	private static int calculateExpWidth(
		int digitsLength, Scratch fo, int exponentLength, boolean emitMinus, boolean emitTrailingPoint
	) {
		// length of digits + exponent digits + decimal point + exponent character
		int valueWidth = digitsLength + exponentLength + (digitsLength > 1 ? 2 : 1);
		if (digitsLength == 1 && emitTrailingPoint) valueWidth += 1; // trailing point
		if (emitMinus || fo.explicitPlus || fo.spaceWhenPositive) valueWidth++; // '-', '+', or ' '
		return valueWidth;
	}

	/**
	 * Computes a decimal representation with a fixed number of digits after the
	 * decimal point. The last emitted digit is rounded.
	 * <p>
	 * <b>Examples:</b><br>
	 * <code>
	 * toFixed(3.12, 1) -> "3.1"<br>
	 * toFixed(3.1415, 3) -> "3.142"<br>
	 * toFixed(1234.56789, 4) -> "1234.5679"<br>
	 * toFixed(1.23, 5) -> "1.23000"<br>
	 * toFixed(0.1, 4) -> "0.1000"<br>
	 * toFixed(1e30, 2) -> "1000000000000000019884624838656.00"<br>
	 * toFixed(0.1, 30) -> "0.100000000000000005551115123126"<br>
	 * toFixed(0.1, 17) -> "0.10000000000000001"<br>
	 * </code>
	 * <p>
	 * If <code>requestedDigits</code> equals 0, then the tail of the result depends on
	 * the <code>EMIT_TRAILING_DECIMAL_POINT</code> and <code>EMIT_TRAILING_ZERO_AFTER_POINT</code>.
	 * <p>
	 * Examples, for requestedDigits == 0,
	 * let <code>EMIT_TRAILING_DECIMAL_POINT</code> and <code>EMIT_TRAILING_ZERO_AFTER_POINT</code> be<br>
	 * <table>
	 *   <caption>Trailing decimal point and zero examples</caption>
	 *   <tr><td>false and false: then</td> <td> 123.45 -> 123   </td></tr>
	 *   <tr><td></td>                          <td> 0.678 -> 1      </td></tr>
	 *   <tr><td>true and false: then</td>  <td> 123.45 -> 123.  </td></tr>
	 *   <tr><td></td>                          <td> 0.678 -> 1.     </td></tr>
	 *   <tr><td>true and true: then</td>   <td> 123.45 -> 123.0 </td></tr>
	 *   <tr><td></td>                          <td> 0.678 -> 1.0    </td></tr>
	 * </table>
	 *
	 * @param value           the value to format
	 * @param requestedDigits the number of digits to the right of the decimal point, the last emitted digit is rounded
	 * @param formatOptions   additional options for this number's formatting
	 * @param resultBuilder   the buffer to append the formatted value to
	 * @throws IllegalArgumentException if <code>requestedDigits > MAX_FIXED_DIGITS_BEFORE_POINT</code> or
	 *                                  if <code>value > 10^MAX_FIXED_DIGITS_BEFORE_POINT</code>
	 *                                  <p>
	 *                                  These two conditions imply that the result for non-special values
	 *                                  never contains more than<br>
	 *                                  <code>1 + MAX_FIXED_DIGITS_BEFORE_POINT + 1 +
	 *                                  MAX_FIXED_DIGITS_AFTER_POINT</code><br>
	 *                                  characters (one additional character for the sign, and one for the decimal point).
	 */
	public static void toFixed(double value, int requestedDigits, FormatOptions formatOptions, Buffer resultBuilder) {
		Scratch scratch = borrowScratch();
		try {
			scratch.setOptions(formatOptions);
			scratch.begin(resultBuilder);
			toFixed(value, requestedDigits, scratch);
		} finally {
			releaseScratch(scratch);
		}
	}

	/**
	 * Computes a representation in fixed format with {@code requestedDigits} after the decimal point, using the given
	 * formatting options.
	 *
	 * @param value             the value to format
	 * @param requestedDigits   the number of digits to the right of the decimal point, the last emitted digit is rounded
	 * @param symbols           the symbols to use for special values and exponents
	 * @param explicitPlus      whether to emit a {@code '+'} before positive values
	 * @param spaceWhenPositive whether to emit a space before positive values
	 * @param alternateForm     whether to always emit a decimal point
	 * @param width             the minimum output width
	 * @param zeroPad           whether to pad with zeros instead of spaces
	 * @param leftAdjust        whether to left-adjust the output
	 * @param resultBuilder     the buffer to append the formatted value to
	 */
	public static void toFixed(
		double value, int requestedDigits, Symbols symbols, boolean explicitPlus, boolean spaceWhenPositive,
		boolean alternateForm, int width, boolean zeroPad, boolean leftAdjust, Buffer resultBuilder
	) {
		Scratch scratch = borrowScratch();
		try {
			scratch.setOptions(symbols, explicitPlus, spaceWhenPositive, alternateForm, width, zeroPad, leftAdjust);
			scratch.begin(resultBuilder);
			toFixed(value, requestedDigits, scratch);
		} finally {
			releaseScratch(scratch);
		}
	}

	private static void toFixed(double value, int requestedDigits, Scratch formatOptions) {
		// DOUBLE_CONVERSION_ASSERT(MAX_FIXED_DIGITS_BEFORE_POINT == 60);

		if (Doubles.isSpecial(value)) {
			handleSpecialValues(value, formatOptions);
			return;
		}

		if (requestedDigits > MAX_FIXED_DIGITS_AFTER_POINT) {
			throw new IllegalArgumentException("requestedDigits too large. max: " + MAX_FIXED_DIGITS_BEFORE_POINT +
				"(MAX_FIXED_DIGITS_BEFORE_POINT) got: " + requestedDigits);
		}
		if (value > FIRST_NON_FIXED || value < -FIRST_NON_FIXED) {
			throw new IllegalArgumentException("value >= 10^" + MAX_FIXED_DIGITS_BEFORE_POINT +
				"(10^MAX_FIXED_DIGITS_BEFORE_POINT) got: " + value);
		}

		// Find a sufficiently precise decimal representation of n.
		DecimalRepBuf decimalRep = formatOptions.decimalRep;
		doubleToAscii(value, DtoaMode.FIXED, requestedDigits, decimalRep);

		createDecimalRepresentation(decimalRep, value, requestedDigits, formatOptions);
	}

	/**
	 * Computes a representation in exponential format with <code>requestedDigits</code>
	 * after the decimal point. The last emitted digit is rounded.
	 * <p>
	 * Examples with <b>EMIT_POSITIVE_EXPONENT_SIGN</b> deactivated, and
	 * exponent_character set to <code>'e'</code>.
	 * <p>
	 * <code>
	 * toExponential(3.12, 1) -> "3.1e0"<br>
	 * toExponential(5.0, 3) -> "5.000e0"<br>
	 * toExponential(0.001, 2) -> "1.00e-3"<br>
	 * toExponential(3.1415, 4) -> "3.1415e0"<br>
	 * toExponential(3.1415, 3) -> "3.142e0"<br>
	 * toExponential(123456789000000, 3) -> "1.235e14"<br>
	 * toExponential(1000000000000000019884624838656.0, 32) ->
	 * "1.00000000000000001988462483865600e30"<br>
	 * toExponential(1234, 0) -> "1e3"<br>
	 * </code>
	 *
	 * @param value           the value to format
	 * @param requestedDigits number of digits after the decimal point(last digit rounded)
	 * @param formatOptions   additional options for this number's formatting
	 * @param resultBuilder   the buffer to append the formatted value to
	 * @throws IllegalArgumentException if <code>requestedDigits > MAX_EXPONENTIAL_DIGITS</code>
	 */
	public static void toExponential(double value, int requestedDigits, FormatOptions formatOptions, Buffer resultBuilder) {
		Scratch scratch = borrowScratch();
		try {
			scratch.setOptions(formatOptions);
			scratch.begin(resultBuilder);
			toExponential(value, requestedDigits, scratch);
		} finally {
			releaseScratch(scratch);
		}
	}

	/**
	 * Computes an exponential representation with {@code requestedDigits} after the decimal point, using the given
	 * formatting options.
	 *
	 * @param value             the value to format
	 * @param requestedDigits   number of digits after the decimal point (last digit rounded)
	 * @param symbols           the symbols to use for special values and exponents
	 * @param explicitPlus      whether to emit a {@code '+'} before positive values
	 * @param spaceWhenPositive whether to emit a space before positive values
	 * @param alternateForm     whether to always emit a decimal point
	 * @param width             the minimum output width
	 * @param zeroPad           whether to pad with zeros instead of spaces
	 * @param leftAdjust        whether to left-adjust the output
	 * @param resultBuilder     the buffer to append the formatted value to
	 */
	public static void toExponential(
		double value, int requestedDigits, Symbols symbols, boolean explicitPlus, boolean spaceWhenPositive,
		boolean alternateForm, int width, boolean zeroPad, boolean leftAdjust, Buffer resultBuilder
	) {
		Scratch scratch = borrowScratch();
		try {
			scratch.setOptions(symbols, explicitPlus, spaceWhenPositive, alternateForm, width, zeroPad, leftAdjust);
			scratch.begin(resultBuilder);
			toExponential(value, requestedDigits, scratch);
		} finally {
			releaseScratch(scratch);
		}
	}

	private static void toExponential(double value, int requestedDigits, Scratch formatOptions) {
		if (Doubles.isSpecial(value)) {
			handleSpecialValues(value, formatOptions);
			return;
		}

		if (requestedDigits < 0) {
			throw new IllegalArgumentException(String.format("requestedDigits must be >= 0. got: %d", requestedDigits));
		}

		if (requestedDigits > MAX_EXPONENTIAL_DIGITS) {
			throw new IllegalArgumentException(String.format("requestedDigits must be less than %d. got: %d", MAX_EXPONENTIAL_DIGITS, requestedDigits));
		}


		// DOUBLE_CONVERSION_ASSERT(EXPONENTIAL_REP_CAPACITY > BASE_10_MAXIMAL_LENGTH);
		DecimalRepBuf decimalRep = formatOptions.decimalRep;

		doubleToAscii(value, DtoaMode.PRECISION, requestedDigits + 1, decimalRep);
		assert decimalRep.length() <= requestedDigits + 1;

		decimalRep.zeroExtend(requestedDigits + 1);

		int exponent = decimalRep.getPointPosition() - 1;
		createExponentialRepresentation(decimalRep, value, decimalRep.length(), exponent, formatOptions);
	}

	/**
	 * Computes 'precision' leading digits of the given 'value' and returns them
	 * either in exponential or decimal format, depending on
	 * PrecisionPolicy.max{Leading|Trailing}Zeros (given to the
	 * constructor).
	 * <p>
	 * The last computed digit is rounded.
	 * </p>
	 * Example with PrecisionPolicy.maxLeadingZeros = 6.
	 * <p>
	 * <code>
	 * toPrecision(0.0000012345, 2) -> "0.0000012"<br>
	 * toPrecision(0.00000012345, 2) -> "1.2e-7"<br>
	 * </code>
	 * <p>
	 * Similarily the converter may add up to
	 * PrecisionPolicy.maxTrailingZeros in precision mode to avoid
	 * returning an exponential representation. A zero added by the
	 * <b>EMIT_TRAILING_ZERO_AFTER_POINT</b> flag is counted for this limit.
	 * <p>
	 * Examples for PrecisionPolicy.maxTrailingZeros = 1:
	 * </p>
	 * <code>
	 * toPrecision(230.0, 2) -> "230"<br>
	 * toPrecision(230.0, 2) -> "230."  with EMIT_TRAILING_DECIMAL_POINT.<br>
	 * toPrecision(230.0, 2) -> "2.3e2" with EMIT_TRAILING_ZERO_AFTER_POINT.<br>
	 * </code>
	 * <p>
	 * Examples for PrecisionPolicy.maxTrailingZeros = 3, and no
	 * EMIT_TRAILING_ZERO_AFTER_POINT:
	 * </p>
	 * <code>
	 * toPrecision(123450.0, 6) -> "123450"<br>
	 * toPrecision(123450.0, 5) -> "123450"<br>
	 * toPrecision(123450.0, 4) -> "123500"<br>
	 * toPrecision(123450.0, 3) -> "123000"<br>
	 * toPrecision(123450.0, 2) -> "1.2e5"<br>
	 * </code>
	 *
	 * @param value         the value to format
	 * @param precision     the number of significant digits to format
	 * @param formatOptions additional options for this number's formatting
	 * @param resultBuilder the buffer to append the formatted value to
	 * @throws IllegalArgumentException when <code>precision &lt; MIN_PRECISION_DIGITS</code> or
	 *                                  <code>precision > MAX_PRECISION_DIGITS</code>
	 */
	public static void toPrecision(double value, int precision, FormatOptions formatOptions, Buffer resultBuilder) {
		Scratch scratch = borrowScratch();
		try {
			scratch.setOptions(formatOptions);
			scratch.begin(resultBuilder);
			toPrecision(value, precision, scratch);
		} finally {
			releaseScratch(scratch);
		}
	}

	/**
	 * Format {@code value} at the given precision directly into a caller-provided byte array. The array is written using
	 * the same ASCII encoding as {@link Buffer} and must be large enough to hold the result.
	 *
	 * @param value         the value to format
	 * @param precision     the number of significant digits to format
	 * @param formatOptions additional options for this number's formatting
	 * @param result        the array to write the formatted value to
	 * @return the number of bytes written
	 */
	public static int toPrecisionBytes(double value, int precision, FormatOptions formatOptions, byte[] result) {
		Scratch scratch = borrowScratch();
		try {
			scratch.setOptions(formatOptions);
			scratch.begin(result);
			toPrecision(value, precision, scratch);
			return scratch.bytesLength;
		} finally {
			releaseScratch(scratch);
		}
	}

	/**
	 * Computes {@code precision} significant digits of {@code value}, using the given formatting options.
	 *
	 * @param value             the value to format
	 * @param precision         the number of significant digits to format
	 * @param symbols           the symbols to use for special values and exponents
	 * @param explicitPlus      whether to emit a {@code '+'} before positive values
	 * @param spaceWhenPositive whether to emit a space before positive values
	 * @param alternateForm     whether to always emit a decimal point
	 * @param width             the minimum output width
	 * @param zeroPad           whether to pad with zeros instead of spaces
	 * @param leftAdjust        whether to left-adjust the output
	 * @param resultBuilder     the buffer to append the formatted value to
	 */
	public static void toPrecision(
		double value, int precision, Symbols symbols, boolean explicitPlus, boolean spaceWhenPositive,
		boolean alternateForm, int width, boolean zeroPad, boolean leftAdjust, Buffer resultBuilder
	) {
		Scratch scratch = borrowScratch();
		try {
			scratch.setOptions(symbols, explicitPlus, spaceWhenPositive, alternateForm, width, zeroPad, leftAdjust);
			scratch.begin(resultBuilder);
			toPrecision(value, precision, scratch);
		} finally {
			releaseScratch(scratch);
		}
	}

	private static void toPrecision(double value, int precision, Scratch formatOptions) {
		if (Doubles.isSpecial(value)) {
			handleSpecialValues(value, formatOptions);
			return;
		}

		if (precision < MIN_PRECISION_DIGITS || precision > MAX_PRECISION_DIGITS) {
			throw new IllegalArgumentException(String.format("argument precision must be in range (%d,%d)", MIN_PRECISION_DIGITS, MAX_PRECISION_DIGITS));
		}

		// Find a sufficiently precise decimal representation of n.
		// Add one for the terminating null character.
		DecimalRepBuf decimalRep = formatOptions.decimalRep;
		doubleToAscii(value, DtoaMode.PRECISION, precision, decimalRep);
		assert decimalRep.length() <= precision;

		// The exponent if we print the number as x.xxeyyy. That is with the
		// decimal point after the first digit.
		int decimalPoint = decimalRep.getPointPosition();
		int exponent = decimalPoint - 1;

		boolean asExponential = (-decimalPoint + 1 > MAX_LEADING_ZEROS) || (decimalPoint - precision > MAX_TRAILING_ZEROS);
		if (!formatOptions.alternateForm) {
			// Truncate trailing zeros that occur after the decimal point (if exponential,
			// that is everything after the first digit).
			decimalRep.truncateZeros(asExponential);
			// Clamp precision to avoid the code below re-adding the zeros.
			precision = Math.min(precision, decimalRep.length());
		}
		if (asExponential) {
			// Fill buffer to contain 'precision' digits.
			// Usually the buffer is already at the correct length, but 'doubleToAscii'
			// is allowed to return less characters.
			decimalRep.zeroExtend(precision);

			createExponentialRepresentation(decimalRep, value, precision, exponent, formatOptions);
		} else {
			createDecimalRepresentation(decimalRep, value, Math.max(0, precision - decimalRep.getPointPosition()), formatOptions);
		}
	}

	/**
	 * Computes a representation in hexadecimal exponential format with <code>requestedDigits</code> after the decimal
	 * point. The last emitted digit is rounded.
	 *
	 * @param value           The value to format.
	 * @param requestedDigits The number of digits after the decimal place, or {@code -1}.
	 * @param formatOptions   Additional options for this number's formatting.
	 * @param resultBuilder   The buffer to output to.
	 */
	public static void toHex(double value, int requestedDigits, FormatOptions formatOptions, Buffer resultBuilder) {
		Scratch scratch = borrowScratch();
		try {
			scratch.setOptions(formatOptions);
			scratch.begin(resultBuilder);
			toHex(value, requestedDigits, scratch);
		} finally {
			releaseScratch(scratch);
		}
	}

	/**
	 * Computes a hexadecimal exponential representation with {@code requestedDigits} after the decimal point, using the
	 * given formatting options.
	 *
	 * @param value             the value to format
	 * @param requestedDigits   the number of digits after the decimal place, or {@code -1}
	 * @param symbols           the symbols to use for special values and exponents
	 * @param explicitPlus      whether to emit a {@code '+'} before positive values
	 * @param spaceWhenPositive whether to emit a space before positive values
	 * @param alternateForm     whether to always emit a decimal point
	 * @param width             the minimum output width
	 * @param zeroPad           whether to pad with zeros instead of spaces
	 * @param leftAdjust        whether to left-adjust the output
	 * @param resultBuilder     the buffer to append the formatted value to
	 */
	public static void toHex(
		double value, int requestedDigits, Symbols symbols, boolean explicitPlus, boolean spaceWhenPositive,
		boolean alternateForm, int width, boolean zeroPad, boolean leftAdjust, Buffer resultBuilder
	) {
		Scratch scratch = borrowScratch();
		try {
			scratch.setOptions(symbols, explicitPlus, spaceWhenPositive, alternateForm, width, zeroPad, leftAdjust);
			scratch.begin(resultBuilder);
			toHex(value, requestedDigits, scratch);
		} finally {
			releaseScratch(scratch);
		}
	}

	private static void toHex(double value, int requestedDigits, Scratch formatOptions) {
		if (Doubles.isSpecial(value)) {
			handleSpecialValues(value, formatOptions);
			return;
		}

		boolean negative = shouldEmitMinus(value);

		double absValue = Math.abs(value);
		createHexSignificand(absValue, requestedDigits, formatOptions);

		int exponentValue = absValue == 0 ? 0 : Doubles.exponent(absValue) + Doubles.PHYSICAL_SIGNIFICAND_SIZE;
		char[] exponentBuffer = formatOptions.exponentBuffer;
		int exponentStart = createExponentPart(exponentValue, 1, exponentBuffer);
		int exponentLength = exponentBuffer.length - exponentStart;

		int valueWidth = formatOptions.hexSignificandLength + exponentLength + 3;
		if (negative || formatOptions.explicitPlus || formatOptions.spaceWhenPositive) valueWidth++;
		int padWidth = formatOptions.width <= 0 ? 0 : formatOptions.width - valueWidth;

		if (padWidth > 0 && !formatOptions.leftAdjust && !formatOptions.zeroPad) {
			addPadding(formatOptions, ' ', padWidth);
		}

		appendSign(value, formatOptions);
		formatOptions.append('0');
		formatOptions.append(formatOptions.symbols.hexSeparator());

		if (padWidth > 0 && !formatOptions.leftAdjust && formatOptions.zeroPad) {
			addPadding(formatOptions, '0', padWidth);
		}

		formatOptions.append(formatOptions.hexSignificandBuffer, formatOptions.hexSignificandStart, formatOptions.hexSignificandLength);
		formatOptions.append(formatOptions.symbols.hexExponent());
		formatOptions.append(exponentBuffer, exponentStart, exponentLength);

		if (padWidth > 0 && formatOptions.leftAdjust) addPadding(formatOptions, ' ', padWidth);
	}

	private static void createHexSignificand(double value, int requestedDigits, Scratch fo) {
		// Compute the significand, and then truncate it to requestedDigits
		int shiftDistance = requestedDigits == -1 || requestedDigits >= 13 ? 0 : Doubles.SIGNIFICAND_SIZE - (1 + requestedDigits * 4);
		long significand = Doubles.significand(value);
		long truncatedSig = significand >>> shiftDistance;

		// Round our value if needed.
		long roundingBits = significand & ~(~0L << shiftDistance);
		boolean leastZero = (truncatedSig & 0x1L) == 0L;
		boolean round = ((1L << (shiftDistance - 1)) & roundingBits) != 0L;
		boolean sticky = shiftDistance > 1 && (~(1L << (shiftDistance - 1)) & roundingBits) != 0;
		if ((leastZero && round && sticky) || (!leastZero && round)) truncatedSig++;

		final int minLength = 15;
		fo.ensureHexSignificandCapacity(minLength + Math.max(0, requestedDigits));
		char[] mainBuffer = fo.hexSignificandBuffer;

		// Now blat out the long
		int i = minLength, end = minLength - 1;
		long shrinkingSig = truncatedSig;
		do {
			var digit = shrinkingSig & 0xf;
			mainBuffer[--i] = digit <= 9
				? UnsignedValues.digitToChar(digit)
				: (char) (fo.symbols.hexBase() + (digit - 10));
			shrinkingSig >>>= 4L;
		} while (shrinkingSig != 0);

		// If a denormal, push a '0' to the start.
		if (Doubles.isDenormal(value)) mainBuffer[--i] = '0';

		// Remove trailing '0's.
		while (end > i && mainBuffer[end] == '0') end--;

		// Pad with extra 0s if needed.
		int expectedEnd = i + requestedDigits;
		while (end < expectedEnd) mainBuffer[++end] = '0';

		// Add a decimal place in.
		if (end - i > 0 || fo.alternateForm) {
			mainBuffer[i - 1] = mainBuffer[i];
			mainBuffer[i] = '.';
			i--;
		}

		fo.hexSignificandStart = i;
		fo.hexSignificandLength = end - i + 1;
	}

	@SuppressWarnings("operation.mixed.unsignedrhs")
	private static boolean shouldEmitMinus(double value) {
		return (Double.doubleToRawLongBits(value) & Doubles.SIGN_MASK) != 0;
	}

	private static void appendSign(double value, Scratch formatOptions) {
		if (shouldEmitMinus(value)) {
			formatOptions.append('-');
		} else if (formatOptions.spaceWhenPositive) {
			formatOptions.append(' ');
		} else if (formatOptions.explicitPlus) {
			formatOptions.append('+');
		}
	}

	enum DtoaMode {
		// Produce a fixed number of digits after the decimal point.
		// For instance fixed(0.1, 4) becomes 0.1000
		// If the input number is big, the output will be big.
		FIXED,
		// Fixed number of digits (independent of the decimal point).
		PRECISION
	}

	private static BigNumDtoa.BignumDtoaMode dtoaToBignumDtoaMode(DoubleToStringConverter.DtoaMode dtoaMode) {
		return switch (dtoaMode) {
			case FIXED -> BigNumDtoa.BignumDtoaMode.FIXED;
			case PRECISION -> BigNumDtoa.BignumDtoaMode.PRECISION;
		};
	}

	/**
	 * Converts the given double <code>v</code> to digit characters. <code>v</code> must
	 * not be <code>NaN</code>, <code>+Infinity</code>, or <code>-Infinity</code>.
	 * <p>
	 * The result should be interpreted as <code>buffer * 10^(outPoint-outLength)</code>.
	 * <p>
	 * The digits are written to the  <code>buffer</code> in the platform's charset, which is
	 * often UTF-8 (with ASCII-range digits) but may be another charset, such
	 * as EBCDIC.
	 * <p>
	 * The output depends on the given mode:<br>
	 * <ul>
	 *  <li>
	 *     {@link DtoaMode#FIXED FIXED}: produces digits necessary to print a given number with
	 *    'requestedDigits' digits after the decimal outPoint. The produced digits
	 *    might be too short in which case the caller has to fill the remainder
	 *    with '0's.
	 * <p>
	 *    <b>Example:</b> toFixed(0.001, 5) is allowed to return  <code>buffer="1", outPoint=-2</code>.
	 * <p>
	 *    Halfway cases are rounded towards +/-Infinity (away from 0). The call
	 *    toFixed(0.15, 2) thus returns  buffer="2", outPoint=0.
	 * <p>
	 *    The returned buffer may contain digits that would be truncated from the
	 *    shortest representation of the input.
	 * <p>
	 *  </li>
	 *  <li>
	 *    {@link DtoaMode#PRECISION PRECISION}: produces 'requestedDigits' where the first digit is not '0'.
	 *    Even though the outLength of produced digits usually equals
	 *    'requestedDigits', the function is allowed to return fewer digits, in
	 *    which case the caller has to fill the missing digits with '0's.
	 * <p>
	 *    Halfway cases are again rounded away from 0.
	 *  </li>
	 * </ul>
	 * <p>
	 * <code>doubleToAscii</code> expects the given buffer to be big enough to hold all
	 *   digits. The requestedDigits parameter and the padding-zeroes limit the size of the
	 *   output. Don't forget the decimal point and the exponent character when
	 *   computing the maximal output size.
	 *
	 * @param v               the value to be converted to digits
	 *                        <p>
	 * @param mode            the {@link DtoaMode DtoaMode} used for the conversion
	 *                        <p>
	 * @param requestedDigits for <b>FIXED</b> the number of digits after the decimal point,
	 *                        for <b>PRECISION</b> the number of digits where the first digit is not '0',
	 *                        <p>
	 * @param buffer          the {@link DecimalRepBuf} initialized with enough space for the conversion(explained above). On
	 *                        successful completion this buffer contains the digits,
	 *                        the {@link DecimalRepBuf#getPointPosition() pointPosition},
	 *                        and the {@link DecimalRepBuf#getSign() sign} of the number.
	 */
	static void doubleToAscii(double v, DtoaMode mode, int requestedDigits, DecimalRepBuf buffer) {
		assert !Doubles.isSpecial(v) : "value can't be a special value";
		requireArg(requestedDigits >= 0, "requestedDigits must be >= 0");

		// begin with an empty buffer
		buffer.reset();

		if (Doubles.sign(v) < 0) {
			buffer.setSign(true);
			v = -v;
		} else {
			buffer.setSign(false);
		}

		if (mode == DtoaMode.PRECISION && requestedDigits == 0) {
			return;
		}

		if (v == 0.0) {
			buffer.append(0);
			buffer.setPointPosition(1);
			return;
		}

		boolean fastWorked = switch (mode) {
			case FIXED -> FixedDtoa.fastFixedDtoa(v, requestedDigits, buffer);
			case PRECISION -> FastDtoa.fastDtoa(v, requestedDigits, buffer);
		};
		if (fastWorked) return;

		buffer.reset();
		// If the fast dtoa didn't succeed use the slower bignum version.
		BigNumDtoa.BignumDtoaMode dtoaMode = dtoaToBignumDtoaMode(mode);
		BigNumDtoa.bignumDtoa(v, dtoaMode, requestedDigits, buffer);
	}

	/**
	 * Add character padding to the builder. If count is non-positive,
	 * nothing is added to the builder.
	 */
	private static void addPadding(Scratch sb, char character, int count) {
		for (int i = count; i > 0; i--) sb.append(character);
	}

	/**
	 * Parameter object for the symbols used during conversion.
	 * <p>
	 * {@link #infinitySymbol} and {@link #nanSymbol} provide the string representation for these special values.
	 * If the string is {@code null} and the special value is encountered then the conversion functions return false.
	 * <p>
	 * The {@link #exponentCharacter} is used in exponential representations. It is usually 'e' or 'E'.
	 *
	 * @param infinitySymbol    string representation of 'infinity' special value
	 * @param nanSymbol         string representation of 'NaN' special value
	 * @param exponentCharacter used in exponential representations, it is usually 'e' or 'E'
	 */
	public record Symbols(
		String infinitySymbol,
		String nanSymbol,
		@Unsigned int exponentCharacter,
		char hexSeparator,
		char hexExponent,
		char hexBase
	) {
		/** Symbols for lowercase output. */
		public static final Symbols LOWER_SYMBOLS = new Symbols("inf", "nan", 'e', 'x', 'p', 'a');
		/** Symbols for uppercase output. */
		public static final Symbols UPPER_SYMBOLS = new Symbols("INF", "NAN", 'E', 'X', 'P', 'A');
	}

	/**
	 * @param explicitPlus  if true, and the number is positive a '+' is emitted before the number
	 * @param alternateForm if true, the formatted output will end with '.' even if fractional part is zero.
	 * @param width         total width to pad the number or <code>-1</code> if no padding requested
	 * @param zeroPad       pad with zeros instead of spaces
	 * @param leftAdjust    add padding to the end of instead of the beginning
	 */
	public record FormatOptions(
		Symbols symbols,
		boolean explicitPlus,
		boolean spaceWhenPositive,
		boolean alternateForm,
		int width,
		boolean zeroPad,
		boolean leftAdjust
	) {
		/** The default formatting options. */
		public static final FormatOptions DEFAULT = new FormatOptions(
			Symbols.LOWER_SYMBOLS, false, false, false, -1, false, false
		);
	}

}
