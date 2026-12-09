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
import java.util.HashMap;
import java.util.Map;

import us.bringardner.fsh.spi.FullScreen;
import us.bringardner.parley.term.screen.Screen;
import us.bringardner.parley.term.screen.Style;
import us.bringardner.parley.term.tty.Key;

/** Draws a {@link Vi} on parley-term's screen (through {@link FullScreen}) and is where its keys come from. */
public class ViView implements Vi.Source {

	private final FullScreen terminal;
	private final Vi vi;
	private int left;
	/** where the cursor was put by the last draw (x, y) */
	int[] cursor = {0, 0};
	private boolean sized;
	/** the key that came with an Esc, to be returned next (0: none) */
	private int pending;

	public ViView(FullScreen terminal, Vi vi) {
		this.terminal = terminal;
		this.vi = vi;
		if( terminal != null ) {
			terminal.setRenderer(this::draw);
		}
	}

	/** a view with no terminal behind it: it can draw on a screen it is given, and has no keys */
	ViView(Vi vi) {
		this(null, vi);
	}

	/** Run the editor on this screen until it ends. */
	public void run() throws IOException {
		vi.run(this);
	}

	/** the key a terminal key is, or 0 for one vi has no use for */
	static int key(Key k) {
		switch( k.code ) {
		case CHAR: {
			int c = k.ch;
			if( k.ctrl ) {
				return c == ' ' || c == '@' ? Keys.NUL : Character.toUpperCase(c) & 0x1f;
			}
			return k.alt ? 0 : c;
		}
		case ENTER:
			return Keys.CR;
		case BACKSPACE:
			return Keys.BS;
		case TAB:
			return Keys.TAB;
		case ESC:
			return Keys.ESC;
		case UP:
			return Keys.UP;
		case DOWN:
			return Keys.DOWN;
		case LEFT:
			return Keys.LEFT;
		case RIGHT:
			return Keys.RIGHT;
		case HOME:
			return Keys.HOME;
		case END:
			return Keys.END;
		case PAGE_UP:
			return Keys.PAGE_UP;
		case PAGE_DOWN:
			return Keys.PAGE_DOWN;
		case DELETE:
			return Keys.DELETE;
		default:
			return 0;
		}
	}

	@Override
	public int next() throws IOException {
		if( !sized ) {
			// the height is known before the first key, not only after the first draw
			vi.height = Math.max(1, terminal.size()[1]-1);
			sized = true;
		}
		if( pending != 0 ) {
			int k = pending;
			pending = 0;
			return k;
		}
		for(;;) {
			Key ks = terminal.nextKey();
			if( ks == null ) {
				return -1;
			}
			if( ks.code == Key.Code.CHAR && ks.alt && !ks.ctrl && ks.ch != 0 ) {
				// Esc and a key that came together (typed fast, or pasted) look like Alt and the key, which vi
				// has no use for: they are what they were typed as, Esc and then the key
				pending = ks.ch;
				return Keys.ESC;
			}
			int k = key(ks);
			if( k != 0 ) {
				return k;
			}
		}
	}

	/** the text of a line as it is drawn: a tab is blanks to the next tab stop (^I with list), what can't be shown is ? */
	static String expand(String line, int tab, boolean list) {
		StringBuilder sb = new StringBuilder(line.length()+8);
		for(int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if( c == '\t' && list ) {
				sb.append("^I");
			} else if( c == '\t' ) {
				do {
					sb.append(' ');
				} while( sb.length()%tab != 0 );
			} else if( c < ' ' || c == 0x7f || Character.isSurrogate(c) ) {
				sb.append('?');
			} else {
				sb.append(c);
			}
		}
		if( list ) {
			sb.append('$');
		}
		return sb.toString();
	}

	/** the screen column of a character of a line as it is drawn */
	private int dcol(String line, int c) {
		return expand(line.substring(0, Math.min(c, line.length())), vi.opt.tabStop, vi.opt.list).length()-(vi.opt.list ? 1 : 0);
	}

	/** where the screen cells of the text are: the screen line each text line begins on, the width of the text, the gutter */
	private final Map<Integer, Integer> rowY = new HashMap<>();
	private int textWidth;
	private int gutterWidth;

	/** the screen cell of a column of a line, or null if it is not on the screen */
	private int[] cell(int r, int vcol, int height) {
		Integer y0 = rowY.get(r);
		if( y0 == null ) {
			return null;
		}
		int x;
		int y = y0;
		if( vi.opt.wrap ) {
			y += vcol/textWidth;
			x = vcol%textWidth;
		} else {
			x = vcol-left;
			if( x < 0 || x >= textWidth ) {
				return null;
			}
		}
		return y < height ? new int[] {gutterWidth+x, y} : null;
	}

	private int rowsOf(int r) {
		if( !vi.opt.wrap ) {
			return 1;
		}
		int w = expand(vi.line(r), vi.opt.tabStop, vi.opt.list).length();
		if( r == vi.row ) {
			w = Math.max(w, dcol(vi.line(r), vi.col)+1);
		}
		return Math.max(1, (w+textWidth-1)/textWidth);
	}

	void draw(Screen screen) {
		int cols = screen.width();
		int rows = screen.height();
		int height = Math.max(1, rows-1);
		vi.height = height;
		int lines = vi.lines();
		boolean numbers = vi.opt.number || vi.opt.relativeNumber;
		int gutter = numbers ? String.valueOf(lines).length()+1 : 0;
		int text = Math.max(1, cols-gutter);
		textWidth = text;
		gutterWidth = gutter;
		int so = Math.min(vi.opt.scrollOff, (height-1)/2);
		int curCol = dcol(vi.line(vi.row), vi.col);
		int[] pv = vi.preview();
		int focus = pv != null ? pv[0] : vi.row;
		if( focus < vi.top+(focus == vi.row ? so : 0) ) {
			vi.top = Math.max(0, focus-(focus == vi.row ? so : 0));
		}
		for(;;) {
			int used = 0;
			for(int r = vi.top; r <= Math.min(lines-1, focus+(focus == vi.row ? so : 0)); r++) {
				used += rowsOf(r);
			}
			if( used <= height || vi.top >= focus ) {
				break;
			}
			vi.top++;
		}
		vi.top = Math.max(0, Math.min(vi.top, lines-1));
		if( !vi.opt.wrap ) {
			if( curCol < left ) {
				left = curCol;
			} else if( curCol >= left+text ) {
				left = curCol-text+1;
			}
		} else {
			left = 0;
		}
		screen.clear();
		rowY.clear();
		int y = 0;
		int r = vi.top;
		for(; y < height && r < lines; r++) {
			rowY.put(r, y);
			if( numbers ) {
				String n;
				boolean cur = r == vi.row;
				if( vi.opt.relativeNumber ) {
					n = cur ? (vi.opt.number ? String.valueOf(r+1) : "0") : String.valueOf(Math.abs(r-vi.row));
				} else {
					n = String.valueOf(r+1);
				}
				put(screen, vi.opt.relativeNumber && vi.opt.number && cur ? 0 : Math.max(0, gutter-1-n.length()), y, n);
			}
			String s = expand(vi.line(r), vi.opt.tabStop, vi.opt.list);
			if( vi.opt.wrap ) {
				int n = rowsOf(r);
				for(int i = 0; i < n && y+i < height; i++) {
					int from = i*text;
					if( from < s.length() ) {
						put(screen, gutter, y+i, s.substring(from, Math.min(s.length(), from+text)));
					}
				}
				y += n;
			} else {
				if( s.length() > left ) {
					put(screen, gutter, y, s.substring(left, Math.min(s.length(), left+text)));
				}
				y++;
			}
		}
		for(; y < height; y++) {
			put(screen, 0, y, "~");
		}
		highlight(screen, height);
		String bottom;
		int cursorX;
		int cursorY;
		int[] at = cell(vi.row, curCol, height);
		if( vi.cmdline != null ) {
			bottom = vi.cmdline;
			cursorX = Math.min(cols-1, bottom.length());
			cursorY = rows-1;
		} else {
			String left1 = vi.message().isEmpty() ? vi.mode().label : vi.message();
			if( vi.recording() != 0 ) {
				left1 = (left1.isEmpty() ? "" : left1+"  ")+"recording @"+(char)vi.recording();
			}
			String right = (vi.row+1)+","+(vi.displayCol(vi.line(vi.row), vi.col)+1)+(lines > 1 ? "  "+(100*(vi.row+1)/lines)+"%" : "");
			StringBuilder sb = new StringBuilder(left1);
			if( cols-right.length()-1 > left1.length() ) {
				while( sb.length() < cols-right.length()-1 ) {
					sb.append(' ');
				}
				sb.append(right);
			}
			bottom = sb.toString();
			cursorX = at == null ? 0 : at[0];
			cursorY = at == null ? 0 : at[1];
		}
		put(screen, 0, rows-1, bottom.length() > cols ? bottom.substring(0, cols) : bottom);
		cursor = new int[] {Math.max(0, Math.min(cols-1, cursorX)), Math.max(0, cursorY)};
		screen.cursor(cursor[0], cursor[1]);
	}

	private static void put(Screen screen, int x, int y, String text) {
		screen.text(x, y, text, Style.NORMAL, screen.width());
	}

	private void reverse(Screen screen, int r, int from, int to, int height, boolean underline) {
		for(int v = from; v < to; v++) {
			int[] p = cell(r, v, height);
			if( p != null ) {
				Style st = screen.styleAt(p[0], p[1]);
				screen.set(p[0], p[1], screen.charAt(p[0], p[1]), underline ? st.underline() : st.reverse());
			}
		}
	}

	/** the selected text is drawn in reverse, the matches of a search underlined, and a search being typed in reverse */
	private void highlight(Screen screen, int height) {
		int first = vi.top;
		int lastShown = vi.top;
		for(Integer r : rowY.keySet()) {
			lastShown = Math.max(lastShown, r);
		}
		for(int r = first; r <= lastShown; r++) {
			String line = vi.line(r);
			for(int[] m : vi.hlMatches(r)) {
				reverse(screen, r, dcol(line, m[0]), dcol(line, m[1]), height, true);
			}
		}
		int[] pv = vi.preview();
		if( pv != null && rowY.containsKey(pv[0]) ) {
			String line = vi.line(pv[0]);
			reverse(screen, pv[0], dcol(line, pv[1]), dcol(line, pv[1]+pv[2]), height, false);
		}
		int[] rect = vi.blockRect();
		if( rect != null ) {
			for(int r = Math.max(rect[0], first); r <= Math.min(rect[1], lastShown); r++) {
				String line = vi.line(r);
				int to = rect[3] == Integer.MAX_VALUE ? dcol(line, line.length())+1 : rect[3]+1;
				reverse(screen, r, rect[2], to, height, false);
			}
			return;
		}
		int[] sel = vi.selection();
		if( sel == null ) {
			return;
		}
		for(int r = Math.max(sel[0], first); r <= Math.min(sel[2], lastShown); r++) {
			String line = vi.line(r);
			int from = r == sel[0] ? dcol(line, sel[1]) : 0;
			int to = r == sel[2] && sel[3] != Integer.MAX_VALUE ? dcol(line, Math.min(line.length(), sel[3]+1)) : dcol(line, line.length())+1;
			if( to <= from ) {
				to = from+1;
			}
			reverse(screen, r, from, to, height, false);
		}
	}
}
