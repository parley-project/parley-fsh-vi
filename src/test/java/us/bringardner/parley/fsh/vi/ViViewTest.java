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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.googlecode.lanterna.SGR;
import com.googlecode.lanterna.TerminalSize;
import com.googlecode.lanterna.screen.Screen;
import com.googlecode.lanterna.screen.TerminalScreen;
import com.googlecode.lanterna.terminal.virtual.DefaultVirtualTerminal;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.fsh.scribe.Stored;

/**
 * What {@link ViView} draws, on a terminal that is only in memory.
 * 
 * @author Tony Bringardner
 */
public class ViViewTest {

	@TempDir
	File dir;

	private interface Check {
		void run(DefaultVirtualTerminal term, ViView view, Vi vi) throws IOException;
	}

	private void draw(String text, int cols, int rows, String keys, Check check) throws IOException {
		File f = new File(dir, "a.txt");
		Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
		Vi vi = new Vi(Stored.read(FileSource.of(f)));
		vi.feed(keys);
		DefaultVirtualTerminal term = new DefaultVirtualTerminal(new TerminalSize(cols, rows));
		Screen screen = new TerminalScreen(term);
		try {
			screen.startScreen();
			ViView view = new ViView(screen, vi);
			view.draw();
			check.run(term, view, vi);
		} finally {
			screen.stopScreen();
		}
	}

	private static String row(DefaultVirtualTerminal term, int y, int cols) {
		StringBuilder sb = new StringBuilder();
		for(int x = 0; x < cols; x++) {
			sb.append(term.getCharacter(x, y).getCharacterString());
		}
		return sb.toString().replaceAll("\\s+$", "");
	}

	@Test
	public void aLongLineWrapsAndTheCursorFollows() throws IOException {
		draw("abcdefghijkl\nxy\n", 5, 6, "$", (t, v, vi) -> {
			assertEquals("abcde", row(t, 0, 5));
			assertEquals("fghij", row(t, 1, 5));
			assertEquals("kl", row(t, 2, 5));
			assertEquals("xy", row(t, 3, 5));
			assertEquals("~", row(t, 4, 5));
			assertEquals(1, t.getCursorPosition().getColumn());
			assertEquals(2, t.getCursorPosition().getRow());
		});
	}

	@Test
	public void noWrapScrollsSideways() throws IOException {
		draw("abcdefghijkl\n", 5, 3, ":set nowrap<CR>$", (t, v, vi) -> {
			assertEquals("hijkl", row(t, 0, 5));
			assertEquals(4, t.getCursorPosition().getColumn());
		});
	}

	@Test
	public void listShowsTabsAndLineEnds() throws IOException {
		draw("a\tb\n", 10, 3, ":set list<CR>", (t, v, vi) -> assertEquals("a^Ib$", row(t, 0, 10)));
	}

	@Test
	public void numbersAbsoluteAndRelative() throws IOException {
		draw("a\nb\nc\nd\n", 10, 6, ":set nu<CR>j", (t, v, vi) -> {
			assertEquals("1 a", row(t, 0, 10));
			assertEquals("2 b", row(t, 1, 10));
		});
		draw("a\nb\nc\nd\n", 10, 6, ":set rnu<CR>j", (t, v, vi) -> {
			assertEquals("1 a", row(t, 0, 10));
			assertEquals("0 b", row(t, 1, 10));
			assertEquals("1 c", row(t, 2, 10));
			assertEquals("2 d", row(t, 3, 10));
		});
		draw("a\nb\nc\nd\n", 10, 6, ":set nu rnu<CR>j", (t, v, vi) -> {
			assertEquals("1 a", row(t, 0, 10));
			assertEquals("2 b", row(t, 1, 10));
			assertEquals("1 c", row(t, 2, 10));
		});
	}

	@Test
	public void scrolloffKeepsLinesAroundTheCursor() throws IOException {
		StringBuilder sb = new StringBuilder();
		for(int i = 0; i < 30; i++) {
			sb.append("l").append(i).append('\n');
		}
		draw(sb.toString(), 10, 11, ":set so=3<CR>10G", (t, v, vi) -> {
			// 10 lines on the screen: the cursor line (index 9) has 3 lines below it in view
			assertEquals(3, vi.top);
			assertEquals("l3", row(t, 0, 10));
		});
		draw(sb.toString(), 10, 11, "10G", (t, v, vi) -> assertEquals(0, vi.top));
	}

	@Test
	public void searchMatchesAreUnderlined() throws IOException {
		draw("foo\n", 10, 3, ":set hls<CR>/o<CR>", (t, v, vi) -> {
			assertTrue(t.getCharacter(1, 0).getModifiers().contains(SGR.UNDERLINE));
			assertTrue(t.getCharacter(2, 0).getModifiers().contains(SGR.UNDERLINE));
			assertTrue(!t.getCharacter(0, 0).getModifiers().contains(SGR.UNDERLINE));
		});
	}

	@Test
	public void aBlockIsHighlighted() throws IOException {
		draw("abcd\nefgh\n", 10, 4, "l<C-v>jl", (t, v, vi) -> {
			assertTrue(t.getCharacter(1, 1).getModifiers().contains(SGR.REVERSE));
			assertTrue(t.getCharacter(2, 0).getModifiers().contains(SGR.REVERSE));
			assertTrue(!t.getCharacter(0, 0).getModifiers().contains(SGR.REVERSE));
			assertTrue(!t.getCharacter(3, 0).getModifiers().contains(SGR.REVERSE));
		});
	}
}
