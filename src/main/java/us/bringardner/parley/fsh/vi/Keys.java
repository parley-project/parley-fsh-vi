/**
 * <PRE>
 *
 * Copyright Tony Bringardner 2026 <A href="http://bringardner.com/tony">Tony Bringardner</A>
 *
 *   Licensed under the Apache License, Version 2.0 (the "License");
 *   you may not use this file except in compliance with the License.
 *   You may obtain a copy of the License at
 *
 *       <A href="http://www.apache.org/licenses/LICENSE-2.0">http://www.apache.org/licenses/LICENSE-2.0</A>
 *
 *   Unless required by applicable law or agreed to in writing, software
 *   distributed under the License is distributed on an "AS IS" BASIS,
 *   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *   See the License for the specific language governing permissions and
 *   limitations under the License.
 *  </PRE>
 *
 *	@author Tony Bringardner
 */
package us.bringardner.parley.fsh.vi;

import java.util.ArrayList;
import java.util.List;

/**
 * The keys vi reads, as ints: a character is itself, Ctrl-X is the control character, and the keys that
 * are not characters are above the basic plane. {@link #parse} turns the notation the tests and the
 * documentation use ({@code <Esc>}, {@code <C-r>}, {@code <CR>}) into keys.
 */
public class Keys {

	public static final int ESC = 27;
	public static final int CR = 13;
	public static final int TAB = 9;
	public static final int BS = 127;
	public static final int UP = 0x10001;
	public static final int DOWN = 0x10002;
	public static final int LEFT = 0x10003;
	public static final int RIGHT = 0x10004;
	public static final int HOME = 0x10005;
	public static final int END = 0x10006;
	public static final int PAGE_UP = 0x10007;
	public static final int PAGE_DOWN = 0x10008;
	public static final int DELETE = 0x10009;
	/** Ctrl-@ or Ctrl-Space (the key 0 is no key) */
	public static final int NUL = 0x10100;

	private static final String[] NAMES = {"Up", "Down", "Left", "Right", "Home", "End", "PageUp", "PageDown", "Del"};

	private Keys() {
	}

	/** Ctrl with a letter: ctrl('r') */
	public static int ctrl(char c) {
		return c & 0x1f;
	}

	/**
	 * Keys from text: every character is a key, except what is in angle brackets: {@code <Esc> <CR> <BS>
	 * <Tab> <Space> <lt> <Up> <Down> <Left> <Right> <Home> <End> <PageUp> <PageDown> <Del> <C-x>}.
	 */
	public static int[] parse(String s) {
		List<Integer> keys = new ArrayList<>();
		for(int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			int close = c == '<' ? s.indexOf('>', i) : -1;
			if( close > i+1 ) {
				int k = named(s.substring(i+1, close));
				if( k >= 0 ) {
					keys.add(k);
					i = close;
					continue;
				}
			}
			keys.add((int)c);
		}
		int[] ret = new int[keys.size()];
		for(int i = 0; i < ret.length; i++) {
			ret[i] = keys.get(i);
		}
		return ret;
	}

	private static int named(String n) {
		switch( n.toLowerCase() ) {
		case "esc":
			return ESC;
		case "cr":
		case "enter":
		case "return":
			return CR;
		case "bs":
			return BS;
		case "tab":
			return TAB;
		case "space":
			return ' ';
		case "lt":
			return '<';
		case "nul":
		case "c-@":
		case "c-space":
			return NUL;
		default:
			break;
		}
		if( n.length() == 3 && (n.startsWith("C-") || n.startsWith("c-")) ) {
			return ctrl(Character.toLowerCase(n.charAt(2)));
		}
		for(int i = 0; i < NAMES.length; i++) {
			if( NAMES[i].equalsIgnoreCase(n) ) {
				return 0x10001+i;
			}
		}
		return -1;
	}

	/** a key kept in a register (a macro): the keys above the basic plane go to the private use area */
	static char encode(int k) {
		return k >= 0x10000 ? (char)(0xF700+(k-0x10000)) : (char)k;
	}

	static int decode(char c) {
		return c >= 0xF700 && c < 0xF700+0x20 ? 0x10000+(c-0xF700) : c;
	}
}
