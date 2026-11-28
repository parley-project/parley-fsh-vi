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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The key mappings (:map :nmap :vmap :imap and the noremap forms) and the insert abbreviations (:ab) of one
 * editor. A mode is one of n (normal), v (visual) and i (insert).
 */
public class KeyMaps {

	/** one mapping */
	public static class Entry {
		public final int[] lhs;
		public final int[] rhs;
		public final boolean noremap;

		Entry(int[] lhs, int[] rhs, boolean noremap) {
			this.lhs = lhs;
			this.rhs = rhs;
			this.noremap = noremap;
		}
	}

	private final Map<Character, List<Entry>> tables = new LinkedHashMap<>();
	private final Map<String, String> abbreviations = new LinkedHashMap<>();

	public boolean any(char mode) {
		List<Entry> l = tables.get(mode);
		return l != null && !l.isEmpty();
	}

	public void add(char mode, int[] lhs, int[] rhs, boolean noremap) {
		List<Entry> l = tables.computeIfAbsent(mode, m -> new ArrayList<>());
		l.removeIf(e -> java.util.Arrays.equals(e.lhs, lhs));
		l.add(new Entry(lhs, rhs, noremap));
	}

	public boolean remove(char mode, int[] lhs) {
		List<Entry> l = tables.get(mode);
		return l != null && l.removeIf(e -> java.util.Arrays.equals(e.lhs, lhs));
	}

	public void clear(char mode) {
		tables.remove(mode);
	}

	public List<Entry> list(char mode) {
		List<Entry> l = tables.get(mode);
		return l == null ? new ArrayList<>() : new ArrayList<>(l);
	}

	/** the mapping whose left side is exactly these keys */
	public Entry exact(char mode, List<Integer> keys) {
		for(Entry e : list(mode)) {
			if( same(e.lhs, keys, 0, keys.size()) ) {
				return e;
			}
		}
		return null;
	}

	/** is there a longer left side that starts with these keys */
	public boolean longer(char mode, List<Integer> keys) {
		for(Entry e : list(mode)) {
			if( e.lhs.length > keys.size() ) {
				boolean prefix = true;
				for(int i = 0; i < keys.size() && prefix; i++) {
					prefix = e.lhs[i] == keys.get(i);
				}
				if( prefix ) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean same(int[] lhs, List<Integer> keys, int from, int n) {
		if( lhs.length != n || from+n > keys.size() ) {
			return false;
		}
		for(int i = 0; i < n; i++) {
			if( lhs[i] != keys.get(from+i) ) {
				return false;
			}
		}
		return true;
	}

	/** what a mapping turns into: its right side, and in a recursive mapping the mappings in that, up to 20 deep */
	public List<Integer> expand(char mode, Entry e) {
		List<Integer> rhs = new ArrayList<>();
		for(int k : e.rhs) {
			rhs.add(k);
		}
		return e.noremap ? rhs : expand(mode, rhs, 1);
	}

	private List<Integer> expand(char mode, List<Integer> keys, int depth) {
		if( depth > 20 ) {
			return keys;
		}
		List<Integer> out = new ArrayList<>();
		int i = 0;
		while( i < keys.size() ) {
			Entry best = null;
			for(Entry m : list(mode)) {
				if( (best == null || m.lhs.length > best.lhs.length) && same(m.lhs, keys, i, m.lhs.length) ) {
					best = m;
				}
			}
			if( best == null ) {
				out.add(keys.get(i++));
				continue;
			}
			List<Integer> rhs = new ArrayList<>();
			for(int k : best.rhs) {
				rhs.add(k);
			}
			out.addAll(best.noremap ? rhs : expand(mode, rhs, depth+1));
			i += best.lhs.length;
		}
		return out;
	}

	public boolean hasAbbreviations() {
		return !abbreviations.isEmpty();
	}

	public void abbreviate(String lhs, String rhs) {
		abbreviations.put(lhs, rhs);
	}

	public boolean unabbreviate(String lhs) {
		return abbreviations.remove(lhs) != null;
	}

	public void clearAbbreviations() {
		abbreviations.clear();
	}

	public String abbreviation(String lhs) {
		return abbreviations.get(lhs);
	}

	public Map<String, String> abbreviations() {
		return new LinkedHashMap<>(abbreviations);
	}

	/** keys as the notation Keys.parse reads */
	public static String show(int[] keys) {
		StringBuilder sb = new StringBuilder();
		for(int k : keys) {
			if( k == Keys.ESC ) {
				sb.append("<Esc>");
			} else if( k == Keys.CR ) {
				sb.append("<CR>");
			} else if( k == Keys.TAB ) {
				sb.append("<Tab>");
			} else if( k == ' ' ) {
				sb.append("<Space>");
			} else if( k == '<' ) {
				sb.append("<lt>");
			} else if( k >= 32 && k < 127 || k >= 160 && k < 0x10000 ) {
				sb.append((char)k);
			} else if( k > 0 && k < 32 ) {
				sb.append("<C-").append((char)(k+'a'-1)).append('>');
			} else {
				sb.append("<0x").append(Integer.toHexString(k)).append('>');
			}
		}
		return sb.toString();
	}
}
