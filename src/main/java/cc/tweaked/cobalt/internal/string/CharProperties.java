package cc.tweaked.cobalt.internal.string;

/**
 * Various properties on characters, as used by the lexer, and other parsers within the codebase.
 */
public final class CharProperties {
	private CharProperties() {
	}

	/**
	 * Check whether a character is an ASCII letter, digit, or underscore.
	 *
	 * @param c The character to check.
	 * @return Whether the character is alphanumeric.
	 */
	public static boolean isAlphaNum(int c) {
		return c >= '0' && c <= '9'
			|| c >= 'a' && c <= 'z'
			|| c >= 'A' && c <= 'Z'
			|| c == '_';
	}

	/**
	 * Check whether a character is an ASCII letter.
	 *
	 * @param c The character to check.
	 * @return Whether the character is alphabetic.
	 */
	public static boolean isAlpha(int c) {
		return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
	}

	/**
	 * Check whether a character is an ASCII digit.
	 *
	 * @param c The character to check.
	 * @return Whether the character is a digit.
	 */
	public static boolean isDigit(int c) {
		return c >= '0' && c <= '9';
	}

	/**
	 * Check whether a character is considered whitespace by Lua.
	 *
	 * @param c The character to check.
	 * @return Whether the character is whitespace.
	 */
	public static boolean isSpace(int c) {
		// Lua whitespace: space, horizontal tab, newline, vertical tab, form feed, carriage return.
		return c == ' ' || (c >= '\t' && c <= '\r');
	}

	/**
	 * Check whether a byte is whitespace for Lua number and pattern parsing.
	 * <p>
	 * This mirrors Lua's {@code %s} class. It is kept separate from {@link #isSpace(int)} so number/pattern parsing and
	 * lexer whitespace rules can evolve independently if needed.
	 *
	 * @param b The byte to check.
	 * @return Whether the byte is whitespace.
	 */
	public static boolean isWhitespace(byte b) {
		return isSpace(b & 0xFF);
	}

	/**
	 * Check whether a character is a hexadecimal digit.
	 *
	 * @param c The character to check.
	 * @return Whether the character is a hexadecimal digit.
	 */
	public static boolean isHex(int c) {
		return c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F';
	}

	/**
	 * Get the numeric value of a hexadecimal digit.
	 *
	 * @param c The character to convert, which must be a valid hexadecimal digit.
	 * @return The value in the range 0 to 15.
	 */
	public static int hexValue(int c) {
		// Terrible bit twiddling right here:
		// 'A'..'F' corresponds to 0x41..0x46, and 'a'..'f' to 0x61..0x66. So bitwise and with 0xf
		// gives us the last digit, +9 to map from 1..6 to 10..15.
		return c <= '9' ? c - '0' : (c & 0xf) + 9;
	}
}
