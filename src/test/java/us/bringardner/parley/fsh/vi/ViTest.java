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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.fsh.scribe.Stored;

/**
 * Drives the vi engine with keys, the way a person would, and checks the text.
 * Each case is: the text, the keys, the text after.
 * 
 * @author Tony Bringardner
 */
public class ViTest {

	@TempDir
	File dir;

	private Vi open(String content) throws IOException {
		File f = new File(dir, "a.txt");
		Files.write(f.toPath(), content.getBytes(StandardCharsets.UTF_8));
		return new Vi(Stored.read(FileSource.of(f)));
	}

	private String read(String name) throws IOException {
		return new String(Files.readAllBytes(new File(dir, name).toPath()), StandardCharsets.UTF_8);
	}

	/** the text after the keys */
	private String ed(String in, String keys) throws IOException {
		Vi vi = open(in+"\n");
		vi.feed(keys);
		return vi.text();
	}

	private void check(String[][] cases) throws IOException {
		for(String[] c : cases) {
			assertEquals(c[2], ed(c[0], c[1]), "keys "+c[1]+" on "+c[0].replace("\n", "|"));
		}
	}

	@Test
	public void keysAreParsed() {
		int[] k = Keys.parse("dw<Esc><CR><C-r><Left>");
		assertEquals(6, k.length);
		assertEquals(Keys.ESC, k[2]);
		assertEquals(Keys.CR, k[3]);
		assertEquals(18, k[4]);
		assertEquals(Keys.LEFT, k[5]);
	}

	@Test
	public void deleting() throws IOException {
		check(new String[][] {
			{"hello", "x", "ello"},
			{"hello", "3x", "lo"},
			{"hello", "$x", "hell"},
			{"hello", "lX", "ello"},
			{"one two three", "dw", "two three"},
			{"one two three", "2dw", "three"},
			{"one two three", "wdw", "one three"},
			{"foo bar\nbaz", "wdw", "foo \nbaz"},
			{"one two", "wD", "one "},
			{"one two", "wd0", "two"},
			{"one two", "dl", "ne two"},
			{"a\nb\nc", "dd", "b\nc"},
			{"a\nb\nc", "2dd", "c"},
			{"a\nb\nc", "jdG", "a"},
			{"a\nb\nc", "Gdd", "a\nb"},
			{"a b c", "de", " c"},
			{"a b c", "wwdb", "a c"},
			{"a,b,c", "df,", "b,c"},
			{"a,b,c", "dt,", ",b,c"},
			{"foo.bar baz", "dW", "baz"},
		});
	}

	@Test
	public void puttingAndYanking() throws IOException {
		check(new String[][] {
			{"a\nb\nc", "ddp", "b\na\nc"},
			{"a\nb\nc", "jddp", "a\nc\nb"},
			{"a\nb\nc", "jddP", "a\nb\nc"},
			{"a\nb\nc", "yyjp", "a\nb\na\nc"},
			{"abc", "ylP", "aabc"},
			{"abc", "y2l$p", "abcab"},
			{"abc", "yl3P", "aaaabc"},
			{"a\nb\nc", "dddd\"1p", "c\nb"},
			{"a\nb", "\"ayyj\"Ayy\"ap", "a\nb\na\nb"},
		});
	}

	@Test
	public void changing() throws IOException {
		check(new String[][] {
			{"foo bar", "cwxx<Esc>", "xx bar"},
			{"foo bar", "wcwxx<Esc>", "foo xx"},
			{"foo bar", "ccx<Esc>", "x"},
			{"a\nb\nc", "jSx<Esc>", "a\nx\nc"},
			{"foo bar", "wCx<Esc>", "foo x"},
			{"bar", "sx<Esc>", "xar"},
			{"a   b", "lcw-<Esc>", "a-b"},
			{"one two three", "wciwX<Esc>", "one X three"},
			{"abc", "rx", "xbc"},
			{"abc", "2rx", "xxc"},
			{"abc", "2~", "ABc"},
		});
	}

	@Test
	public void inserting() throws IOException {
		check(new String[][] {
			{"ab", "ix<Esc>", "xab"},
			{"ab", "ax<Esc>", "axb"},
			{"  ab", "Ix<Esc>", "  xab"},
			{"ab", "Ax<Esc>", "abx"},
			{"ab", "3ix<Esc>", "xxxab"},
			{"a\nb", "ox<Esc>", "a\nx\nb"},
			{"a\nb", "Ox<Esc>", "x\na\nb"},
			{"a\nb", "3ox<Esc>", "a\nx\nx\nx\nb"},
			{"", "iabc<BS><Esc>", "ab"},
			{"", "iabc<C-u><Esc>", ""},
			{"a", "A<CR><BS>b<Esc>", "ab"},
			{"abc", "Rxy<Esc>", "xyc"},
			{"abc", "Rxy<BS><Esc>", "xbc"},
		});
	}

	@Test
	public void indenting() throws IOException {
		check(new String[][] {
			{"  a", ":set ai<CR>ob<Esc>", "  a\n  b"},
			{"", ":set et ts=4<CR>i<Tab>x<Esc>", "    x"},
			{"a", ">>", "\ta"},
			{"\ta", "<<", "a"},
			{"a", ":set sw=4 et<CR>>>", "    a"},
			{"a\nb\nc", ">j", "\ta\n\tb\nc"},
			{"a\nb\nc", "2>>", "\ta\n\tb\nc"},
		});
	}

	@Test
	public void dotUndoRedo() throws IOException {
		check(new String[][] {
			{"a b c d", "dw..", "d"},
			{"a b c d", "cwX<Esc>w.", "X X c d"},
			{"a\nb", "A!<Esc>j.", "a!\nb!"},
			{"", "ix<Esc>3.", "xxxx"},
			{"a\nb\nc", "dd.", "c"},
			{"abc", "xxu", "bc"},
			{"abc", "xxuu", "abc"},
			{"abc", "xxuu<C-r><C-r>", "c"},
			{"abc", "ihello<Esc>u", "abc"},
			{"a\nb\nc", "ddu", "a\nb\nc"},
			{"abc", "xxx3u", "abc"},
		});
	}

	@Test
	public void undoPutsTheCursorWhereTheChangeWas() throws IOException {
		Vi vi = open("one\ntwo\nthree\n");
		vi.feed("jddu");
		assertEquals(1, vi.row());
		assertEquals("one\ntwo\nthree", vi.text());
	}

	@Test
	public void textObjects() throws IOException {
		check(new String[][] {
			{"one two three", "wdiw", "one  three"},
			{"one two three", "wdaw", "one three"},
			{"say \"hello\" now", "fhdi\"", "say \"\" now"},
			{"say \"hello\" now", "fhda\"", "say now"},
			{"say \"hello\" now", "fhci\"x<Esc>", "say \"x\" now"},
			{"f(a, b)", "fadi(", "f()"},
			{"f(a, b)", "fada(", "f"},
			{"{\n  a\n  b\n}", "jdi{", "{\n}"},
			{"[1, 2]", "ldi[", "[]"},
			{"a\nb\n\nc", "dip", "\nc"},
			{"a\nb\n\nc", "dap", "c"},
		});
	}

	@Test
	public void motions() throws IOException {
		check(new String[][] {
			{"x(a(b)c)y", "f(d%", "xy"},
			{"a\nb\n\nc", "d}", "\nc"},
			{"abcdef", "3ld0", "def"},
			{"a\nb\nc\nd", "jjdG", "a\nb"},
		});
		Vi vi = open("a\nb\nc\nd\n");
		vi.feed("G");
		assertEquals(3, vi.row());
		vi.feed("gg");
		assertEquals(0, vi.row());
		vi.feed("3G");
		assertEquals(2, vi.row());
		vi.feed(":$<CR>");
		assertEquals(3, vi.row());
		vi.feed(":2<CR>");
		assertEquals(1, vi.row());
	}

	@Test
	public void marksFollowTheirLines() throws IOException {
		Vi vi = open("a\nb\nc\n");
		vi.feed("jjmaggOnew<Esc>");
		vi.feed("'ax");
		assertEquals("new\na\nb\n", vi.text());
	}

	@Test
	public void searching() throws IOException {
		Vi vi = open("one\ntwo foo\nthree foo\n");
		vi.feed("/foo<CR>");
		assertEquals(1, vi.row());
		assertEquals(4, vi.col());
		vi.feed("n");
		assertEquals(2, vi.row());
		vi.feed("n");
		assertEquals(1, vi.row());
		vi.feed("N");
		assertEquals(2, vi.row());
		vi.feed("gg?foo<CR>");
		assertEquals(2, vi.row());
		vi.feed("/zzz<CR>");
		assertTrue(vi.message().startsWith("E486"), vi.message());
	}

	@Test
	public void deleteWithASearch() throws IOException {
		check(new String[][] {
			{"a b foo bar", "d/foo<CR>", "foo bar"},
		});
	}

	@Test
	public void visual() throws IOException {
		check(new String[][] {
			{"abcdef", "lvlld", "aef"},
			{"abcdef", "lvll<Esc>", "abcdef"},
			{"abcdef", "vlU", "ABcdef"},
			{"a\nb\nc", "Vjd", "c"},
			{"a\nb\nc", "Vj>", "\ta\n\tb\nc"},
			{"one two three", "wviwd", "one  three"},
			{"a\nb\nc", "VjjJ", "a b c"},
			{"a b", "yiwwviwp", "a a"},
		});
	}

	@Test
	public void dotRepeatsAChangeOnASelection() throws IOException {
		check(new String[][] {
			{"abcdefgh", "vld.", "efgh"},
			{"abcdefgh", "vlUll.", "ABCDefgh"},
			{"a\nb\nc\nd", "Vjd.", ""},
			{"a\nb\nc\nd\ne", "Vd.", "c\nd\ne"},
			{"a\nb\nc\nd", "Vj>j.", "\ta\n\t\tb\n\tc\nd"},
			{"one two three four", "wviwcX<Esc>w.", "one X Xee four"},
			{"abcdef", "vlrxll.", "xxxxef"},
			{"abc\nabc\nabc\nabc", "vjd.", "bc\nabc"},
		});
	}

	@Test
	public void visualBlock() throws IOException {
		String t = "abcd\nefgh\nijkl";
		check(new String[][] {
			{t, "l<C-v>jld", "ad\neh\nijkl"},
			{t, "l<C-v>jlx", "ad\neh\nijkl"},
			{t, "<C-v>jj$d", "\n\n"},
			{t, "l<C-v>jjlD", "a\ne\ni"},
			{t, "l<C-v>jlyP", "abcbcd\nefgfgh\nijkl"},
			{t, "l<C-v>jly$p", "abcdbc\nefghfg\nijkl"},
			{t, "l<C-v>jjI-<Esc>", "a-bcd\ne-fgh\ni-jkl"},
			{t, "l<C-v>jjA-<Esc>", "ab-cd\nef-gh\nij-kl"},
			{t, "<C-v>jj$A;<Esc>", "abcd;\nefgh;\nijkl;"},
			{t, "l<C-v>jlcX<Esc>", "aXd\neXh\nijkl"},
			{t, "l<C-v>jlrx", "axxd\nexxh\nijkl"},
			{t, "l<C-v>jlU", "aBCd\neFGh\nijkl"},
			{t, "l<C-v>jlOd", "ad\neh\nijkl"},
			{"abc\nx\nabc", "l<C-v>jjA!<Esc>", "ab!c\nx !\nab!c"},
			{"abc\nx\nabc", "l<C-v>jjI!<Esc>", "a!bc\nx\na!bc"},
			{"abcd\nxy\nabcd", "l<C-v>jjlx", "ad\nx\nad"},
			{"a\nb\nc", "<C-v>jj>", "\ta\n\tb\n\tc"},
			{t, "l<C-v>jlyGo<Esc>p", "abcd\nefgh\nijkl\nbc\nfg"},
			{t, "l<C-v>jld.", "a\ne\nijkl"},
			{"abcdef\nghijkl\nmnopqr\nstuvwx", "<C-v>jlx.", "ef\nkl\nmnopqr\nstuvwx"},
			{"\tab\n\tcd", "<C-v>jlx", "b\nd"},
		});
	}

	@Test
	public void theJumpList() throws IOException {
		Vi vi = open("a\nb\nc\nd\n");
		vi.feed("3GG<C-o>");
		assertEquals(2, vi.row());
		vi.feed("<C-o>");
		assertEquals(0, vi.row());
		vi.feed("<Tab>");
		assertEquals(2, vi.row());
		vi.feed("<Tab>");
		assertEquals(3, vi.row());
		vi.feed("''");
		assertEquals(2, vi.row());
	}

	@Test
	public void theChangeMarksAndList() throws IOException {
		Vi vi = open("a\nb\nc\n");
		vi.feed("jxgg'.");
		assertEquals(1, vi.row());
		vi = open("a\nb\nc\n");
		vi.feed("ix<Esc>Gix<Esc>gg");
		vi.feed("g;");
		assertEquals(2, vi.row());
		vi.feed("g;");
		assertEquals(0, vi.row());
		vi.feed("g,");
		assertEquals(2, vi.row());
		check(new String[][] {
			{"abc", "A1<Esc>0gi2<Esc>", "abc12"},
			{"abcdef", "vl<Esc>gvd", "cdef"},
			{"a\nb\nc", "jmAggd'A", "c"},
			{"abc\ndef", "jxgg`]x", "abc\nf"},
		});
	}

	@Test
	public void theViewMoves() throws IOException {
		StringBuilder sb = new StringBuilder();
		for(int i = 0; i < 100; i++) {
			sb.append("line").append(i).append('\n');
		}
		Vi vi = open(sb.toString());
		vi.feed("50Gzt");
		assertEquals(49, vi.top);
		vi.feed("zb");
		assertEquals(49-23, vi.top);
		vi.feed("zz");
		assertEquals(49-11, vi.top);
		vi.feed("20z<CR>");
		assertEquals(19, vi.row());
		assertEquals(19, vi.top);
		vi.feed("zq");
		assertTrue(vi.message().startsWith("zq"), vi.message());
	}

	@Test
	public void gaSaysTheCharacter() throws IOException {
		Vi vi = open("a\n");
		vi.feed("ga");
		assertEquals("<a>  97,  Hex 61,  Oct 141", vi.message());
	}

	@Test
	public void patternsFromVim() throws IOException {
		check(new String[][] {
			{"aaaa", ":s/a\\{2,3}/X/<CR>", "Xa"},
			{"aaa", ":s/a\\{-1,}/X/<CR>", "Xaa"},
			{"aaaa", ":s/a\\{2}/X/<CR>", "Xaa"},
			{"abab c", ":s/\\v(a|b)+/X/<CR>", "X c"},
			{"a1 b22", ":s/\\v\\d{2}/N/<CR>", "a1 bN"},
			{"foobar", ":s/foo\\zsbar/X/<CR>", "fooX"},
			{"  abc", ":s/^\\s*\\zs\\w/X/<CR>", "  Xbc"},
			{"foobar", ":s/foo\\zebar/X/<CR>", "Xbar"},
			{"ab", ":s/\\(a\\)\\zs\\(b\\)/[\\2]/<CR>", "a[b]"},
			{"foobar foobaz", ":s/foo\\(bar\\)\\@=/X/<CR>", "Xbar foobaz"},
			{"foobar foobaz", ":s/foo\\(bar\\)\\@!/X/<CR>", "foobar Xbaz"},
			{"foobar", ":s/\\(foo\\)\\@<=bar/X/<CR>", "fooX"},
			{"abab", ":s/\\%(a\\|b\\)\\+/X/<CR>", "X"},
			{"Foo foo", ":s/\\cFOO/X/g<CR>", "X X"},
			{"Foo foo", ":set ic<CR>:s/\\Cfoo/X/g<CR>", "Foo X"},
		});
		Vi vi = open("one\nfoo\n");
		vi.feed("/\\cFOO<CR>");
		assertEquals(1, vi.row());
	}

	@Test
	public void insertOptions() throws IOException {
		check(new String[][] {
			{"", ":set tw=10<CR>iaaaa bbbb cccc<Esc>", "aaaa bbbb\ncccc"},
			{"", ":set tw=10<CR>iaaaaaaaaaaaaaaa bb<Esc>", "aaaaaaaaaaaaaaa\nbb"},
			{"  x", ":set tw=10 ai<CR>A aaaa bbbb<Esc>", "  x aaaa\n  bbbb"},
			{"if (x) {", ":set ai si sw=4 et<CR>oy<Esc>", "if (x) {\n    y"},
			{"{", ":set ai si sw=4 et<CR>A<CR>y<CR>}<Esc>", "{\n    y\n}"},
			{"{", ":set ai sw=4 et<CR>A<CR>y<CR>}<Esc>", "{\ny\n}"},
		});
	}

	@Test
	public void searchDrawing() throws IOException {
		Vi vi = open("foo\nbar\n");
		vi.feed(":set hls<CR>/o<CR>");
		assertEquals(2, vi.hlMatches(0).size());
		assertEquals(1, vi.hlMatches(0).get(0)[0]);
		assertEquals(0, vi.hlMatches(1).size());
		vi.feed(":noh<CR>");
		assertEquals(0, vi.hlMatches(0).size());
		vi.feed("n");
		assertEquals(2, vi.hlMatches(0).size());
		vi.feed(":set nohls<CR>");
		assertEquals(0, vi.hlMatches(0).size());
	}

	@Test
	public void incsearchShowsWhereItWouldGo() throws IOException {
		Vi vi = open("one\ntwo foo\n");
		vi.feed(":set is<CR>");
		int[][] seen = new int[1][];
		int[] keys = Keys.parse("/fo");
		int[] at = {0};
		try {
			vi.run(()->{
				if( at[0] < keys.length ) {
					return keys[at[0]++];
				}
				seen[0] = vi.preview();
				return -1;
			});
		} finally {
			assertEquals(null, vi.preview());
		}
		assertEquals(1, seen[0][0]);
		assertEquals(4, seen[0][1]);
		assertEquals(2, seen[0][2]);
		assertEquals(0, vi.row());
	}

	@Test
	public void numericOptions() throws IOException {
		Vi vi = open("a\n");
		vi.feed(":set so=3 tw=40 rnu list nowrap is si<CR>");
		assertEquals(3, vi.options().scrollOff);
		assertEquals(40, vi.options().textWidth);
		assertTrue(vi.options().relativeNumber);
		assertTrue(vi.options().list);
		assertFalse(vi.options().wrap);
		assertTrue(vi.options().incSearch);
		assertTrue(vi.options().smartIndent);
		vi.feed(":set tw=x<CR>");
		assertTrue(vi.message().startsWith("E521"), vi.message());
	}

	@Test
	public void insertModeKeys() throws IOException {
		check(new String[][] {
			{"", "ihello<Esc>o<C-a><Esc>", "hello\nhello"},
			{"", "ihi<Esc>o<C-@>", "hi\nhi"},
			{"abc", "o<C-y><C-y><Esc>", "abc\nab"},
			{"a\nxyz", "A<C-e><Esc>", "ay\nxyz"},
			{"abc", "A<C-o>0X<Esc>", "Xabc"},
			{"abc", "i<C-o>$X<Esc>", "abcX"},
			{"abc", "i<C-o>xZ<Esc>", "Zbc"},
			{"foobar", "ofoo<C-n><Esc>", "foobar\nfoobar"},
			{"foobar\nfoobaz", "Gofoo<C-n><C-n><Esc>", "foobar\nfoobaz\nfoobaz"},
			{"foobar", "ofoo<C-n><C-n><Esc>", "foobar\nfoo"},
			{"alpha\nalps", "Goal<C-p><Esc>", "alpha\nalps\nalps"},
			{"alpha\nalps", "Goal<C-p><C-p><Esc>", "alpha\nalps\nalpha"},
		});
	}

	@Test
	public void formattingAndIndenting() throws IOException {
		check(new String[][] {
			{"aaa bbb ccc ddd", ":set tw=7<CR>gqq", "aaa bbb\nccc ddd"},
			{"a b\nc d\n\ne", "gqip", "a b c d\n\ne"},
			{"aaa bbb ccc ddd\nx", ":set tw=7<CR>wgwwx", "aaa bb\nccc ddd\nx"},
			{"  aaa bbb ccc", ":set tw=9<CR>gqq", "  aaa bbb\n  ccc"},
			{"{\na\n  b\n}", ":set sw=2 et<CR>=G", "{\n  a\n  b\n}"},
			{"abc", "g??", "nop"},
			{"abc def", ":set top<CR>~w", "ABC def"},
		});
	}

	@Test
	public void shellCommands() throws IOException {
		Assumptions.assumeFalse(System.getProperty("os.name", "").toLowerCase().startsWith("windows"));
		check(new String[][] {
			{"abc", "!!tr a-z A-Z<CR>", "ABC"},
			{"c\nb\na", ":%!sort<CR>", "a\nb\nc"},
			{"c\nb\na", "!Gsort<CR>", "a\nb\nc"},
			{"a\nb", ":r !echo hi<CR>", "a\nhi\nb"},
			{"b\na\nz", "Vj:!sort<CR>", "a\nb\nz"},
			{"b\na\nz", ":1,2!sort<CR>u", "b\na\nz"},
		});
		Vi vi = open("a\n");
		vi.feed(":!echo out<CR>");
		assertEquals("out", vi.message());
		vi.feed(":w !cat<CR>");
		assertEquals("a", vi.message());
		vi.feed(":!exit 3<CR>");
		assertTrue(vi.message().contains("shell returned 3"), vi.message());
	}

	@Test
	public void theColonAndSlashRegisters() throws IOException {
		check(new String[][] {
			{"foo", "/foo<CR>\"/p", "ffoooo"},
			{"a", ":s/a/b/<CR>o<C-r>:<Esc>", "b\ns/a/b/"},
		});
	}

	@Test
	public void dotInMacrosAndNormal() throws IOException {
		check(new String[][] {
			{"abcd", "qaxq@a.", "d"},
			{"abcd", ":normal x<CR>.", "cd"},
			{"a\nb\nc", ":g/./normal A!<CR>", "a!\nb!\nc!"},
		});
	}

	@Test
	public void joiningAndCase() throws IOException {
		check(new String[][] {
			{"a\nb", "J", "a b"},
			{"a\n   b", "J", "a b"},
			{"a\nb\nc", "3J", "a b c"},
			{"a\nb", "gJ", "ab"},
			{"a\n)", "J", "a)"},
			{"abc def", "gUiw", "ABC def"},
			{"abc", "gUU", "ABC"},
			{"abc", "g~~", "ABC"},
			{"ABC", "guu", "abc"},
			{"x 5 y", "<C-a>", "x 6 y"},
			{"x 5 y", "10<C-a>", "x 15 y"},
			{"x 0 y", "<C-x>", "x -1 y"},
		});
	}

	@Test
	public void macros() throws IOException {
		check(new String[][] {
			{"a\nb\nc", "qaA!<Esc>jq@a@@", "a!\nb!\nc!"},
			{"a\nb\nc", "qaA!<Esc>jq2@a", "a!\nb!\nc!"},
		});
	}

	@Test
	public void substituting() throws IOException {
		check(new String[][] {
			{"a a a", ":s/a/b/<CR>", "b a a"},
			{"a a a", ":s/a/b/g<CR>", "b b b"},
			{"a\na", ":%s/a/b/<CR>", "b\nb"},
			{"a\na", ":s/a/b/<CR>", "b\na"},
			{"ab", ":s/\\(a\\)\\(b\\)/\\2\\1/<CR>", "ba"},
			{"a", ":s/a/(&)/<CR>", "(a)"},
			{"a b", ":s# #-#<CR>", "a-b"},
			{"a b", ":s/ /\\r/<CR>", "a\nb"},
			{"hello world", ":s/\\<./\\u&/g<CR>", "Hello World"},
			{"hello", ":s/.*/\\U&/<CR>", "HELLO"},
			{"a\na", ":s/a/b/<CR>j&", "b\nb"},
			{"a a a", ":s/a/b/gc<CR>yny", "b a b"},
			{"a a a", ":s/a/b/gc<CR>a", "b b b"},
			{"a a a", ":s/a/b/gc<CR>yq", "b a a"},
		});
		Vi vi = open("a\n");
		vi.feed(":s/x/y/<CR>");
		assertTrue(vi.message().startsWith("E486"), vi.message());
	}

	@Test
	public void globalCommands() throws IOException {
		check(new String[][] {
			{"a\nb\na", ":g/a/d<CR>", "b"},
			{"a\nb\na", ":v/a/d<CR>", "a\na"},
			{"a\nb\nc", ":g/^/m0<CR>", "c\nb\na"},
			{"1\n2", ":g/./s/^/x/<CR>", "x1\nx2"},
			{"a\nb\na", ":g/a/normal A!<CR>", "a!\nb\na!"},
			{"a\nb", ":g/./t.<CR>", "a\na\nb\nb"},
			{"a\nb\na", ":g/a/d<CR>u", "a\nb\na"},
		});
	}

	@Test
	public void exLineCommands() throws IOException {
		check(new String[][] {
			{"a\nb\nc", ":1,2d<CR>", "c"},
			{"a\nb\nc", ":2d<CR>", "a\nc"},
			{"a\nb\nc", ":1y<CR>:$pu<CR>", "a\nb\nc\na"},
			{"a\nb", ":1t.<CR>", "a\na\nb"},
			{"a\nb", ":1m$<CR>", "b\na"},
			{"a\nb\nc", ":2m3<CR>", "a\nc\nb"},
			{"a\nb", ":j<CR>", "a b"},
			{"a\nb", ":j!<CR>", "ab"},
			{"a\nb", ":%><CR>", "\ta\n\tb"},
			{"a\nb", ":%norm A;<CR>", "a;\nb;"},
			{"c\na\nb", ":sort<CR>", "a\nb\nc"},
			{"c\na\nb", ":sort!<CR>", "c\nb\na"},
			{"10\n2", ":sort n<CR>", "2\n10"},
			{"b\na\nb", ":sort u<CR>", "a\nb"},
			{"a\nb\nc", ":1ka<CR>:2kb<CR>:'a,'bd<CR>", "c"},
			{"a\nb\nc\nd", ":/b/,/c/d<CR>", "a\nd"},
			{"a\nb\nc", ":.+1d<CR>", "a\nc"},
		});
	}

	@Test
	public void optionsAndErrors() throws IOException {
		Vi vi = open("a\n");
		vi.feed(":set sw=3 ts=5<CR>");
		assertEquals(3, vi.options().shiftWidth);
		assertEquals(5, vi.options().tabStop);
		vi.feed(":set bogus<CR>");
		assertTrue(vi.message().startsWith("E518"), vi.message());
		vi.feed(":frobnicate<CR>");
		assertTrue(vi.message().startsWith("E492"), vi.message());
		vi.feed(":99d<CR>");
		assertTrue(vi.message().startsWith("E16"), vi.message());
	}

	@Test
	public void wqWritesAndQuits() throws IOException {
		Vi vi = open("one\n");
		vi.feed("xx:wq<CR>");
		assertEquals("e\n", read("a.txt"));
		assertTrue(vi.isDone());
		assertEquals(0, vi.status());
	}

	@Test
	public void qRefusesWithUnsavedChanges() throws IOException {
		Vi vi = open("one\n");
		vi.feed("x:q<CR>");
		assertFalse(vi.isDone());
		assertTrue(vi.message().startsWith("E37"), vi.message());
		vi.feed(":q!<CR>");
		assertTrue(vi.isDone());
		assertEquals("one\n", read("a.txt"));
	}

	@Test
	public void wWritesAndKeepsGoing() throws IOException {
		Vi vi = open("one\n");
		vi.feed("x:w<CR>");
		assertEquals("ne\n", read("a.txt"));
		assertFalse(vi.isDone());
		assertTrue(vi.isClean());
		vi.feed("xZZ");
		assertEquals("e\n", read("a.txt"));
		assertTrue(vi.isDone());
	}

	@Test
	public void aFileThatChangedIsNotOverwritten() throws IOException {
		Vi vi = open("one\n");
		Files.write(new File(dir, "a.txt").toPath(), "other text\n".getBytes(StandardCharsets.UTF_8));
		vi.feed("x:w<CR>");
		assertTrue(vi.message().startsWith("E13"), vi.message());
		assertEquals("other text\n", read("a.txt"));
		vi.feed(":w!<CR>");
		assertEquals("ne\n", read("a.txt"));
	}

	@Test
	public void writeToAnotherNameAndRead() throws IOException {
		Vi vi = open("one\ntwo\n");
		vi.feed(":w b.txt<CR>");
		assertEquals("one\ntwo\n", read("b.txt"));
		vi.feed(":2w! b.txt<CR>");
		assertEquals("two\n", read("b.txt"));
		assertEquals("one\ntwo\ntwo", ed("one\ntwo", ":r b.txt<CR>"));
	}

	@Test
	public void reloadDropsTheChanges() throws IOException {
		Vi vi = open("one\n");
		vi.feed("x:e<CR>");
		assertTrue(vi.message().startsWith("E37"), vi.message());
		vi.feed(":e!<CR>");
		assertEquals("one", vi.text());
		assertTrue(vi.isClean());
	}

	@Test
	public void aFileKeepsItsLineEndings() throws IOException {
		File f = new File(dir, "a.txt");
		Files.write(f.toPath(), "one\r\ntwo\r\n".getBytes(StandardCharsets.UTF_8));
		Vi vi = new Vi(Stored.read(FileSource.of(f)));
		vi.feed("x:wq<CR>");
		assertEquals("ne\r\ntwo\r\n", read("a.txt"));
	}
}
