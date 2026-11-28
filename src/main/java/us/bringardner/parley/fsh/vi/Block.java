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

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import us.bringardner.parley.fsh.vi.Vi.Mode;
import us.bringardner.parley.fsh.vi.Vi.Reg;

/**
 * Visual block mode: the commands on a rectangle of text, and putting a rectangle back.
 * Columns are screen columns (a tab is as wide as it is drawn), so a block through tab-indented
 * lines is the same rectangle on the screen.
 * 
 * @author Tony Bringardner
 */
class Block {

	/** the selected rectangle: the lines r1 to r2, the screen columns left to right (MAX_VALUE after $) */
	static class Rect {
		int r1;
		int r2;
		int left;
		int right;
		boolean dollar;
	}

	/** a line the typed text is also put in: its end, or the screen column, with the line made that wide first */
	private static class Target {
		final int row;
		final int vcol;
		final boolean end;
		final boolean pad;

		Target(int row, int vcol, boolean end, boolean pad) {
			this.row = row;
			this.vcol = vcol;
			this.end = end;
			this.pad = pad;
		}
	}

	private final Vi vi;

	Block(Vi vi) {
		this.vi = vi;
	}

	/** the screen columns a character covers, from the first to the last; past the end of the line, the one after it */
	int[] cell(String l, int idx) {
		int w = vi.displayCol(l, Math.min(idx, l.length()));
		if( idx < l.length() && l.charAt(idx) == '\t' ) {
			return new int[] {w, w+vi.opt.tabStop-w%vi.opt.tabStop-1};
		}
		return new int[] {w, w};
	}

	int width(String l) {
		return vi.displayCol(l, l.length());
	}

	/** the index of the character that covers a screen column, or the length of the line */
	int indexAt(String l, int vcol) {
		int i = 0;
		int w = 0;
		while( i < l.length() ) {
			int cw = l.charAt(i) == '\t' ? vi.opt.tabStop-w%vi.opt.tabStop : 1;
			if( w+cw > vcol ) {
				break;
			}
			w += cw;
			i++;
		}
		return i;
	}

	/** the index after the last character that starts at or before a screen column */
	private int indexAfter(String l, int vcol) {
		int i = 0;
		int w = 0;
		while( i < l.length() && w <= vcol ) {
			w += l.charAt(i) == '\t' ? vi.opt.tabStop-w%vi.opt.tabStop : 1;
			i++;
		}
		return i;
	}

	Rect rect() {
		int[] a = cell(vi.line(Math.min(vi.anchorR, vi.lastLine())), vi.anchorC);
		int[] b = cell(vi.line(vi.row), vi.col);
		Rect r = new Rect();
		r.r1 = Math.min(vi.row, vi.anchorR);
		r.r2 = Math.max(vi.row, vi.anchorR);
		r.left = Math.min(a[0], b[0]);
		r.right = Math.max(a[1], b[1]);
		r.dollar = vi.want == Integer.MAX_VALUE;
		if( r.dollar ) {
			r.right = Integer.MAX_VALUE;
		}
		return r;
	}

	private int from(Rect rc, int r) {
		return indexAt(vi.line(r), rc.left);
	}

	private int to(Rect rc, int r) {
		String l = vi.line(r);
		return rc.dollar ? l.length() : Math.max(from(rc, r), indexAfter(l, rc.right));
	}

	private static String spaces(int n) {
		StringBuilder sb = new StringBuilder();
		for(int i = 0; i < n; i++) {
			sb.append(' ');
		}
		return sb.toString();
	}

	/**
	 * Do a command on the selected rectangle.
	 * @return false if the key is not a block command (the keys that work on any selection)
	 */
	boolean handle(int k, int reg) throws IOException {
		switch( k ) {
		case 'd':
		case 'x':
		case Keys.DELETE:
		case 'D': {
			Rect rc = rect();
			if( k == 'D' ) {
				rc.dollar = true;
				rc.right = Integer.MAX_VALUE;
			}
			vi.leaveVisual();
			delete(rc, reg);
			return true;
		}
		case 'y':
		case 'Y': {
			Rect rc = rect();
			vi.leaveVisual();
			yank(rc, reg);
			return true;
		}
		case 'c':
		case 's':
		case 'C': {
			Rect rc = rect();
			if( k == 'C' ) {
				rc.dollar = true;
				rc.right = Integer.MAX_VALUE;
			}
			vi.leaveVisual();
			change(rc, reg);
			return true;
		}
		case 'I':
		case 'A': {
			Rect rc = rect();
			vi.leaveVisual();
			insert(rc, k == 'A');
			return true;
		}
		case 'r': {
			int c = vi.key();
			if( c == Keys.ESC || c >= 0x10000 ) {
				return true;
			}
			Rect rc = rect();
			vi.leaveVisual();
			for(int r = rc.r1; r <= rc.r2; r++) {
				int f = from(rc, r);
				int t = to(rc, r);
				if( t > f ) {
					StringBuilder sb = new StringBuilder();
					for(int i = f; i < t; i++) {
						sb.append((char)c);
					}
					vi.change(r, f, r, t, sb.toString());
				}
			}
			vi.setCursor(rc.r1, from(rc, rc.r1));
			return true;
		}
		case '~':
		case 'u':
		case 'U': {
			Rect rc = rect();
			vi.leaveVisual();
			for(int r = rc.r1; r <= rc.r2; r++) {
				int f = from(rc, r);
				int t = to(rc, r);
				if( t > f ) {
					vi.apply(k == '~' ? '~' : (char)k, vi.charSpan(r, f, t), 0, 1);
				}
			}
			vi.setCursor(rc.r1, from(rc, rc.r1));
			return true;
		}
		case 'p':
		case 'P': {
			Reg r = vi.reg(reg);
			Rect rc = rect();
			vi.leaveVisual();
			if( r == null ) {
				return true;
			}
			delete(rc, 0);
			Reg deleted = vi.unnamed;
			vi.unnamed = r;
			int f = from(rc, rc.r1);
			vi.row = rc.r1;
			vi.col = f;
			boolean after = f >= vi.len(rc.r1) && vi.len(rc.r1) > 0;
			vi.clamp();
			vi.put(0, 1, after, false);
			vi.unnamed = deleted;
			return true;
		}
		case 'O': {
			int c = vi.anchorC;
			vi.anchorC = vi.col;
			vi.col = c;
			vi.clamp();
			return true;
		}
		default:
			return false;
		}
	}

	private String[] pieces(Rect rc) {
		String[] p = new String[rc.r2-rc.r1+1];
		for(int r = rc.r1; r <= rc.r2; r++) {
			p[r-rc.r1] = vi.line(r).substring(from(rc, r), to(rc, r));
		}
		return p;
	}

	private Reg register(Rect rc, String[] p) {
		int w = rc.right-rc.left+1;
		if( rc.dollar ) {
			w = 0;
			for(String s : p) {
				w = Math.max(w, vi.displayCol(s, s.length()));
			}
		}
		return new Reg(String.join("\n", p), false, true, w);
	}

	void yank(Rect rc, int reg) {
		vi.store(reg, register(rc, pieces(rc)), false);
		vi.setCursor(rc.r1, from(rc, rc.r1));
		if( rc.r2 > rc.r1 ) {
			vi.msg = "block of "+(rc.r2-rc.r1+1)+" lines yanked";
		}
	}

	void delete(Rect rc, int reg) {
		String[] p = pieces(rc);
		for(int r = rc.r1; r <= rc.r2; r++) {
			vi.change(r, from(rc, r), r, to(rc, r), "");
		}
		vi.store(reg, register(rc, p), true);
		vi.setCursor(rc.r1, from(rc, rc.r1));
		if( rc.r2 > rc.r1 ) {
			vi.msg = "block of "+(rc.r2-rc.r1+1)+" lines deleted";
		}
	}

	private void change(Rect rc, int reg) throws IOException {
		List<Target> others = new ArrayList<>();
		for(int r = rc.r1+1; r <= rc.r2; r++) {
			if( width(vi.line(r)) > rc.left ) {
				others.add(new Target(r, rc.left, false, false));
			}
		}
		delete(rc, reg);
		typeInAll(rc.r1, from(rc, rc.r1), others);
	}

	/** I and A: type once, and the text goes in every line of the block */
	private void insert(Rect rc, boolean append) throws IOException {
		List<Target> others = new ArrayList<>();
		int idx;
		int padded = 0;
		String first = vi.line(rc.r1);
		if( append ) {
			if( rc.dollar ) {
				idx = first.length();
			} else {
				padded = Math.max(0, rc.right+1-width(first));
				if( padded > 0 ) {
					vi.insertText(rc.r1, first.length(), spaces(padded));
				}
				idx = indexAt(vi.line(rc.r1), rc.right+1);
			}
			for(int r = rc.r1+1; r <= rc.r2; r++) {
				others.add(new Target(r, rc.right+1, rc.dollar, true));
			}
		} else {
			idx = from(rc, rc.r1);
			for(int r = rc.r1+1; r <= rc.r2; r++) {
				if( width(vi.line(r)) > rc.left ) {
					others.add(new Target(r, rc.left, false, false));
				}
			}
		}
		int len = first.length();
		typeInAll(rc.r1, idx, others);
		if( vi.lastInserted.isEmpty() && padded > 0 ) {
			vi.change(rc.r1, len, rc.r1, len+padded, "");
		}
		vi.setCursor(rc.r1, append ? vi.col : from(rc, rc.r1));
	}

	/** Type at a place in the first line, then put what was typed in the other lines too. */
	private void typeInAll(int r1, int idx, List<Target> others) throws IOException {
		vi.mode = Mode.INSERT;
		vi.row = r1;
		vi.col = idx;
		vi.clamp();
		vi.insertMode(Mode.INSERT, 1, (char)0);
		String t = vi.lastInserted;
		if( t.isEmpty() || t.indexOf('\n') >= 0 ) {
			return;
		}
		for(Target g : others) {
			String l = vi.line(g.row);
			if( g.pad && !g.end && width(l) < g.vcol ) {
				vi.insertText(g.row, l.length(), spaces(g.vcol-width(l)));
				l = vi.line(g.row);
			}
			vi.insertText(g.row, g.end ? l.length() : indexAt(l, g.vcol), t);
		}
	}

	/** Put a rectangle: each piece in a line, from the cursor's screen column on, short lines made long enough. */
	void put(Reg r, int n, boolean after) {
		String[] ps = r.text.split("\n", -1);
		String l0 = vi.line(vi.row);
		int vcol = after && l0.length() > 0 ? cell(l0, vi.col)[1]+1 : cell(l0, vi.col)[0];
		int start = vi.row;
		int firstIdx = 0;
		for(int i = 0; i < ps.length; i++) {
			int r2 = start+i;
			if( r2 > vi.lastLine() ) {
				vi.insertText(vi.lastLine(), vi.len(vi.lastLine()), "\n");
			}
			String l = vi.line(r2);
			if( width(l) < vcol ) {
				vi.insertText(r2, l.length(), spaces(vcol-width(l)));
				l = vi.line(r2);
			}
			int idx = indexAt(l, vcol);
			boolean atEnd = idx >= l.length();
			StringBuilder sb = new StringBuilder();
			for(int j = 0; j < n; j++) {
				sb.append(ps[i]);
				if( !(atEnd && j == n-1) ) {
					sb.append(spaces(Math.max(0, r.width-vi.displayCol(ps[i], ps[i].length()))));
				}
			}
			vi.insertText(r2, idx, sb.toString());
			if( i == 0 ) {
				firstIdx = idx;
			}
		}
		vi.setCursor(start, firstIdx);
	}
}
