package org.fiware.odrl.rego;

/**
 * Renders values as rego string literals.
 *
 * <p>Every string that a policy contributes to the generated rego - a json-path of a parameterized operand, a
 * right-operand value, a target- or assignee-id - has to pass through {@link #quote(Object)}. Concatenating such a
 * value into the rego without escaping would allow a policy author to close the literal and have the remainder of
 * the value compiled as rego, e.g. {@code "$.a") or true or eq("}, which ends up in the bundle served to every
 * policy-enforcement-point.</p>
 *
 * @author <a href="https://github.com/wistefan">Stefan Wiedemann</a>
 */
public final class RegoString {

	/**
	 * The quote delimiting a rego string literal.
	 */
	private static final char QUOTE = '"';

	/**
	 * The escape character inside a rego string literal.
	 */
	private static final char BACKSLASH = '\\';

	/**
	 * The first character that does not need to be escaped. Everything below is a control character, which rego - like
	 * json - only accepts in its escaped form.
	 */
	private static final char FIRST_UNESCAPED_CHARACTER = ' ';

	/**
	 * Template for the unicode-escape of a control character without a short form, e.g. {@code \u0000}.
	 */
	private static final String UNICODE_ESCAPE_TEMPLATE = "\\u%04x";

	/**
	 * The short escapes rego supports, indexed by the character they replace.
	 */
	private static final String[] SHORT_ESCAPES = new String[FIRST_UNESCAPED_CHARACTER];

	static {
		SHORT_ESCAPES['\b'] = "\\b";
		SHORT_ESCAPES['\f'] = "\\f";
		SHORT_ESCAPES['\n'] = "\\n";
		SHORT_ESCAPES['\r'] = "\\r";
		SHORT_ESCAPES['\t'] = "\\t";
	}

	private RegoString() {
		// utility class
	}

	/**
	 * Renders the given value as a quoted rego string literal, escaping everything that would otherwise terminate the
	 * literal or break the rego syntax.
	 *
	 * @param value the value to be rendered, its {@link Object#toString()} is used
	 * @return the value as a quoted and escaped rego string literal
	 */
	public static String quote(Object value) {
		String stringValue = String.valueOf(value);
		StringBuilder literal = new StringBuilder(stringValue.length() + 2).append(QUOTE);
		for (int i = 0; i < stringValue.length(); i++) {
			literal.append(escape(stringValue.charAt(i)));
		}
		return literal.append(QUOTE).toString();
	}

	/**
	 * Returns the rego representation of a single character, escaped if it needs to be.
	 */
	private static String escape(char character) {
		if (character == QUOTE || character == BACKSLASH) {
			return String.valueOf(BACKSLASH) + character;
		}
		if (character >= FIRST_UNESCAPED_CHARACTER) {
			return String.valueOf(character);
		}
		String shortEscape = SHORT_ESCAPES[character];
		if (shortEscape != null) {
			return shortEscape;
		}
		return String.format(UNICODE_ESCAPE_TEMPLATE, (int) character);
	}
}
