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

import com.googlecode.lanterna.SGR;
import com.googlecode.lanterna.TerminalPosition;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.TextCharacter;
import com.googlecode.lanterna.graphics.TextGraphics;
import com.googlecode.lanterna.input.KeyStroke;
import com.googlecode.lanterna.input.KeyType;
import com.googlecode.lanterna.screen.Screen;

/** Draws a {@link Vi} on a Lanterna screen and is where its keys come from. */
public class ViView implements Vi.Source {

	private final Screen screen;
	private final Vi vi;
	private int left;

	public ViView(Screen screen, Vi vi) {
		this.screen = screen;
		this.vi = vi;
	}

	/** Run the editor on this screen until it ends. */
	public void run() throws IOException {
		vi.run(this);
	}

	/** the key a Lanterna key is, or 0 for one vi has no use for */
	static int key(KeyStroke k) {
		switch( k.getKeyType() ) {
		case EOF:
			return -1;
		case Character: {
			char c = k.getCharacter();
			if( k.isCtrlDown() ) {
				return Character.toUpperCase(c) & 0x1f;
			}
			return k.isAltDown() ? 0 : c;
		}
		case Enter:
			return Keys.CR;
		case Backspace:
			return Keys.BS;
		case Tab:
			return Keys.TAB;
		case Escape:
			return Keys.ESC;
		case ArrowUp:
			return Keys.UP;
		case ArrowDown:
			return Keys.DOWN;
		case ArrowLeft:
			return Keys.LEFT;
		case ArrowRight:
			return Keys.RIGHT;
		case Home:
			return Keys.HOME;
		case End:
			return Keys.END;
		case PageUp:
			return Keys.PAGE_UP;
		case PageDown:
			return Keys.PAGE_DOWN;
		case Delete:
			return Keys.DELETE;
		default:
			return 0;
		}
	}

	@Override
	public int next() throws IOException {
		for(;;) {
			draw();
			KeyStroke ks = screen.readInput();
			if( ks == null ) {
				return -1;
			}
			int k = key(ks);
			if( k != 0 ) {
				return k;
			}
		}
	}

	/** the text of a line as it is drawn: a tab is blanks to the next tab stop, what can't be shown is ? */
	static String expand(String line, int tab) {
		StringBuilder sb = new StringBuilder(line.length()+8);
		for(int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if( c == '\t' ) {
				do {
					sb.append(' ');
				} while( sb.length()%tab != 0 );
			} else if( c < ' ' || c == 0x7f || Character.isSurrogate(c) ) {
				sb.append('?');
			} else {
				sb.append(c);
			}
		}
		return sb.toString();
	}

	private void draw() throws IOException {
		screen.doResizeIfNecessary();
		TerminalSize size = screen.getTerminalSize();
		int cols = size.getColumns();
		int rows = size.getRows();
		int height = Math.max(1, rows-1);
		vi.height = height;
		int lines = vi.lines();
		int gutter = vi.opt.number ? String.valueOf(lines).length()+1 : 0;
		int text = Math.max(1, cols-gutter);
		if( vi.row < vi.top ) {
			vi.top = vi.row;
		} else if( vi.row >= vi.top+height ) {
			vi.top = vi.row-height+1;
		}
		vi.top = Math.max(0, Math.min(vi.top, lines-1));
		int tab = vi.opt.tabStop;
		int curCol = vi.displayCol(vi.line(vi.row), vi.col);
		if( curCol < left ) {
			left = curCol;
		} else if( curCol >= left+text ) {
			left = curCol-text+1;
		}
		screen.clear();
		TextGraphics g = screen.newTextGraphics();
		for(int y = 0; y < height; y++) {
			int r = vi.top+y;
			if( r >= lines ) {
				g.putString(0, y, "~");
				continue;
			}
			if( gutter > 0 ) {
				String n = String.valueOf(r+1);
				g.putString(Math.max(0, gutter-1-n.length()), y, n);
			}
			String s = expand(vi.line(r), tab);
			if( s.length() > left ) {
				g.putString(gutter, y, s.substring(left, Math.min(s.length(), left+text)));
			}
		}
		highlight(gutter, text, height);
		String bottom;
		int cursorX;
		int cursorY;
		if( vi.cmdline != null ) {
			bottom = vi.cmdline;
			cursorX = Math.min(cols-1, bottom.length());
			cursorY = rows-1;
		} else {
			String left1 = vi.message().isEmpty() ? vi.mode().label : vi.message();
			if( vi.recording() != 0 ) {
				left1 = (left1.isEmpty() ? "" : left1+"  ")+"recording @"+(char)vi.recording();
			}
			String right = (vi.row+1)+","+(curCol+1)+(lines > 1 ? "  "+(100*(vi.row+1)/lines)+"%" : "");
			StringBuilder sb = new StringBuilder(left1);
			if( cols-right.length()-1 > left1.length() ) {
				while( sb.length() < cols-right.length()-1 ) {
					sb.append(' ');
				}
				sb.append(right);
			}
			bottom = sb.toString();
			cursorX = gutter+curCol-left;
			cursorY = vi.row-vi.top;
		}
		g.putString(0, rows-1, bottom.length() > cols ? bottom.substring(0, cols) : bottom);
		screen.setCursorPosition(new TerminalPosition(Math.max(0, Math.min(cols-1, cursorX)), Math.max(0, cursorY)));
		screen.refresh();
	}

	/** the selected text is drawn in reverse */
	private void highlight(int gutter, int text, int height) {
		int[] rect = vi.blockRect();
		if( rect != null ) {
			for(int y = 0; y < height; y++) {
				int r = vi.top+y;
				if( r >= vi.lines() || r < rect[0] || r > rect[1] ) {
					continue;
				}
				String line = vi.line(r);
				int to = rect[3] == Integer.MAX_VALUE ? vi.displayCol(line, line.length())+1 : rect[3]+1;
				for(int x = Math.max(rect[2], left); x < Math.min(to, left+text); x++) {
					TextCharacter c = screen.getBackCharacter(gutter+x-left, y);
					screen.setCharacter(gutter+x-left, y, c.withModifier(SGR.REVERSE));
				}
			}
			return;
		}
		int[] sel = vi.selection();
		if( sel == null ) {
			return;
		}
		int tab = vi.opt.tabStop;
		for(int y = 0; y < height; y++) {
			int r = vi.top+y;
			if( r >= vi.lines() || r < sel[0] || r > sel[2] ) {
				continue;
			}
			String line = vi.line(r);
			int from = r == sel[0] ? vi.displayCol(line, sel[1]) : 0;
			int to = r == sel[2] && sel[3] != Integer.MAX_VALUE ? vi.displayCol(line, Math.min(line.length(), sel[3]+1)) : vi.displayCol(line, line.length())+1;
			if( to <= from ) {
				to = from+1;
			}
			for(int x = Math.max(from, left); x < Math.min(to, left+text); x++) {
				TextCharacter c = screen.getBackCharacter(gutter+x-left, y);
				screen.setCharacter(gutter+x-left, y, c.withModifier(SGR.REVERSE));
			}
		}
	}
}
