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
package cc.tweaked.cobalt.internal.string;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CharPropertiesTest {
	@Test
	public void whitespaceContractsMatchAsciiWhitespace() {
		for (int c = 0; c < 256; c++) {
			boolean expected = c == ' ' || (c >= '\t' && c <= '\r');
			assertEquals(expected, CharProperties.isSpace(c), "isSpace(" + c + ")");
			assertEquals(expected, CharProperties.isWhitespace((byte) c), "isWhitespace(" + c + ")");
		}
	}

	@Test
	public void numberParserTrimsOnlyWhitespace() {
		assertEquals(42.0, NumberParser.parse(bytes(" \t\n\u000B\f\r42 \t"), 0, 10, 10));
		assertEquals(0x51, NumberParser.parse(bytes("  +0x51p0  "), 0, 11, 10));
		assertTrue(Double.isNaN(NumberParser.parse(bytes(" \u0000 42"), 0, 5, 10)));
		assertTrue(Double.isNaN(NumberParser.parse(bytes("4\u00002"), 0, 3, 10)));
		assertTrue(Double.isNaN(NumberParser.parse(bytes(" \u0000 "), 0, 3, 10)));
	}

	private static byte[] bytes(String value) {
		return value.getBytes(StandardCharsets.ISO_8859_1);
	}
}
