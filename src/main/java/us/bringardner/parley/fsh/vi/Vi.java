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

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import us.bringardner.parley.fsh.scribe.Document;
import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.fsh.scribe.Stored;

/**
 * The vi editor without a screen: the text (a Scribe {@link Document}, which keeps it and its undo), the
 * cursor, the registers and marks, and what every key does. It reads its keys one at a time from a
 * {@link Source}, so a command that needs more keys (d, then a count, then a motion) just reads them. A
 * {@link ViView} draws it and is the source of the keys; the tests are the other.
 *
 * <p>What it does: normal, insert, replace and visual (character and line) modes; counts; the motions
 * h j k l w W b B e E ge gE 0 ^ $ | f F t T ; , % { } G gg H M L + - _ ' ` / ? n N * #; the operators
 * d c y &gt; &lt; g~ gu gU, doubled for lines, with the text objects iw aw iW aW i" a" i' a' i` a` i( a( i{ a{
 * i[ a[ i&lt; a&lt; ip ap; x X D C s S r R J gJ p P gp gP ~ o O i a I A gI u Ctrl-R . q @ m Ctrl-A Ctrl-X &amp; ZZ ZQ;
 * the registers "" "0 "1-"9 "- "a-"z and "A-"Z; and the ex commands of {@link Ex}.</p>
 */
public class Vi {

	/** where the keys come from; a negative number is the end (the terminal is gone) */
	public interface Source {
		int next() throws IOException;
	}

	public enum Mode {
		NORMAL("") , INSERT("-- INSERT --"), REPLACE("-- REPLACE --"), VISUAL("-- VISUAL --"), VISUAL_LINE("-- VISUAL LINE --"), VISUAL_BLOCK("-- VISUAL BLOCK --");

		final String label;

		Mode(String label) {
			this.label = label;
		}
	}

	/** the keys ran out in the middle of a command */
	static class EndOfKeys extends RuntimeException {
		private static final long serialVersionUID = 1L;

		EndOfKeys() {
			super(null, null, false, false);
		}
	}

	/** the keys of a :normal command ran out in the middle of a command */
	static class Abort extends RuntimeException {
		private static final long serialVersionUID = 1L;

		Abort() {
			super(null, null, false, false);
		}
	}

	/** a place in the text that goes where its line goes when lines are made or removed */
	static class Mark {
		int row;
		int col;
		boolean gone;

		Mark(int row, int col) {
			this.row = row;
			this.col = col;
		}
	}

	/** what a register holds: text with \n between lines, and whether it is whole lines */
	static class Reg {
		final String text;
		final boolean line;
		/** a rectangle of text: one piece to a line of text, each as wide as width when put */
		final boolean block;
		final int width;

		Reg(String text, boolean line) {
			this(text, line, false, 0);
		}

		Reg(String text, boolean line, boolean block, int width) {
			this.text = text;
			this.line = line;
			this.block = block;
			this.width = width;
		}
	}

	/** the settings :set changes */
	public static class Options {
		public boolean ignoreCase;
		public boolean smartCase;
		public boolean wrapScan = true;
		public boolean number;
		public boolean autoIndent;
		public boolean expandTab;
		public boolean hlSearch;
		/** lines longer than the screen go on in the next screen line */
		public boolean wrap = true;
		/** show tabs as ^I and the end of each line as $ */
		public boolean list;
		/** show where a / or ? search would go while it is being typed */
		public boolean incSearch;
		/** a new line after one that ends in { is indented more, and a } starts less (with autoindent) */
		public boolean smartIndent;
		public boolean relativeNumber;
		/** ~ is an operator that takes a motion */
		public boolean tildeOp;
		/** a line being typed is broken at a blank when it is wider than this (0: it is not) */
		public int textWidth;
		/** the lines to keep in view above and below the cursor */
		public int scrollOff;
		public int tabStop = 8;
		public int shiftWidth = 8;
	}

	/** a motion's end: where, and whether it takes whole lines or the character it lands on too */
	static class Mv {
		final int r;
		final int c;
		boolean line;
		boolean incl;

		Mv(int r, int c) {
			this.r = r;
			this.c = c;
		}

		Mv line() {
			line = true;
			return this;
		}

		Mv incl() {
			incl = true;
			return this;
		}
	}

	/** what an operator works on: from (r1,c1) up to but not into (r2,c2), or the whole lines r1 to r2 */
	static class Span {
		int r1;
		int c1;
		int r2;
		int c2;
		boolean line;
	}

	/** the last change, to do again with . */
	private static class Last {
		final int reg;
		final int count;
		final boolean hasCount;
		final List<Integer> keys;
		/** for a change made on a visual selection: its mode, null for a change made in normal mode */
		final Mode visual;
		/** the lines the selection went on beyond the first */
		final int lines;
		/** a selection on one line: the columns it went on beyond the first; on more lines: the last column in it */
		final int cols;

		Last(int reg, int count, boolean hasCount, List<Integer> keys) {
			this(reg, count, hasCount, keys, null, 0, 0);
		}

		Last(int reg, int count, boolean hasCount, List<Integer> keys, Mode visual, int lines, int cols) {
			this.reg = reg;
			this.count = count;
			this.hasCount = hasCount;
			this.keys = keys;
			this.visual = visual;
			this.lines = lines;
			this.cols = cols;
		}
	}

	private static final Mv DOUBLED = new Mv(-1, -1);

	final Options opt = new Options();
	final Block block = new Block(this);
	Stored stored;
	Document doc;
	/** the argument list (vi a b): the names as they were typed, the files they are, and which one is being edited */
	private List<String> argNames = new ArrayList<>();
	private List<FileSource> argFiles = new ArrayList<>();
	private int argIndex;
	/** the last file of the argument list has been edited: :q no longer says that more files are to be edited */
	private boolean sawLast = true;
	/** :q has said that more files are to be edited; the next one leaves */
	boolean quitWarned;
	private Resolver resolver;
	int row;
	int col;
	/** the column a vertical move goes back to; MAX_VALUE after $ */
	int want;
	Mode mode = Mode.NORMAL;
	/** what the status line says: what just happened */
	String msg = "";
	/** the line being typed after : / or ?, with its first character; null when none is */
	String cmdline;
	/** the first line of the screen and how many lines it holds, for H M L and Ctrl-F/B/D/U; the view sets them */
	int top;
	int height = 24;
	boolean quit;
	/** the text was left unsaved because the keys ended */
	private boolean ended;
	File recovery;

	private Source src;
	private ArrayDeque<Integer> replay = new ArrayDeque<>();
	private ArrayDeque<Integer> nested;
	private List<Integer> rec;
	private boolean replaying;
	private Last last;
	private List<Integer> macro;
	private int macroReg;
	private int lastMacro;
	private int modCount;
	private final Map<Character, Reg> regs = new HashMap<>();
	Reg unnamed = new Reg("", false);
	String lastInserted = "";
	final List<Mark> marks = new ArrayList<>();
	private final Map<Character, Mark> named = new HashMap<>();
	private Mark previous = new Mark(0, 0);
	/** where jumps came from, oldest first, and where Ctrl-O and Ctrl-I are in the list */
	private final List<Mark> jumps = new ArrayList<>();
	private int jumpIdx;
	/** where the text was changed, oldest first, and where g; and g, are in the list */
	private final List<Mark> changes = new ArrayList<>();
	private int changeIdx;
	/** the kind of the last visual selection, for gv */
	private Mode lastVisual;
	int anchorR;
	int anchorC;
	Pattern lastPattern;
	String lastPatternText = "";
	/** :nohlsearch: the matches are not drawn until the next search */
	boolean hlOff;
	private int[] preview;
	boolean lastForward = true;
	private int findKind;
	private char findChar;
	/** :s repeat */
	String lastSubPattern;
	String lastSubReplace;
	String lastSubFlags = "";
	final Ex ex = new Ex(this);

	/** what the names after :n are: a pattern names every file it matches */
	public interface Resolver {
		List<FileSource> resolve(String name) throws IOException;
	}

	public Vi(Stored stored) {
		this.stored = stored;
		this.doc = new Document(stored.text());
		argNames.add(stored.file().getName());
		argFiles.add(stored.file());
	}

	/**
	 * Make the argument list of vi a b: the files edit was given, in order, the first of which is the one
	 * this was made with. :n :N :prev :rew :last :args and :wn go through it.
	 *
	 * @param names the names as they were typed, for messages
	 */
	public void setArgs(List<String> names, List<FileSource> files) {
		if( files.isEmpty() || files.size() != names.size() ) {
			throw new IllegalArgumentException("a name for each file, and at least one");
		}
		argNames = new ArrayList<>(names);
		argFiles = new ArrayList<>(files);
		argIndex = 0;
		sawLast = files.size() == 1;
	}

	/** how :n gets the files for the names it is given; without it, :n can only go through the list vi started with */
	public void setResolver(Resolver resolver) {
		this.resolver = resolver;
	}

	/** the files that were not edited yet, when the last one was not reached: what :q warns of */
	int moreFiles() {
		return sawLast ? 0 : argFiles.size()-1-argIndex;
	}

	/** where the file being edited is in the argument list, and how long the list is */
	int argIndex() {
		return argIndex;
	}

	int argCount() {
		return argFiles.size();
	}

	/** :args, as vi shows it: the one being edited in brackets */
	String argsLine() {
		StringBuilder b = new StringBuilder();
		for(int i = 0; i < argNames.size(); i++) {
			if( i > 0 ) {
				b.append(' ');
			}
			b.append(i == argIndex ? "["+argNames.get(i)+"]" : argNames.get(i));
		}
		return b.toString();
	}

	/**
	 * :n :N :rew :last: edit file number idx of the argument list.
	 * @param force drop what was changed in this one
	 * @return true if it is the one being edited now
	 */
	boolean gotoArg(int idx, boolean force) {
		if( idx >= argFiles.size() ) {
			error("E165: Cannot go beyond last file");
			return false;
		}
		if( idx < 0 ) {
			error("E164: Cannot go before first file");
			return false;
		}
		if( !force && !doc.isClean() ) {
			error("E37: No write since last change (add ! to override)");
			return false;
		}
		if( !open(argFiles.get(idx)) ) {
			return false;
		}
		argIndex = idx;
		if( idx == argFiles.size()-1 ) {
			sawLast = true;
		}
		msg = "\""+stored.file().getName()+"\" "+lines()+(lines() == 1 ? " line" : " lines");
		return true;
	}

	/** :n names: a new argument list, and the first of it to edit */
	boolean newArgs(String names, boolean force) {
		if( resolver == null ) {
			error("E471: Files can't be named here");
			return false;
		}
		if( !force && !doc.isClean() ) {
			error("E37: No write since last change (add ! to override)");
			return false;
		}
		List<String> n = new ArrayList<>();
		List<FileSource> f = new ArrayList<>();
		try {
			for(String name : names.trim().split("\\s+")) {
				List<FileSource> found = resolver.resolve(name);
				for(FileSource one : found) {
					n.add(found.size() == 1 ? name : one.getName());
					f.add(one);
				}
			}
		} catch( IOException e ) {
			error("E480: "+e.getMessage());
			return false;
		}
		if( f.isEmpty() ) {
			error("E480: No match: "+names.trim());
			return false;
		}
		List<String> oldNames = argNames;
		List<FileSource> oldFiles = argFiles;
		int oldIndex = argIndex;
		boolean oldSaw = sawLast;
		argNames = n;
		argFiles = f;
		argIndex = 0;
		sawLast = f.size() == 1;
		if( !gotoArg(0, true) ) {
			argNames = oldNames;
			argFiles = oldFiles;
			argIndex = oldIndex;
			sawLast = oldSaw;
			return false;
		}
		return true;
	}

	/** Do the lines of a script file as ex commands (a startup file); the first error, with its line, is left as the message. */
	public String source(String text) throws IOException {
		String err = ex.script(text);
		msg = err == null ? "" : err;
		return err;
	}

	/** Do the startup file: the file the environment variable VIRC names, or .virc in the home directory; nothing if there is none. */
	public String startup() throws IOException {
		String name = System.getenv("VIRC");
		java.io.File f = name != null && !name.isEmpty() ? new java.io.File(name) : new java.io.File(System.getProperty("user.home"), ".virc");
		return startup(f);
	}

	/** Do a startup file; nothing if there is no such file. */
	public String startup(java.io.File f) throws IOException {
		if( !f.isFile() ) {
			return null;
		}
		return source(new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8));
	}

	// ------------------------------------------------------------------ running

	/** Read keys and do what they say until the session is over or the keys end. */
	public void run(Source source) throws IOException {
		this.src = source;
		try {
			while( !quit ) {
				step();
			}
		} catch( EndOfKeys e ) {
			ended = true;
			if( mode == Mode.INSERT || mode == Mode.REPLACE ) {
				mode = Mode.NORMAL;
			}
		}
	}

	/** Do keys given as text, see {@link Keys#parse}: for tests and for scripts. */
	public void feed(String keys) throws IOException {
		int[] all = Keys.parse(keys);
		int[] at = {0};
		run(()->at[0] < all.length ? all[at[0]++] : -1);
	}

	/** the keys ended while there was something to do (the terminal went away) */
	public boolean ended() {
		return ended;
	}

	public String text() {
		return doc.text();
	}

	public Document document() {
		return doc;
	}

	public Stored stored() {
		return stored;
	}

	public boolean isDone() {
		return quit;
	}

	public boolean isClean() {
		return doc.isClean();
	}

	public int row() {
		return row;
	}

	public int col() {
		return col;
	}

	public String message() {
		return msg;
	}

	public Mode mode() {
		return mode;
	}

	public Options options() {
		return opt;
	}

	/** 0 if the text was saved or never changed, 1 if changes were left unsaved */
	public int status() {
		return doc.isClean() ? 0 : 1;
	}

	/** where a copy of the text was kept when it could not be saved */
	public File recovery() {
		return recovery;
	}

	/** Write the text to a file on this machine, so that what was typed is not lost. */
	public File keepCopy() {
		try {
			File f = Files.createTempFile("vi-"+stored.file().getName().replaceAll("[^A-Za-z0-9._-]", "_")+"-", ".txt").toFile();
			Files.write(f.toPath(), doc.text().getBytes(StandardCharsets.UTF_8));
			recovery = f;
		} catch( IOException | RuntimeException e ) {
			recovery = null;
		}
		return recovery;
	}

	boolean visual() {
		return mode == Mode.VISUAL || mode == Mode.VISUAL_LINE || mode == Mode.VISUAL_BLOCK;
	}

	/** the selected rectangle in block mode, for drawing: {row1, row2, left, right} in screen columns, right is MAX_VALUE after $; or null */
	int[] blockRect() {
		if( mode != Mode.VISUAL_BLOCK ) {
			return null;
		}
		Block.Rect r = block.rect();
		return new int[] {r.r1, r.r2, r.left, r.right};
	}

	/** the selected part of the screen, for drawing: {row1, col1, row2, col2} with the end inside, or null */
	int[] selection() {
		if( !visual() ) {
			return null;
		}
		if( mode == Mode.VISUAL_BLOCK ) {
			return new int[] {Math.min(row, anchorR), Math.min(col, anchorC), Math.max(row, anchorR), Math.max(col, anchorC)};
		}
		boolean back = row < anchorR || row == anchorR && col < anchorC;
		int r1 = back ? row : anchorR;
		int c1 = back ? col : anchorC;
		int r2 = back ? anchorR : row;
		int c2 = back ? anchorC : col;
		if( mode == Mode.VISUAL_LINE ) {
			return new int[] {r1, 0, r2, Integer.MAX_VALUE};
		}
		return new int[] {r1, c1, r2, c2};
	}

	// ------------------------------------------------------------------ keys

	/** the key mappings and abbreviations (:map, :ab) */
	final KeyMaps maps = new KeyMaps();
	/** the keys a mapping turned the typed ones into, read before any more are typed */
	private final ArrayDeque<Integer> mapped = new ArrayDeque<>();
	/** the next key starts a command, so a mapping may start there */
	private boolean cmdStart;

	int key() throws IOException {
		boolean can = cmdStart || mode == Mode.INSERT || mode == Mode.REPLACE;
		cmdStart = false;
		int k;
		if( nested != null ) {
			if( nested.isEmpty() ) {
				throw new Abort();
			}
			k = nested.poll();
		} else if( !replay.isEmpty() ) {
			k = replay.poll();
		} else if( !mapped.isEmpty() ) {
			k = mapped.poll();
		} else {
			for(;;) {
				k = typed();
				if( !can ) {
					break;
				}
				k = mapKeys(k);
				if( k != NO_KEY ) {
					break;
				}
			}
		}
		if( rec != null ) {
			rec.add(k);
		}
		return k;
	}

	private static final int NO_KEY = Integer.MIN_VALUE;

	/** a key that was typed, not one that came from a macro or a mapping */
	private int typed() throws IOException {
		if( src == null ) {
			throw new EndOfKeys();
		}
		int k = src.next();
		if( k < 0 ) {
			throw new EndOfKeys();
		}
		if( macro != null ) {
			macro.add(k);
		}
		return k;
	}

	/** what a typed key is: itself, or the start of a mapping that is read to its end and replaced by what it maps to */
	private int mapKeys(int first) throws IOException {
		char m = mode == Mode.INSERT || mode == Mode.REPLACE ? 'i' : mode == Mode.NORMAL ? 'n' : 'v';
		if( !maps.any(m) ) {
			return first;
		}
		List<Integer> buf = new ArrayList<>();
		buf.add(first);
		for(;;) {
			KeyMaps.Entry e = maps.exact(m, buf);
			boolean more = maps.longer(m, buf);
			if( more ) {
				try {
					buf.add(typed());
					continue;
				} catch( EndOfKeys x ) {
					more = false;
				}
			}
			if( e == null ) {
				// not a mapping: the first key as it is and the rest to be read as they are
				for(int i = 1; i < buf.size(); i++) {
					mapped.add(buf.get(i));
				}
				return buf.get(0);
			}
			List<Integer> out = maps.expand(m, e);
			if( out.isEmpty() ) {
				return NO_KEY;
			}
			mapped.addAll(out.subList(1, out.size()));
			return out.get(0);
		}
	}

	// ------------------------------------------------------------------ text

	int lines() {
		return doc.lineCount();
	}

	String line(int r) {
		return doc.line(r);
	}

	int len(int r) {
		return doc.line(r).length();
	}

	int lastLine() {
		return doc.lineCount()-1;
	}

	int firstNonBlank(int r) {
		String l = line(r);
		int i = 0;
		while( i < l.length() && (l.charAt(i) == ' ' || l.charAt(i) == '\t') ) {
			i++;
		}
		return i < l.length() ? i : Math.max(0, l.length()-1);
	}

	String indentOf(int r) {
		String l = line(r);
		int i = 0;
		while( i < l.length() && (l.charAt(i) == ' ' || l.charAt(i) == '\t') ) {
			i++;
		}
		return l.substring(0, i);
	}

	String slice(int r1, int c1, int r2, int c2) {
		return doc.slice(r1, c1, r2, c2);
	}

	/** Replace a range of the text: the one place the text changes. Marks follow their lines. */
	void change(int r1, int c1, int r2, int c2, String text) {
		int removed = r2-r1;
		int added = 0;
		for(int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', i+1)) {
			added++;
		}
		for(Mark m : marks) {
			if( m.gone ) {
				continue;
			}
			if( m.row > r2 ) {
				m.row += added-removed;
			} else if( m.row > r1 && m.row < r2 ) {
				m.gone = true;
			} else if( m.row == r2 && r2 > r1 ) {
				m.row = r1+added;
			}
		}
		doc.change(r1, c1, r2, c2, text);
		modCount++;
		touch('.', r1, c1);
		touch('[', r1, c1);
		touch(']', r1+added, added == 0 ? c1+text.length() : text.length()-text.lastIndexOf('\n')-1);
		Mark lastChange = changes.isEmpty() ? null : changes.get(changes.size()-1);
		if( lastChange != null && !lastChange.gone && lastChange.row == r1 ) {
			lastChange.col = c1;
		} else {
			changes.add(mark(r1, c1));
			if( changes.size() > 100 ) {
				forget(changes.remove(0));
			}
		}
		changeIdx = changes.size();
	}

	void insertText(int r, int c, String text) {
		change(r, c, r, c, text);
	}

	void setCursor(int r, int c) {
		row = Math.max(0, Math.min(r, lastLine()));
		col = Math.max(0, c);
		clamp();
		want = col;
	}

	/** Keep the cursor on a character (in insert mode it may also be after the last). */
	void clamp() {
		row = Math.max(0, Math.min(row, lastLine()));
		int max = mode == Mode.INSERT || mode == Mode.REPLACE ? len(row) : Math.max(0, len(row)-1);
		col = Math.max(0, Math.min(col, max));
	}

	Mark mark(int r, int c) {
		Mark m = new Mark(r, c);
		marks.add(m);
		return m;
	}

	private void forget(Mark m) {
		marks.remove(m);
	}

	private void setMark(char name) {
		Mark old = named.get(name);
		if( old != null ) {
			forget(old);
		}
		named.put(name, mark(row, col));
	}

	private Mark getMark(int name) {
		if( name == '\'' || name == '`' ) {
			return previous;
		}
		Mark m = named.get((char)name);
		return m == null || m.gone ? null : m;
	}

	/** remember where the cursor was before a jump */
	void jumped() {
		previous = new Mark(row, col);
		pushJump();
		jumpIdx = jumps.size();
	}

	/** put the cursor's place at the end of the jump list, once (an older entry on the same line goes) */
	private void pushJump() {
		for(java.util.Iterator<Mark> it = jumps.iterator(); it.hasNext(); ) {
			Mark m = it.next();
			if( m.gone || m.row == row ) {
				forget(m);
				it.remove();
			}
		}
		jumps.add(mark(row, col));
		if( jumps.size() > 100 ) {
			forget(jumps.remove(0));
		}
	}

	/** Ctrl-O (n < 0) and Ctrl-I (n > 0): go back or forward in the jump list */
	void jumpBy(int n) {
		if( jumpIdx >= jumps.size() && n < 0 ) {
			pushJump();
			jumpIdx = jumps.size()-1;
		}
		int t = jumpIdx+n;
		if( t < 0 || t >= jumps.size() ) {
			return;
		}
		Mark m = jumps.get(t);
		if( m.gone ) {
			error("E20: Mark not set");
			return;
		}
		jumpIdx = t;
		setCursor(Math.min(m.row, lastLine()), m.col);
	}

	/** g; (n < 0) and g, (n > 0): go back or forward in the places the text was changed */
	void changeBy(int n) {
		if( changes.isEmpty() ) {
			error("E664: changelist is empty");
			return;
		}
		int t = Math.min(changeIdx, changes.size())+n;
		if( t < 0 ) {
			error("E662: At start of changelist");
			return;
		}
		if( t >= changes.size() ) {
			error("E663: At end of changelist");
			return;
		}
		changeIdx = t;
		Mark m = changes.get(t);
		setCursor(Math.min(m.row, lastLine()), m.col);
	}

	/** set a mark vi keeps itself (. ^ [ ]) */
	private void touch(char name, int r, int c) {
		Mark m = named.get(name);
		if( m == null ) {
			named.put(name, mark(r, c));
		} else {
			m.row = r;
			m.col = c;
			m.gone = false;
		}
	}

	void error(String s) {
		msg = s;
	}

	/** the number of the last change, to see whether a command changed anything */
	int modCount() {
		return modCount;
	}

	/** drop the marks that ex made for one command */
	void release(List<Mark> list) {
		marks.removeAll(list);
	}

	// ------------------------------------------------------------------ registers

	Reg reg(int name) {
		if( name == 0 || name == '"' ) {
			return unnamed;
		}
		if( name == '.' ) {
			return new Reg(lastInserted, false);
		}
		if( name == '%' ) {
			return new Reg(stored.file().getName(), false);
		}
		if( name == '/' ) {
			return new Reg(lastPatternText, false);
		}
		if( name == ':' ) {
			return new Reg(ex.lastCommand(), false);
		}
		return regs.get(Character.toLowerCase((char)name));
	}

	/** Keep text in a register: a yank goes to "0, a delete shifts "1-"9 (or goes to "-), a named one to its own. */
	void store(int name, String text, boolean line, boolean delete) {
		store(name, new Reg(text, line), delete);
	}

	void store(int name, Reg r, boolean delete) {
		if( name == '_' ) {
			return;
		}
		String text = r.text;
		boolean line = r.line;
		if( name >= 'A' && name <= 'Z' ) {
			Reg old = regs.get(Character.toLowerCase((char)name));
			if( old != null ) {
				boolean both = old.line || line || old.block || r.block;
				r = new Reg(old.text+(both ? "\n" : "")+text, both);
			}
			regs.put(Character.toLowerCase((char)name), r);
		} else if( name >= 'a' && name <= 'z' ) {
			regs.put((char)name, r);
		} else if( delete ) {
			if( line || text.indexOf('\n') >= 0 ) {
				for(char c = '9'; c > '1'; c--) {
					Reg prev = regs.get((char)(c-1));
					if( prev != null ) {
						regs.put(c, prev);
					}
				}
				regs.put('1', r);
			} else {
				regs.put('-', r);
			}
		} else {
			regs.put('0', r);
		}
		unnamed = r;
	}

	/** the text of a register as keys, for @ */
	private List<Integer> keysOf(Reg r) {
		List<Integer> keys = new ArrayList<>();
		String t = r.text+(r.line ? "\n" : "");
		for(int i = 0; i < t.length(); i++) {
			char c = t.charAt(i);
			keys.add(c == '\n' ? Keys.CR : Keys.decode(c));
		}
		return keys;
	}

	// ------------------------------------------------------------------ motions

	private char ch(int r, int c) {
		String l = line(r);
		return c < l.length() ? l.charAt(c) : '\n';
	}

	private static int cls(char c, boolean big) {
		if( c == ' ' || c == '\t' || c == '\n' ) {
			return 0;
		}
		if( big ) {
			return 1;
		}
		return Character.isLetterOrDigit(c) || c == '_' ? 1 : 2;
	}

	/** one place on: the line break counts as a place; false at the very end */
	private boolean fwd(int[] p) {
		if( p[1] < len(p[0]) ) {
			p[1]++;
			return true;
		}
		if( p[0] < lastLine() ) {
			p[0]++;
			p[1] = 0;
			return true;
		}
		return false;
	}

	private boolean bwd(int[] p) {
		if( p[1] > 0 ) {
			p[1]--;
			return true;
		}
		if( p[0] > 0 ) {
			p[0]--;
			p[1] = len(p[0]);
			return true;
		}
		return false;
	}

	int[] wordForward(int r, int c, int count, boolean big, boolean forOp) {
		int[] p = {r, c};
		for(int i = 0; i < count; i++) {
			int k = cls(ch(p[0], p[1]), big);
			if( k != 0 ) {
				while( p[1] < len(p[0]) && cls(ch(p[0], p[1]), big) == k ) {
					p[1]++;
				}
				if( forOp && i == count-1 && p[1] >= len(p[0]) ) {
					return p;
				}
			}
			for(;;) {
				if( p[1] >= len(p[0]) ) {
					if( p[0] == lastLine() ) {
						return p;
					}
					p[0]++;
					p[1] = 0;
					if( len(p[0]) == 0 ) {
						break;
					}
					continue;
				}
				if( cls(ch(p[0], p[1]), big) != 0 ) {
					break;
				}
				p[1]++;
			}
		}
		return p;
	}

	int[] wordEnd(int r, int c, int count, boolean big) {
		int[] p = {r, c};
		for(int i = 0; i < count; i++) {
			if( !fwd(p) ) {
				return p;
			}
			while( cls(ch(p[0], p[1]), big) == 0 ) {
				if( !fwd(p) ) {
					return new int[] {p[0], Math.max(0, p[1]-1)};
				}
			}
			int k = cls(ch(p[0], p[1]), big);
			String l = line(p[0]);
			while( p[1]+1 < l.length() && cls(l.charAt(p[1]+1), big) == k ) {
				p[1]++;
			}
		}
		return p;
	}

	int[] wordBack(int r, int c, int count, boolean big) {
		int[] p = {r, c};
		for(int i = 0; i < count; i++) {
			if( !bwd(p) ) {
				return p;
			}
			while( cls(ch(p[0], p[1]), big) == 0 && len(p[0]) > 0 ) {
				if( !bwd(p) ) {
					return p;
				}
			}
			if( len(p[0]) == 0 ) {
				continue;
			}
			int k = cls(ch(p[0], p[1]), big);
			String l = line(p[0]);
			while( p[1] > 0 && cls(l.charAt(p[1]-1), big) == k ) {
				p[1]--;
			}
		}
		return p;
	}

	int[] wordEndBack(int r, int c, int count, boolean big) {
		int[] p = {r, c};
		for(int i = 0; i < count; i++) {
			int k = cls(ch(p[0], p[1]), big);
			if( k != 0 ) {
				while( cls(ch(p[0], p[1]), big) == k ) {
					if( !bwd(p) ) {
						return new int[] {0, 0};
					}
				}
			}
			while( cls(ch(p[0], p[1]), big) == 0 && len(p[0]) > 0 ) {
				if( !bwd(p) ) {
					return p;
				}
			}
		}
		return p;
	}

	/** the end of a motion on the line: where the cursor goes for a vertical move */
	private int colFor(int r) {
		int max = Math.max(0, len(r)-1);
		return want == Integer.MAX_VALUE ? max : Math.min(want, max);
	}

	private Mv find(int kind, char target, int count, boolean again) {
		String l = line(row);
		int c = col;
		for(int i = 0; i < count; i++) {
			int at;
			switch( kind ) {
			case 'f':
				at = l.indexOf(target, c+1);
				break;
			case 't':
				// ; after a t must not stay where it is: start one further on
				at = l.indexOf(target, c+(again && i == 0 && c+1 < l.length() && l.charAt(c+1) == target ? 2 : 1));
				break;
			case 'F':
				at = c == 0 ? -1 : l.lastIndexOf(target, c-1);
				break;
			default: {
				// ; after a T must not stay where it is: start one further back
				int from = c-1-(again && i == 0 && c >= 1 && l.charAt(c-1) == target ? 1 : 0);
				at = from < 0 ? -1 : l.lastIndexOf(target, from);
				break;
			}
			}
			if( at < 0 ) {
				return null;
			}
			c = at;
		}
		switch( kind ) {
		case 'f':
			return new Mv(row, c).incl();
		case 't':
			return new Mv(row, c-1).incl();
		case 'F':
			return new Mv(row, c);
		default:
			return new Mv(row, c+1);
		}
	}

	private int[] findMatch(int r, int c, char open, char close, boolean forward) {
		int depth = 0;
		int[] p = {r, c};
		for(;;) {
			char x = ch(p[0], p[1]);
			if( x == (forward ? open : close) ) {
				depth++;
			} else if( x == (forward ? close : open) ) {
				depth--;
				if( depth == 0 ) {
					return p;
				}
			}
			if( forward ? !fwd(p) : !bwd(p) ) {
				return null;
			}
		}
	}

	private Mv matchBracket() {
		String l = line(row);
		String all = "()[]{}";
		for(int i = col; i < l.length(); i++) {
			int at = all.indexOf(l.charAt(i));
			if( at < 0 ) {
				continue;
			}
			boolean open = at%2 == 0;
			char o = open ? all.charAt(at) : all.charAt(at-1);
			char c = open ? all.charAt(at+1) : all.charAt(at);
			int[] m = findMatch(row, i, o, c, open);
			return m == null ? null : new Mv(m[0], m[1]).incl();
		}
		return null;
	}

	/**
	 * What a motion key does. The first key is read already.
	 * @param count the count (0 when there is none)
	 * @param op an operator is waiting for it
	 * @return where it goes, or null if it can't (the cursor stays and a pending operator is dropped)
	 */
	Mv readMotion(int k, int count, boolean hasCount, boolean op, char opChar, boolean opG) throws IOException {
		int n = hasCount ? Math.max(1, count) : 1;
		switch( k ) {
		case 'h':
		case Keys.LEFT:
		case Keys.BS:
		case 8:
			return col == 0 ? null : new Mv(row, Math.max(0, col-n));
		case 'l':
		case Keys.RIGHT:
		case ' ': {
			int max = op ? len(row) : len(row)-1;
			if( col >= max ) {
				return op && len(row) > 0 && col < len(row) ? new Mv(row, len(row)) : null;
			}
			return new Mv(row, Math.min(max, col+n));
		}
		case '0':
		case Keys.HOME:
			return new Mv(row, 0);
		case '^':
			return new Mv(row, firstNonBlank(row));
		case '$':
		case Keys.END: {
			int r = row+n-1;
			if( r > lastLine() ) {
				return null;
			}
			return new Mv(r, Math.max(0, len(r)-1)).incl();
		}
		case '|':
			return new Mv(row, Math.min(Math.max(0, len(row)-1), n-1));
		case 'j':
		case Keys.DOWN:
		case 10:
		case 14: {
			if( row >= lastLine() ) {
				return null;
			}
			int r = Math.min(lastLine(), row+n);
			return new Mv(r, colFor(r)).line();
		}
		case 'k':
		case Keys.UP:
		case 16: {
			if( row == 0 ) {
				return null;
			}
			int r = Math.max(0, row-n);
			return new Mv(r, colFor(r)).line();
		}
		case '+':
		case Keys.CR: {
			if( row >= lastLine() ) {
				return null;
			}
			int r = Math.min(lastLine(), row+n);
			return new Mv(r, firstNonBlank(r)).line();
		}
		case '-': {
			if( row == 0 ) {
				return null;
			}
			int r = Math.max(0, row-n);
			return new Mv(r, firstNonBlank(r)).line();
		}
		case '_': {
			int r = row+n-1;
			if( r > lastLine() ) {
				return null;
			}
			return new Mv(r, firstNonBlank(r)).line();
		}
		case 'G': {
			int r = hasCount ? Math.min(lastLine(), n-1) : lastLine();
			return new Mv(r, firstNonBlank(r)).line();
		}
		case 'H': {
			int r = Math.min(lastLine(), top+n-1);
			return new Mv(r, firstNonBlank(r)).line();
		}
		case 'L': {
			int r = Math.max(0, Math.min(lastLine(), top+height-1)-(n-1));
			return new Mv(r, firstNonBlank(r)).line();
		}
		case 'M': {
			int r = top+Math.min(height-1, lastLine()-top)/2;
			return new Mv(r, firstNonBlank(r)).line();
		}
		case 'w':
		case 'W': {
			int[] p = wordForward(row, col, n, k == 'W', op);
			if( p[0] == row && p[1] == col ) {
				return null;
			}
			return new Mv(p[0], op ? p[1] : Math.min(p[1], Math.max(0, len(p[0])-1)));
		}
		case 'e':
		case 'E': {
			int[] p = wordEnd(row, col, n, k == 'E');
			return p[0] == row && p[1] == col ? null : new Mv(p[0], p[1]).incl();
		}
		case 'b':
		case 'B': {
			int[] p = wordBack(row, col, n, k == 'B');
			return p[0] == row && p[1] == col ? null : new Mv(p[0], p[1]);
		}
		case 'f':
		case 'F':
		case 't':
		case 'T': {
			int c = key();
			if( c == Keys.ESC ) {
				return null;
			}
			findKind = k;
			findChar = (char)c;
			return find(k, findChar, n, false);
		}
		case ';':
		case ',': {
			if( findKind == 0 ) {
				return null;
			}
			int kind = findKind;
			if( k == ',' ) {
				kind = Character.isUpperCase(kind) ? Character.toLowerCase(kind) : Character.toUpperCase(kind);
			}
			return find(kind, findChar, n, true);
		}
		case '%':
			if( hasCount ) {
				int r = Math.min(lastLine(), (n*lines()+99)/100-1);
				return new Mv(r, firstNonBlank(r)).line();
			}
			return matchBracket();
		case '}': {
			int r = row;
			for(int i = 0; i < n; i++) {
				while( r < lastLine() && len(r) == 0 ) {
					r++;
				}
				while( r < lastLine() && len(r) > 0 ) {
					r++;
				}
			}
			if( r == row ) {
				return null;
			}
			return r == lastLine() && len(r) > 0 ? new Mv(r, len(r)) : new Mv(r, 0);
		}
		case '{': {
			int r = row;
			for(int i = 0; i < n; i++) {
				while( r > 0 && len(r) == 0 ) {
					r--;
				}
				while( r > 0 && len(r) > 0 ) {
					r--;
				}
			}
			return r == row ? null : new Mv(r, 0);
		}
		case '\'':
		case '`': {
			int name = key();
			Mark m = getMark(name);
			if( m == null ) {
				error("E20: Mark not set");
				return null;
			}
			int r = Math.min(m.row, lastLine());
			return k == '\'' ? new Mv(r, firstNonBlank(r)).line() : new Mv(r, Math.min(m.col, len(r)));
		}
		case '/':
		case '?': {
			String pat = readLine((char)k, "");
			if( pat == null ) {
				return null;
			}
			if( !pat.isEmpty() && !setPattern(pat) ) {
				return null;
			}
			lastForward = k == '/';
			return searchMotion(lastForward, n);
		}
		case 'n':
			return searchMotion(lastForward, n);
		case 'N':
			return searchMotion(!lastForward, n);
		case '*':
		case '#': {
			String w = wordAt();
			if( w == null ) {
				error("E348: No string under cursor");
				return null;
			}
			setPatternJava("\\b"+Pattern.quote(w)+"\\b", "\\<"+w+"\\>");
			lastForward = k == '*';
			return searchMotion(lastForward, n);
		}
		case 'g':
			return gMotion(key(), count, hasCount, op, opChar, opG);
		default:
			return null;
		}
	}

	Mv gMotion(int sub, int count, boolean hasCount, boolean op, char opChar, boolean opG) throws IOException {
		int n = hasCount ? Math.max(1, count) : 1;
		switch( sub ) {
		case 'g': {
			int r = hasCount ? Math.min(lastLine(), n-1) : 0;
			return new Mv(r, firstNonBlank(r)).line();
		}
		case 'e':
		case 'E': {
			int[] p = wordEndBack(row, col, n, sub == 'E');
			return p[0] == row && p[1] == col ? null : new Mv(p[0], p[1]).incl();
		}
		case 'j':
			return readMotion('j', count, hasCount, op, opChar, opG);
		case 'k':
			return readMotion('k', count, hasCount, op, opChar, opG);
		case '_': {
			int r = row+n-1;
			if( r > lastLine() ) {
				return null;
			}
			String l = line(r);
			int i = l.length()-1;
			while( i > 0 && (l.charAt(i) == ' ' || l.charAt(i) == '\t') ) {
				i--;
			}
			return new Mv(r, Math.max(0, i)).incl();
		}
		default:
			if( op && opG && sub == opChar ) {
				return DOUBLED;
			}
			return null;
		}
	}

	/** the word the cursor is on or the next one in the line, or null */
	private String wordAt() {
		String l = line(row);
		int i = col;
		while( i < l.length() && cls(l.charAt(i), false) != 1 ) {
			i++;
		}
		if( i >= l.length() ) {
			return null;
		}
		int s = i;
		while( s > 0 && cls(l.charAt(s-1), false) == 1 ) {
			s--;
		}
		int e = i;
		while( e < l.length() && cls(l.charAt(e), false) == 1 ) {
			e++;
		}
		return l.substring(s, e);
	}

	// ------------------------------------------------------------------ searching and the command line

	/** very magic (\v) pattern as a magic one: ( ) | + ? { } < > = @ % are special without a backslash, and plain with one */
	private static String magic(String v) {
		StringBuilder sb = new StringBuilder();
		boolean bracket = false;
		for(int i = 0; i < v.length(); i++) {
			char c = v.charAt(i);
			if( bracket ) {
				sb.append(c);
				if( c == '\\' && i+1 < v.length() ) {
					sb.append(v.charAt(++i));
				} else if( c == ']' ) {
					bracket = false;
				}
			} else if( c == '\\' && i+1 < v.length() ) {
				char n = v.charAt(++i);
				if( "()|+?{}<>=@%".indexOf(n) >= 0 ) {
					sb.append(n);
				} else {
					sb.append(c).append(n);
				}
			} else if( c == '%' && i+1 < v.length() && v.charAt(i+1) == '(' ) {
				sb.append("\\%(");
				i++;
			} else if( c == '@' ) {
				sb.append("\\@");
				while( i+1 < v.length() && "=!<0123456789".indexOf(v.charAt(i+1)) >= 0 ) {
					sb.append(v.charAt(++i));
				}
			} else if( "()|+?{}<>=%".indexOf(c) >= 0 ) {
				sb.append('\\').append(c);
			} else if( c == '[' ) {
				bracket = true;
				sb.append(c);
			} else {
				sb.append(c);
			}
		}
		return sb.toString();
	}

	/** vi's pattern (what vim calls magic: \( \) \| \+ \? \{ \} \< \>, and \v \%( \zs \ze \@= \@! \@<= \@<!) as a Java one */
	static String javaPattern(String v) {
		StringBuilder sb = new StringBuilder();
		boolean bracket = false;
		// where the groups still open began in sb, and the one that closed last
		java.util.ArrayDeque<Integer> open = new java.util.ArrayDeque<>();
		int closed = -1;
		if( v.startsWith("\\v") ) {
			v = magic(v.substring(2));
		} else if( v.startsWith("\\m") ) {
			v = v.substring(2);
		}
		for(int i = 0; i < v.length(); i++) {
			char c = v.charAt(i);
			if( bracket ) {
				if( c == '\\' && i+1 < v.length() ) {
					sb.append(c).append(v.charAt(++i));
					continue;
				}
				if( c == '[' ) {
					sb.append("\\[");
					continue;
				}
				if( c == ']' ) {
					bracket = false;
				}
				sb.append(c);
				continue;
			}
			if( c == '\\' && i+1 < v.length() ) {
				char n = v.charAt(++i);
				switch( n ) {
				case '(':
					open.push(sb.length());
					sb.append('(');
					break;
				case '%':
					if( i+1 < v.length() && v.charAt(i+1) == '(' ) {
						i++;
						open.push(sb.length());
						sb.append("(?:");
					} else {
						sb.append("\\%");
					}
					break;
				case ')':
					if( !open.isEmpty() ) {
						closed = open.pop();
					}
					sb.append(')');
					break;
				case '|':
				case '+':
				case '?':
					sb.append(n);
					break;
				case '{': {
					int e = v.indexOf('}', i);
					if( e < 0 ) {
						sb.append("\\{");
						break;
					}
					String body = v.substring(i+1, v.charAt(e-1) == '\\' ? e-1 : e);
					boolean lazy = body.startsWith("-");
					if( lazy ) {
						body = body.substring(1);
					}
					if( body.isEmpty() ) {
						sb.append(lazy ? "*?" : "*");
					} else {
						sb.append('{').append(body.startsWith(",") ? "0"+body : body).append('}').append(lazy ? "?" : "");
					}
					i = e;
					break;
				}
				case '<':
				case '>':
					sb.append("\\b");
					break;
				case '=':
					sb.append('?');
					break;
				case '@': {
					int j = i+1;
					while( j < v.length() && Character.isDigit(v.charAt(j)) ) {
						j++;
					}
					String look = null;
					if( j < v.length() && (v.charAt(j) == '=' || v.charAt(j) == '!') ) {
						look = "?"+v.charAt(j);
						i = j;
					} else if( j+1 < v.length() && v.charAt(j) == '<' && (v.charAt(j+1) == '=' || v.charAt(j+1) == '!') ) {
						look = "?<"+v.charAt(j+1);
						i = j+1;
					}
					if( look == null || closed < 0 ) {
						sb.append("\\@");
					} else if( sb.indexOf("(?:", closed) == closed ) {
						sb.replace(closed+1, closed+3, look);
					} else {
						sb.insert(closed+1, look);
					}
					break;
				}
				case 'z':
					if( i+1 < v.length() && (v.charAt(i+1) == 's' || v.charAt(i+1) == 'e') ) {
						sb.append(v.charAt(++i) == 's' ? "(?<ZS>)" : "(?<ZE>)");
					} else {
						sb.append("\\z");
					}
					break;
				case 'c':
				case 'C':
					break;
				case '/':
					sb.append('/');
					break;
				default:
					sb.append('\\').append(n);
					break;
				}
			} else if( "(){}|+?".indexOf(c) >= 0 ) {
				sb.append('\\').append(c);
			} else if( c == '[' ) {
				bracket = true;
				sb.append(c);
				if( i+1 < v.length() && v.charAt(i+1) == '^' ) {
					sb.append('^');
					i++;
				}
				if( i+1 < v.length() && v.charAt(i+1) == ']' ) {
					sb.append("\\]");
					i++;
				}
			} else {
				sb.append(c);
			}
		}
		return sb.toString();
	}

	/** Where a match begins: after \zs if the pattern has it. */
	static int mstart(Matcher m) {
		try {
			int s = m.start("ZS");
			return s >= 0 ? s : m.start();
		} catch( IllegalArgumentException e ) {
			return m.start();
		}
	}

	/** Where a match ends: at \ze if the pattern has it. */
	static int mend(Matcher m) {
		try {
			int e = m.start("ZE");
			return e >= 0 ? Math.max(e, mstart(m)) : m.end();
		} catch( IllegalArgumentException e ) {
			return m.end();
		}
	}

	/** the text of a match, or of a group of it (0 is all) as the pattern's writer counts them: \zs and \ze are no group */
	static String mgroup(Matcher m, int n) {
		if( n == 0 ) {
			return m.group().isEmpty() ? "" : m.group().substring(mstart(m)-m.start(), mend(m)-m.start());
		}
		String p = m.pattern().pattern();
		int g = n;
		if( p.contains("(?<ZS>)") || p.contains("(?<ZE>)") ) {
			int seen = 0;
			int actual = 0;
			g = -1;
			for(int i = 0; i < p.length(); i++) {
				char c = p.charAt(i);
				if( c == '\\' ) {
					i++;
				} else if( c == '(' ) {
					boolean cap = i+1 >= p.length() || p.charAt(i+1) != '?' || p.startsWith("(?<", i) && i+3 < p.length() && p.charAt(i+3) != '=' && p.charAt(i+3) != '!';
					if( cap ) {
						actual++;
						if( !p.startsWith("(?<ZS>)", i) && !p.startsWith("(?<ZE>)", i) && ++seen == n ) {
							g = actual;
							break;
						}
					}
				}
			}
		}
		return g < 1 || g > m.groupCount() || m.group(g) == null ? "" : m.group(g);
	}

	Pattern compile(String text) {
		boolean ic = opt.ignoreCase;
		if( ic && opt.smartCase ) {
			for(int i = 0; i < text.length(); i++) {
				if( Character.isUpperCase(text.charAt(i)) && (i == 0 || text.charAt(i-1) != '\\') ) {
					ic = false;
					break;
				}
			}
		}
		if( text.contains("\\c") ) {
			ic = true;
		} else if( text.contains("\\C") ) {
			ic = false;
		}
		try {
			return Pattern.compile(javaPattern(text), ic ? Pattern.CASE_INSENSITIVE : 0);
		} catch( PatternSyntaxException e ) {
			error("E486: Invalid pattern: "+text);
			return null;
		}
	}

	boolean setPattern(String text) {
		Pattern p = compile(text);
		if( p == null ) {
			return false;
		}
		lastPattern = p;
		lastPatternText = text;
		hlOff = false;
		return true;
	}

	private void setPatternJava(String java, String text) {
		lastPattern = Pattern.compile(java, opt.ignoreCase ? Pattern.CASE_INSENSITIVE : 0);
		lastPatternText = text;
	}

	private List<Integer> starts(Pattern p, int r) {
		List<Integer> ret = new ArrayList<>();
		Matcher m = p.matcher(line(r));
		while( m.find() ) {
			ret.add(mstart(m));
		}
		return ret;
	}

	/** the next place the pattern matches after (or before) a position, round the ends if wrapscan is on */
	int[] nextMatch(Pattern p, int r, int c, boolean forward) {
		int n = lines();
		for(int i = 0; i <= n; i++) {
			int rr = forward ? (r+i)%n : ((r-i)%n+n)%n;
			if( !opt.wrapScan && (forward ? r+i >= n : r-i < 0) ) {
				error(forward ? "E385: Search hit BOTTOM without match for: "+lastPatternText : "E384: Search hit TOP without match for: "+lastPatternText);
				return null;
			}
			List<Integer> s = starts(p, rr);
			int at = -1;
			if( forward ) {
				for(int x : s) {
					if( i == 0 && x <= c ) {
						continue;
					}
					if( i == n && x > c ) {
						continue;
					}
					at = x;
					break;
				}
			} else {
				for(int j = s.size()-1; j >= 0; j--) {
					int x = s.get(j);
					if( i == 0 && x >= c ) {
						continue;
					}
					if( i == n && x < c ) {
						continue;
					}
					at = x;
					break;
				}
			}
			if( at >= 0 ) {
				if( forward ? r+i >= n : r-i < 0 ) {
					msg = forward ? "search hit BOTTOM, continuing at TOP" : "search hit TOP, continuing at BOTTOM";
				}
				return new int[] {rr, at};
			}
		}
		error("E486: Pattern not found: "+lastPatternText);
		return null;
	}

	/** the places on a line the last search pattern matches, as {from, to}, for drawing (none after :noh) */
	List<int[]> hlMatches(int r) {
		List<int[]> ret = new ArrayList<>();
		if( !opt.hlSearch || hlOff || lastPattern == null || r > lastLine() ) {
			return ret;
		}
		Matcher m = lastPattern.matcher(line(r));
		while( m.find() && ret.size() < 200 ) {
			if( mend(m) > mstart(m) ) {
				ret.add(new int[] {mstart(m), mend(m)});
			}
		}
		return ret;
	}

	/** where a search being typed would go, as {row, col, length}, for drawing; or null */
	int[] preview() {
		return preview;
	}

	private void showPreview(String text, boolean forward) {
		preview = null;
		if( text.isEmpty() ) {
			return;
		}
		String saved = msg;
		Pattern p = compile(text);
		if( p != null ) {
			int[] at = nextMatch(p, row, col, forward);
			if( at != null ) {
				Matcher m = p.matcher(line(at[0]));
				int len = m.find(at[1]) ? mend(m)-mstart(m) : 1;
				preview = new int[] {at[0], at[1], Math.max(1, len)};
			}
		}
		msg = saved;
	}

	private Mv searchMotion(boolean forward, int n) {
		if( lastPattern == null ) {
			error("E35: No previous regular expression");
			return null;
		}
		hlOff = false;
		int r = row;
		int c = col;
		for(int i = 0; i < n; i++) {
			int[] p = nextMatch(lastPattern, r, c, forward);
			if( p == null ) {
				return null;
			}
			r = p[0];
			c = p[1];
		}
		return new Mv(r, c);
	}

	/**
	 * Read a line typed after a prompt (: / ?), showing it as {@link #cmdline} while it is typed.
	 * @return the line, or null if it was given up (Esc, or Backspace with nothing there)
	 */
	String readLine(char prompt, String initial) throws IOException {
		StringBuilder sb = new StringBuilder(initial);
		try {
			for(;;) {
				cmdline = prompt+sb.toString();
				if( opt.incSearch && (prompt == '/' || prompt == '?') ) {
					showPreview(sb.toString(), prompt == '/');
				}
				int k = key();
				if( k == Keys.ESC || k == 3 ) {
					return null;
				}
				if( k == Keys.CR || k == 10 ) {
					return sb.toString();
				}
				if( k == Keys.BS || k == 8 ) {
					if( sb.length() == 0 ) {
						return null;
					}
					sb.setLength(sb.length()-1);
				} else if( k == 21 ) {
					sb.setLength(0);
				} else if( k == 23 ) {
					int e = sb.length();
					while( e > 0 && sb.charAt(e-1) == ' ' ) {
						e--;
					}
					while( e > 0 && sb.charAt(e-1) != ' ' ) {
						e--;
					}
					sb.setLength(e);
				} else if( k == 22 ) {
					int lit = key();
					if( lit < 0x10000 ) {
						sb.append((char)lit);
					}
				} else if( k == 18 ) {
					Reg g = reg(key());
					if( g != null ) {
						sb.append(g.text.replace('\n', '\r'));
					}
				} else if( k >= 32 && k < 0x10000 && k != 127 ) {
					sb.append((char)k);
				}
			}
		} finally {
			cmdline = null;
			preview = null;
		}
	}

	/** one key answers a question ("replace with x (y/n/a/q/l)?"): shown on the message line; 0 for Esc */
	int ask(String question) throws IOException {
		String old = cmdline;
		cmdline = question;
		try {
			int k = key();
			return k == Keys.ESC || k == 3 ? 0 : k;
		} finally {
			cmdline = old;
		}
	}

	// ------------------------------------------------------------------ operators

	private static boolean blank(char c) {
		return c == ' ' || c == '\t';
	}

	private Mv changeWord(boolean big, int n) {
		int[] p = {row, col};
		String l = line(row);
		for(int i = 0; i < n; i++) {
			boolean atEnd = i == 0 && (col+1 >= l.length() || cls(l.charAt(col+1), big) != cls(l.charAt(col), big));
			if( !atEnd ) {
				p = wordEnd(p[0], p[1], 1, big);
			}
		}
		return new Mv(p[0], p[1]).incl();
	}

	/** where a motion from the cursor takes an operator */
	Span spanOf(Mv m) {
		Span s = new Span();
		int r1 = row;
		int c1 = col;
		int r2 = m.r;
		int c2 = m.c;
		if( r2 < r1 || r2 == r1 && c2 < c1 ) {
			int t = r1;
			r1 = r2;
			r2 = t;
			t = c1;
			c1 = c2;
			c2 = t;
		}
		s.r1 = r1;
		s.c1 = c1;
		if( m.line ) {
			s.line = true;
			s.r2 = r2;
			return s;
		}
		if( m.incl ) {
			c2 = Math.min(len(r2), c2+1);
		} else if( r2 > r1 && c2 == 0 ) {
			// an exclusive motion that ends in column 0 stops at the end of the line before
			r2--;
			c2 = len(r2);
			if( c1 <= firstNonBlank(r1) ) {
				s.line = true;
			}
		}
		s.r2 = r2;
		s.c2 = c2;
		return s;
	}

	private Span lines(int r1, int r2) {
		Span s = new Span();
		s.line = true;
		s.r1 = r1;
		s.r2 = r2;
		return s;
	}

	private void operator(char op, boolean g, int reg, int count, boolean hasCount) throws IOException {
		int k = key();
		int c2 = 0;
		boolean h2 = false;
		while( k >= '1' && k <= '9' || k == '0' && h2 ) {
			c2 = c2*10+(k-'0');
			h2 = true;
			k = key();
		}
		boolean has = hasCount || h2;
		int total = (hasCount ? Math.max(1, count) : 1)*(h2 ? c2 : 1);
		if( k == Keys.ESC ) {
			return;
		}
		char opChar = op;
		Span s;
		if( k == opChar ) {
			s = doubled(total);
		} else if( k == 'i' || k == 'a' ) {
			s = textObject(k == 'i', key(), total);
		} else {
			Mv m;
			if( op == 'c' && (k == 'w' || k == 'W') && len(row) > 0 && !blank(ch(row, col)) ) {
				m = changeWord(k == 'W', total);
			} else {
				m = readMotion(k, total, has, true, opChar, g);
			}
			if( m == null ) {
				return;
			}
			s = m == DOUBLED ? doubled(total) : spanOf(m);
		}
		if( s == null ) {
			return;
		}
		apply(op, s, reg, 1);
	}

	private static char rot13(char c) {
		if( c >= 'a' && c <= 'z' ) {
			return (char)('a'+(c-'a'+13)%26);
		}
		if( c >= 'A' && c <= 'Z' ) {
			return (char)('A'+(c-'A'+13)%26);
		}
		return c;
	}

	/**
	 * Format lines: the words of each paragraph (lines up to a blank one) go in lines as long as textwidth
	 * (79 if it is not set), the first line's indent on the first line and the second line's on the rest.
	 * @return the last line of the result
	 */
	int format(int r1, int r2) {
		int width = opt.textWidth > 0 ? opt.textWidth : 79;
		List<String> out = new ArrayList<>();
		int r = r1;
		while( r <= r2 ) {
			if( line(r).trim().isEmpty() ) {
				out.add("");
				r++;
				continue;
			}
			int s = r;
			while( r <= r2 && !line(r).trim().isEmpty() ) {
				r++;
			}
			String indent = indentOf(s);
			String indent2 = r-s > 1 ? indentOf(s+1) : indent;
			StringBuilder text = new StringBuilder();
			for(int i = s; i < r; i++) {
				text.append(' ').append(line(i));
			}
			String cur = indent;
			boolean empty = true;
			for(String w : text.toString().trim().split("\\s+")) {
				if( empty ) {
					cur += w;
					empty = false;
				} else if( displayCol(cur+" "+w, cur.length()+1+w.length()) <= width ) {
					cur += " "+w;
				} else {
					out.add(cur);
					cur = indent2+w;
				}
			}
			out.add(cur);
		}
		change(r1, 0, r2, len(r2), String.join("\n", out));
		return r1+out.size()-1;
	}

	/** Indent lines as the line before them is, one more after a { and one less if they start with } */
	void reindent(int r1, int r2) {
		for(int r = r1; r <= r2; r++) {
			if( line(r).trim().isEmpty() ) {
				continue;
			}
			int p = r-1;
			while( p >= 0 && line(p).trim().isEmpty() ) {
				p--;
			}
			int w = p < 0 ? 0 : indentWidth(p);
			if( p >= 0 && line(p).trim().endsWith("{") ) {
				w += opt.shiftWidth;
			}
			if( line(r).trim().startsWith("}") ) {
				w -= opt.shiftWidth;
			}
			String ind = indentString(w);
			if( !ind.equals(indentOf(r)) ) {
				change(r, 0, r, indentOf(r).length(), ind);
			}
		}
	}

	private Span doubled(int n) {
		return lines(row, Math.min(lastLine(), row+Math.max(1, n)-1));
	}

	/** Do an operator on a span. @param amount how many times a shift shifts */
	void apply(char op, Span s, int reg, int amount) throws IOException {
		int r1 = s.r1;
		int r2 = s.r2;
		switch( op ) {
		case 'y': {
			String t = s.line ? slice(r1, 0, r2, len(r2)) : slice(r1, s.c1, r2, s.c2);
			store(reg, t, s.line, false);
			if( s.line ) {
				if( r1 != row ) {
					row = r1;
				}
				clamp();
			} else {
				setCursor(r1, s.c1);
			}
			if( r2-r1 >= 2 ) {
				msg = (r2-r1+1)+" lines yanked";
			}
			break;
		}
		case 'd':
			delete(s, reg);
			break;
		case 'c':
			if( s.line ) {
				String indent = opt.autoIndent ? indentOf(r1) : "";
				store(reg, slice(r1, 0, r2, len(r2)), true, true);
				change(r1, 0, r2, len(r2), indent);
				mode = Mode.INSERT;
				row = r1;
				col = indent.length();
			} else {
				store(reg, slice(r1, s.c1, r2, s.c2), false, true);
				change(r1, s.c1, r2, s.c2, "");
				mode = Mode.INSERT;
				row = r1;
				col = s.c1;
			}
			clamp();
			insertMode(Mode.INSERT, 1, (char)0);
			break;
		case '>':
		case '<': {
			int last = r2;
			for(int r = r1; r <= last; r++) {
				if( len(r) > 0 ) {
					shiftLine(r, (op == '>' ? 1 : -1)*opt.shiftWidth*amount);
				}
			}
			setCursor(r1, firstNonBlank(r1));
			if( last-r1 >= 2 ) {
				msg = (last-r1+1)+" lines "+op+"ed "+amount+" time"+(amount == 1 ? "" : "s");
			}
			break;
		}
		case 'q':
		case 'w': {
			Mark keep = op == 'w' ? mark(row, col) : null;
			int end = format(r1, r2);
			if( keep != null ) {
				setCursor(Math.min(keep.row, lastLine()), keep.col);
				forget(keep);
			} else {
				setCursor(end, firstNonBlank(end));
			}
			break;
		}
		case '=':
			reindent(r1, r2);
			setCursor(r1, firstNonBlank(r1));
			break;
		case '!': {
			String range = r1 == r2 ? "." : r1 == row ? ".,.+"+(r2-r1) : (r1+1)+","+(r2+1);
			if( r1 != row ) {
				setCursor(r1, 0);
			}
			String cmd = readLine(':', range+"!");
			if( cmd != null ) {
				ex.run(cmd);
			}
			break;
		}
		case '?':
		case '~':
		case 'u':
		case 'U': {
			int c1 = s.line ? 0 : s.c1;
			int c2 = s.line ? len(r2) : s.c2;
			String t = slice(r1, c1, r2, c2);
			StringBuilder sb = new StringBuilder(t.length());
			for(int i = 0; i < t.length(); i++) {
				char c = t.charAt(i);
				sb.append(op == '?' ? rot13(c) : op == '~' ? (Character.isUpperCase(c) ? Character.toLowerCase(c) : Character.toUpperCase(c))
						: op == 'u' ? Character.toLowerCase(c) : Character.toUpperCase(c));
			}
			if( !sb.toString().equals(t) ) {
				change(r1, c1, r2, c2, sb.toString());
			}
			setCursor(r1, s.line ? col : c1);
			break;
		}
		default:
			break;
		}
	}

	void delete(Span s, int reg) {
		int r1 = s.r1;
		int r2 = s.r2;
		if( !s.line ) {
			store(reg, slice(r1, s.c1, r2, s.c2), false, true);
			change(r1, s.c1, r2, s.c2, "");
			setCursor(r1, s.c1);
			return;
		}
		store(reg, slice(r1, 0, r2, len(r2)), true, true);
		if( r1 == 0 && r2 == lastLine() ) {
			change(0, 0, r2, len(r2), "");
		} else if( r2 == lastLine() ) {
			change(r1-1, len(r1-1), r2, len(r2), "");
			r1--;
		} else {
			change(r1, 0, r2+1, 0, "");
		}
		setCursor(r1, 0);
		col = firstNonBlank(row);
		want = col;
		if( s.r2-s.r1 >= 2 ) {
			msg = (s.r2-s.r1+1)+" fewer lines";
		}
	}

	/** the width of the blanks a line starts with */
	int indentWidth(int r) {
		String ind = indentOf(r);
		int w = 0;
		for(int i = 0; i < ind.length(); i++) {
			w += ind.charAt(i) == '\t' ? opt.tabStop-w%opt.tabStop : 1;
		}
		return w;
	}

	String indentString(int width) {
		StringBuilder sb = new StringBuilder();
		int w = Math.max(0, width);
		if( !opt.expandTab ) {
			for(int i = 0; i < w/opt.tabStop; i++) {
				sb.append('\t');
			}
			w %= opt.tabStop;
		}
		for(int i = 0; i < w; i++) {
			sb.append(' ');
		}
		return sb.toString();
	}

	/** Make a line's indent wider or narrower by an amount of columns. */
	void shiftLine(int r, int by) {
		int now = indentWidth(r);
		String ind = indentOf(r);
		String wanted = indentString(now+by);
		if( !wanted.equals(ind) ) {
			change(r, 0, r, ind.length(), wanted);
		}
	}

	/** Join n lines starting at r: with a space, or as they are for gJ. */
	void join(int r, int n, boolean spaces) {
		int count = Math.min(n, lines()-r);
		if( count < 2 ) {
			return;
		}
		int at = 0;
		for(int i = 1; i < count; i++) {
			String a = line(r);
			String b = line(r+1);
			int skip = 0;
			String sep = "";
			if( spaces ) {
				while( skip < b.length() && blank(b.charAt(skip)) ) {
					skip++;
				}
				boolean needs = !a.isEmpty() && !blank(a.charAt(a.length()-1)) && skip < b.length() && b.charAt(skip) != ')';
				sep = needs ? " " : "";
			}
			at = a.length();
			change(r, a.length(), r+1, skip, sep);
		}
		setCursor(r, at);
	}

	// ------------------------------------------------------------------ text objects

	private int[] enclosing(int r, int c, char open, char close) {
		int[] p = {r, c};
		int depth = 0;
		while( bwd(p) ) {
			char x = ch(p[0], p[1]);
			if( x == close ) {
				depth++;
			} else if( x == open ) {
				if( depth == 0 ) {
					return p;
				}
				depth--;
			}
		}
		return null;
	}

	Span textObject(boolean inner, int o, int count) throws IOException {
		int n = Math.max(1, count);
		switch( o ) {
		case 'w':
		case 'W':
			return wordObject(inner, o == 'W', n);
		case '"':
		case '\'':
		case '`':
			return quoteObject(inner, (char)o);
		case '(':
		case ')':
		case 'b':
			return bracketObject(inner, '(', ')', n);
		case '{':
		case '}':
		case 'B':
			return bracketObject(inner, '{', '}', n);
		case '[':
		case ']':
			return bracketObject(inner, '[', ']', n);
		case '<':
		case '>':
			return bracketObject(inner, '<', '>', n);
		case 'p':
			return paragraphObject(inner);
		default:
			return null;
		}
	}

	Span charSpan(int r, int c1, int c2) {
		Span s = new Span();
		s.r1 = r;
		s.c1 = c1;
		s.r2 = r;
		s.c2 = c2;
		return s;
	}

	private Span wordObject(boolean inner, boolean big, int n) {
		String l = line(row);
		if( l.isEmpty() ) {
			return null;
		}
		int s = col;
		int k = cls(l.charAt(col), big);
		while( s > 0 && cls(l.charAt(s-1), big) == k ) {
			s--;
		}
		int e = col+1;
		while( e < l.length() && cls(l.charAt(e), big) == k ) {
			e++;
		}
		boolean first = true;
		for(int i = 0; i < n; i++) {
			if( !first ) {
				if( e >= l.length() ) {
					break;
				}
				int k2 = cls(l.charAt(e), big);
				while( e < l.length() && cls(l.charAt(e), big) == k2 ) {
					e++;
				}
			}
			if( !inner ) {
				if( k != 0 || !first ) {
					int e2 = e;
					while( e2 < l.length() && cls(l.charAt(e2), big) == 0 ) {
						e2++;
					}
					if( e2 > e ) {
						e = e2;
					} else if( first ) {
						while( s > 0 && cls(l.charAt(s-1), big) == 0 ) {
							s--;
						}
					}
				} else {
					// on blanks: the blanks and the word after
					while( e < l.length() && cls(l.charAt(e), big) != 0 ) {
						e++;
					}
				}
			}
			first = false;
		}
		return charSpan(row, s, e);
	}

	private Span quoteObject(boolean inner, char q) {
		String l = line(row);
		List<Integer> at = new ArrayList<>();
		for(int i = 0; i < l.length(); i++) {
			if( l.charAt(i) == q && (i == 0 || l.charAt(i-1) != '\\') ) {
				at.add(i);
			}
		}
		for(int i = 0; i+1 < at.size(); i += 2) {
			int a = at.get(i);
			int b = at.get(i+1);
			if( col > b ) {
				continue;
			}
			if( inner ) {
				return charSpan(row, a+1, b);
			}
			int e = b+1;
			int s = a;
			int e2 = e;
			while( e2 < l.length() && blank(l.charAt(e2)) ) {
				e2++;
			}
			if( e2 > e ) {
				e = e2;
			} else {
				while( s > 0 && blank(l.charAt(s-1)) ) {
					s--;
				}
			}
			return charSpan(row, s, e);
		}
		return null;
	}

	private Span bracketObject(boolean inner, char open, char close, int n) {
		int[] s;
		char here = ch(row, col);
		if( here == open ) {
			s = new int[] {row, col};
		} else if( here == close ) {
			s = findMatch(row, col, open, close, false);
		} else {
			s = enclosing(row, col, open, close);
		}
		for(int i = 1; s != null && i < n; i++) {
			s = enclosing(s[0], s[1], open, close);
		}
		if( s == null ) {
			return null;
		}
		int[] e = findMatch(s[0], s[1], open, close, true);
		if( e == null ) {
			return null;
		}
		Span sp = new Span();
		if( !inner ) {
			sp.r1 = s[0];
			sp.c1 = s[1];
			sp.r2 = e[0];
			sp.c2 = e[1]+1;
			return sp;
		}
		sp.r1 = s[0];
		sp.c1 = s[1]+1;
		sp.r2 = e[0];
		sp.c2 = e[1];
		if( sp.r2 > sp.r1 && sp.c1 >= len(sp.r1) && line(sp.r2).substring(0, sp.c2).trim().isEmpty() ) {
			// the brackets are on lines of their own: the lines between
			if( sp.r2-1 < sp.r1+1 ) {
				return null;
			}
			return lines(sp.r1+1, sp.r2-1);
		}
		return sp;
	}

	private Span paragraphObject(boolean inner) {
		boolean blankPara = len(row) == 0;
		int a = row;
		int b = row;
		while( a > 0 && (len(a-1) == 0) == blankPara ) {
			a--;
		}
		while( b < lastLine() && (len(b+1) == 0) == blankPara ) {
			b++;
		}
		if( !inner ) {
			if( b < lastLine() ) {
				boolean next = len(b+1) == 0;
				b++;
				while( b < lastLine() && (len(b+1) == 0) == next ) {
					b++;
				}
			} else {
				while( a > 0 && (len(a-1) == 0) != blankPara ) {
					a--;
				}
				boolean prev = a > 0 && len(a-1) == 0;
				if( prev ) {
					a--;
					while( a > 0 && len(a-1) == 0 ) {
						a--;
					}
				}
			}
		}
		return lines(a, b);
	}

	// ------------------------------------------------------------------ put

	void put(int regName, int count, boolean after, boolean cursorAfter) {
		Reg r = reg(regName);
		if( r == null || r.text.isEmpty() && !r.line ) {
			error("E353: Nothing in register "+(regName == 0 ? "\"" : String.valueOf((char)regName)));
			return;
		}
		int n = Math.max(1, count);
		if( r.block ) {
			block.put(r, n, after);
			return;
		}
		if( r.line ) {
			StringBuilder rows = new StringBuilder();
			for(int i = 0; i < n; i++) {
				if( i > 0 ) {
					rows.append('\n');
				}
				rows.append(r.text);
			}
			int lines = 1;
			for(int i = rows.indexOf("\n"); i >= 0; i = rows.indexOf("\n", i+1)) {
				lines++;
			}
			int at;
			if( after ) {
				insertText(row, len(row), "\n"+rows);
				at = row+1;
			} else {
				insertText(row, 0, rows+"\n");
				at = row;
			}
			if( cursorAfter ) {
				setCursor(Math.min(lastLine(), at+lines), 0);
			} else {
				setCursor(at, firstNonBlank(at));
			}
			if( lines >= 3 ) {
				msg = lines+" more lines";
			}
			return;
		}
		StringBuilder sb = new StringBuilder();
		for(int i = 0; i < n; i++) {
			sb.append(r.text);
		}
		String t = sb.toString();
		int c = after && len(row) > 0 ? col+1 : col;
		insertText(row, c, t);
		boolean multi = t.indexOf('\n') >= 0;
		if( cursorAfter ) {
			int nl = t.lastIndexOf('\n');
			int er = row+(int)t.chars().filter(x->x == '\n').count();
			int ec = nl < 0 ? c+t.length() : t.length()-nl-1;
			row = er;
			mode = Mode.INSERT;
			col = ec;
			clamp();
			mode = Mode.NORMAL;
			clamp();
			want = col;
		} else if( multi ) {
			setCursor(row, c);
		} else {
			setCursor(row, c+t.length()-1);
		}
	}

	// ------------------------------------------------------------------ insert mode

	/** the indent for a line made after text up to a column of a line: the line's, and more after a { with smartindent */
	String newIndent(int r, int upTo) {
		if( !opt.autoIndent ) {
			return "";
		}
		String ind = indentOf(r);
		if( opt.smartIndent && line(r).substring(0, Math.min(upTo, len(r))).trim().endsWith("{") ) {
			return indentString(indentWidth(r)+opt.shiftWidth);
		}
		return ind;
	}

	/** textwidth: a line that got wider than it is broken at the last blank that leaves it within it */
	private void wrapLine() {
		String l = line(row);
		if( displayCol(l, col) <= opt.textWidth ) {
			return;
		}
		int first = indentOf(row).length();
		// the blanks to break at: the last run that leaves the line within the width, else the first run (a word wider than the line)
		int bs = -1;
		int be = -1;
		for(int i = Math.min(col, l.length())-1; i > first; i--) {
			if( !blank(l.charAt(i)) ) {
				continue;
			}
			int s = i;
			while( s > first && blank(l.charAt(s-1)) ) {
				s--;
			}
			int e = i+1;
			while( e < l.length() && blank(l.charAt(e)) ) {
				e++;
			}
			if( s > first ) {
				bs = s;
				be = e;
				if( displayCol(l, s) <= opt.textWidth ) {
					break;
				}
			}
			i = s;
		}
		if( bs < 0 ) {
			return;
		}
		String ind = opt.autoIndent ? indentOf(row) : "";
		change(row, bs, row, be, "\n"+ind);
		col = ind.length()+Math.max(0, col-be);
		row++;
	}

	/** the words of the text that begin with a prefix and are not the prefix, nearest first (after the cursor, or before it, round the ends) */
	private List<String> completions(String prefix, int start, boolean forward) {
		java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
		int n = lines();
		for(int i = 0; i <= n; i++) {
			int r = forward ? (row+i)%n : ((row-i)%n+n)%n;
			String l = line(r);
			List<String> words = new ArrayList<>();
			int p = 0;
			while( p < l.length() ) {
				if( cls(l.charAt(p), false) != 1 ) {
					p++;
					continue;
				}
				int e = p;
				while( e < l.length() && cls(l.charAt(e), false) == 1 ) {
					e++;
				}
				boolean here = r == row && p == start;
				boolean side = i == 0 ? (forward ? p >= col : e <= start) : i == n ? (forward ? p < start : p >= col) : true;
				if( !here && side && e-p > prefix.length() && l.startsWith(prefix, p) ) {
					words.add(l.substring(p, e));
				}
				p = e;
			}
			if( !forward ) {
				java.util.Collections.reverse(words);
			}
			out.addAll(words);
		}
		return new ArrayList<>(out);
	}

	private void typeChar(char c, StringBuilder typed) {
		if( c == '\n' ) {
			String ind = newIndent(row, col);
			if( opt.autoIndent && len(row) > 0 && line(row).trim().isEmpty() && col == len(row) ) {
				// a line with nothing but the automatic indent loses it
				change(row, 0, row, len(row), "");
				col = 0;
			}
			insertText(row, col, "\n"+ind);
			row++;
			col = ind.length();
		} else {
			if( c == '}' && opt.autoIndent && opt.smartIndent && line(row).substring(0, Math.min(col, len(row))).trim().isEmpty() && col > 0 ) {
				String ind = indentString(indentWidth(row)-opt.shiftWidth);
				change(row, 0, row, col, ind);
				col = ind.length();
			}
			insertText(row, col, String.valueOf(c));
			col++;
			if( opt.textWidth > 0 && !blank(c) ) {
				wrapLine();
			}
		}
		typed.append(c);
	}

	/**
	 * Type until Esc. The cursor is where the text goes.
	 * @param count the text is typed this many times in all
	 * @param open o or O when the insert opened a line, so that a count makes lines
	 */
	void insertMode(Mode m, int count, char open) throws IOException {
		mode = m;
		StringBuilder typed = new StringBuilder();
		boolean repeatable = true;
		java.util.ArrayDeque<String> replaced = new java.util.ArrayDeque<>();
		int startRow = row;
		int startCol = col;
		try {
			boolean completing = false;
			List<String> found = null;
			int foundAt = -1;
			int wordStart = 0;
			String prefix = "";
			int firstKey = 0;
			for(;;) {
				int k = key();
				boolean wasCompleting = completing;
				completing = false;
				if( m == Mode.INSERT && maps.hasAbbreviations() && (k == Keys.ESC || k == 3 || k == Keys.CR || k == 10 || k == Keys.TAB
						|| k >= 32 && k < 0x10000 && k != 127 && cls((char)k, false) != 1) ) {
					String l = line(row);
					int st = Math.min(col, l.length());
					while( st > 0 && cls(l.charAt(st-1), false) == 1 ) {
						st--;
					}
					String rhs = st < col ? maps.abbreviation(l.substring(st, col)) : null;
					if( rhs != null ) {
						int old = col-st;
						change(row, st, row, col, rhs);
						col = st+rhs.length();
						if( typed.length() >= old ) {
							typed.setLength(typed.length()-old);
							typed.append(rhs);
						} else {
							repeatable = false;
						}
					}
				}
				if( k == Keys.ESC || k == 3 ) {
					break;
				}
				if( k == Keys.NUL ) {
					String t = lastInserted;
					for(int i = 0; i < t.length(); i++) {
						typeChar(t.charAt(i), typed);
					}
					break;
				}
				if( k == 1 ) {
					String t = lastInserted;
					for(int i = 0; i < t.length(); i++) {
						typeChar(t.charAt(i), typed);
					}
				} else if( k == 25 || k == 5 ) {
					int other = k == 25 ? row-1 : row+1;
					if( other >= 0 && other <= lastLine() ) {
						String ol = line(other);
						int at = block.indexAt(ol, displayCol(line(row), col));
						if( at < ol.length() ) {
							typeChar(ol.charAt(at), typed);
						}
					}
				} else if( k == 15 ) {
					boolean atEnd = len(row) > 0 && col >= len(row);
					List<Integer> outer = rec;
					Mode inner = mode;
					mode = Mode.NORMAL;
					if( atEnd ) {
						col = len(row)-1;
					}
					int r0 = row;
					int c0 = col;
					try {
						normalCommand();
					} finally {
						rec = outer;
						noDot = true;
						if( mode == Mode.NORMAL ) {
							if( want == Integer.MAX_VALUE || atEnd && row == r0 && col == c0 ) {
								col = len(row);
							} else if( col < len(row) || len(row) == 0 ) {
								col = Math.min(col, len(row));
							}
							mode = inner;
						}
					}
					repeatable = false;
				} else if( k == 14 || k == 16 ) {
					if( !wasCompleting ) {
						String l = line(row);
						wordStart = col;
						while( wordStart > 0 && cls(l.charAt(wordStart-1), false) == 1 ) {
							wordStart--;
						}
						prefix = l.substring(wordStart, col);
						found = prefix.isEmpty() ? new ArrayList<>() : completions(prefix, wordStart, k == 14);
						foundAt = -1;
						firstKey = k;
					}
					if( found != null && !found.isEmpty() ) {
						foundAt = foundAt+(k == firstKey ? 1 : -1);
						int size = found.size()+1;
						foundAt = ((foundAt+1)%size+size)%size-1;
						String word = foundAt < 0 ? prefix : found.get(foundAt);
						int old = col-wordStart;
						change(row, wordStart, row, col, word);
						col = wordStart+word.length();
						if( typed.length() >= old ) {
							typed.setLength(typed.length()-old);
							typed.append(word);
						} else {
							repeatable = false;
						}
						completing = true;
					}
				} else if( k == Keys.CR || k == 10 ) {
					typeChar('\n', typed);
				} else if( k == Keys.BS || k == 8 ) {
					if( m == Mode.REPLACE && !replaced.isEmpty() ) {
						String old = replaced.pop();
						col--;
						change(row, col, row, col+1, old);
						if( typed.length() > 0 ) {
							typed.setLength(typed.length()-1);
						}
					} else if( m == Mode.REPLACE ) {
						if( col > 0 ) {
							col--;
						}
					} else if( col > 0 ) {
						change(row, col-1, row, col, "");
						col--;
						if( typed.length() > 0 ) {
							typed.setLength(typed.length()-1);
						} else {
							repeatable = false;
						}
					} else if( row > 0 ) {
						int c = len(row-1);
						change(row-1, c, row, 0, "");
						row--;
						col = c;
						if( typed.length() > 0 ) {
							typed.setLength(typed.length()-1);
						} else {
							repeatable = false;
						}
					}
				} else if( k == Keys.DELETE ) {
					if( col < len(row) ) {
						change(row, col, row, col+1, "");
					} else if( row < lastLine() ) {
						change(row, col, row+1, 0, "");
					}
					repeatable = false;
				} else if( k == 23 ) {
					int e = col;
					String l = line(row);
					while( e > 0 && blank(l.charAt(e-1)) ) {
						e--;
					}
					if( e > 0 ) {
						int kind = cls(l.charAt(e-1), false);
						while( e > 0 && cls(l.charAt(e-1), false) == kind ) {
							e--;
						}
					}
					if( e < col ) {
						change(row, e, row, col, "");
						col = e;
					}
					repeatable = false;
				} else if( k == 21 ) {
					int e = row == startRow && col > startCol ? startCol : 0;
					if( e < col ) {
						change(row, e, row, col, "");
						col = e;
					}
					repeatable = false;
				} else if( k == Keys.TAB ) {
					if( opt.expandTab ) {
						int w = displayCol(line(row), col);
						int n = opt.tabStop-w%opt.tabStop;
						for(int i = 0; i < n; i++) {
							typeChar(' ', typed);
						}
					} else {
						typeChar('\t', typed);
					}
				} else if( k == 20 || k == 4 ) {
					int before = indentOf(row).length();
					shiftLine(row, (k == 20 ? 1 : -1)*opt.shiftWidth);
					col = Math.max(0, col+indentOf(row).length()-before);
					repeatable = false;
				} else if( k == 22 ) {
					int lit = key();
					if( lit < 0x10000 ) {
						typeChar(lit == Keys.CR ? '\r' : (char)lit, typed);
					}
				} else if( k == 18 ) {
					Reg g = reg(key());
					if( g != null ) {
						String t = g.text+(g.line ? "\n" : "");
						for(int i = 0; i < t.length(); i++) {
							typeChar(t.charAt(i), typed);
						}
					}
				} else if( k == Keys.LEFT ) {
					col = Math.max(0, col-1);
					repeatable = false;
				} else if( k == Keys.RIGHT ) {
					col = Math.min(len(row), col+1);
					repeatable = false;
				} else if( k == Keys.UP ) {
					if( row > 0 ) {
						row--;
						col = Math.min(col, len(row));
					}
					repeatable = false;
				} else if( k == Keys.DOWN ) {
					if( row < lastLine() ) {
						row++;
						col = Math.min(col, len(row));
					}
					repeatable = false;
				} else if( k == Keys.HOME ) {
					col = 0;
					repeatable = false;
				} else if( k == Keys.END ) {
					col = len(row);
					repeatable = false;
				} else if( k >= 32 && k < 0x10000 && k != 127 ) {
					if( m == Mode.REPLACE ) {
						if( col < len(row) ) {
							replaced.push(String.valueOf(line(row).charAt(col)));
							change(row, col, row, col+1, String.valueOf((char)k));
							col++;
							typed.append((char)k);
						} else {
							replaced.push("");
							typeChar((char)k, typed);
						}
					} else {
						typeChar((char)k, typed);
					}
				}
			}
		} catch( Abort a ) {
			finishInsert(m, count, open, typed, repeatable);
			throw a;
		}
		finishInsert(m, count, open, typed, repeatable);
	}

	private void finishInsert(Mode m, int count, char open, StringBuilder typed, boolean repeatable) {
		if( count > 1 && repeatable && typed.length() > 0 ) {
			String t = typed.toString();
			for(int i = 1; i < count; i++) {
				if( open != 0 ) {
					typeChar('\n', new StringBuilder());
					// the new line is a line of its own: no indent of the line before is typed again
				}
				for(int j = 0; j < t.length(); j++) {
					typeChar(t.charAt(j), new StringBuilder());
				}
			}
		}
		if( opt.autoIndent && open != 0 && typed.length() == 0 && len(row) > 0 && line(row).trim().isEmpty() ) {
			change(row, 0, row, len(row), "");
			col = 0;
		}
		lastInserted = typed.toString();
		touch('^', row, col);
		mode = Mode.NORMAL;
		if( col > 0 ) {
			col--;
		}
		clamp();
		want = col;
	}

	int displayCol(String l, int c) {
		int w = 0;
		for(int i = 0; i < Math.min(c, l.length()); i++) {
			w += l.charAt(i) == '\t' ? opt.tabStop-w%opt.tabStop : 1;
		}
		return w;
	}

	private void startInsert(char kind, int n) throws IOException {
		Mode m = Mode.INSERT;
		char open = 0;
		switch( kind ) {
		case 'a':
			mode = Mode.INSERT;
			col = len(row) > 0 ? col+1 : 0;
			break;
		case 'I': {
			int i = 0;
			while( i < len(row) && blank(line(row).charAt(i)) ) {
				i++;
			}
			col = i;
			break;
		}
		case 'g':
			col = 0;
			break;
		case 'A':
			col = len(row);
			break;
		case 'o': {
			String ind = newIndent(row, len(row));
			insertText(row, len(row), "\n"+ind);
			row++;
			col = ind.length();
			open = 'o';
			break;
		}
		case 'O': {
			String ind = opt.autoIndent ? indentOf(row) : "";
			insertText(row, 0, ind+"\n");
			col = ind.length();
			open = 'O';
			break;
		}
		case 'R':
			m = Mode.REPLACE;
			break;
		default:
			break;
		}
		mode = m;
		clamp();
		insertMode(m, n, open);
	}

	// ------------------------------------------------------------------ normal mode

	private boolean noDot;

	private void normalCommand() throws IOException {
		rec = null;
		cmdStart = true;
		int k = key();
		msg = "";
		int reg = 0;
		int count = 0;
		boolean has = false;
		for(;;) {
			if( k == '"' ) {
				reg = key();
				k = key();
			} else if( k >= '1' && k <= '9' || k == '0' && has ) {
				count = count*10+(k-'0');
				has = true;
				k = key();
			} else {
				break;
			}
		}
		if( !replaying ) {
			rec = new ArrayList<>();
			rec.add(k);
		}
		int before = modCount;
		noDot = false;
		doc.beginGroup();
		try {
			doNormal(k, reg, count, has);
		} finally {
			doc.endGroup();
			if( !replaying && !noDot && modCount != before && rec != null && mode == Mode.NORMAL ) {
				last = new Last(reg, count, has, new ArrayList<>(rec));
			}
			rec = null;
			if( mode == Mode.NORMAL ) {
				clamp();
			}
		}
	}

	private void moveTo(Mv m, int k) {
		boolean jump = k == 'G' || k == '/' || k == '?' || k == 'n' || k == 'N' || k == '*' || k == '#' || k == '%'
				|| k == '\'' || k == '`' || k == 'H' || k == 'M' || k == 'L' || k == '{' || k == '}' || k == 'g' && m.line;
		if( jump ) {
			jumped();
		}
		row = m.r;
		col = m.c;
		clamp();
		boolean vertical = k == 'j' || k == 'k' || k == Keys.UP || k == Keys.DOWN || k == 10 || k == 14 || k == 16;
		if( k == '$' || k == Keys.END ) {
			want = Integer.MAX_VALUE;
		} else if( !vertical ) {
			want = col;
		}
	}

	/** z commands that move the view: the cursor's line to the middle, top or bottom of the screen */
	private void zCommand(int sub, boolean has, int n) {
		if( has && (sub == Keys.CR || sub == '.' || sub == '-') ) {
			row = Math.min(lastLine(), n-1);
		}
		switch( sub ) {
		case 't':
		case Keys.CR:
			top = row;
			break;
		case 'z':
		case '.':
			top = Math.max(0, row-(height-1)/2);
			break;
		case 'b':
		case '-':
			top = Math.max(0, row-height+1);
			break;
		default:
			error("z"+(sub < ' ' || sub >= 0x10000 ? "" : String.valueOf((char)sub))+" is not supported");
			return;
		}
		if( sub == Keys.CR || sub == '.' || sub == '-' ) {
			col = firstNonBlank(row);
		}
		clamp();
		want = col;
	}

	private void scroll(int k, int n) {
		int page = Math.max(1, height-2);
		switch( k ) {
		case 6:
		case Keys.PAGE_DOWN:
			top = Math.min(lastLine(), top+page*n);
			row = Math.max(row, top);
			col = firstNonBlank(row);
			break;
		case 2:
		case Keys.PAGE_UP:
			top = Math.max(0, top-page*n);
			row = Math.min(row, top+height-1);
			col = firstNonBlank(row);
			break;
		case 4: {
			int half = Math.max(1, height/2);
			top = Math.min(Math.max(0, lastLine()-height+1), top+half);
			row = Math.min(lastLine(), row+half);
			col = firstNonBlank(row);
			break;
		}
		case 21: {
			int half = Math.max(1, height/2);
			top = Math.max(0, top-half);
			row = Math.max(0, row-half);
			col = firstNonBlank(row);
			break;
		}
		case 5:
			top = Math.min(lastLine(), top+n);
			row = Math.max(row, top);
			break;
		default:
			top = Math.max(0, top-n);
			row = Math.min(row, top+height-1);
			break;
		}
		clamp();
		want = col;
	}

	private void increment(int by) {
		String l = line(row);
		Matcher m = Pattern.compile("\\d+").matcher(l);
		while( m.find() ) {
			if( m.end() <= col ) {
				continue;
			}
			int s = m.start();
			boolean neg = s > 0 && l.charAt(s-1) == '-';
			try {
				long v = Long.parseLong(m.group());
				v = (neg ? -v : v)+by;
				int from = neg ? s-1 : s;
				String t = Long.toString(v);
				change(row, from, row, m.end(), t);
				setCursor(row, from+t.length()-1);
			} catch( NumberFormatException e ) {
				error("number too big");
			}
			return;
		}
	}

	private void undo(int n, boolean redo) {
		boolean did = false;
		int[] at = null;
		for(int i = 0; i < n; i++) {
			int[] p = redo ? doc.redoPoint() : doc.undoPoint();
			if( p == null ) {
				break;
			}
			at = p;
			did = redo ? doc.redo() : doc.undo();
		}
		if( !did ) {
			msg = redo ? "Already at newest change" : "Already at oldest change";
			return;
		}
		for(Mark m : marks) {
			m.row = Math.min(m.row, lastLine());
		}
		setCursor(at[0], at[1]);
	}

	private void doNormal(int k, int reg, int count, boolean has) throws IOException {
		int n = has ? Math.max(1, count) : 1;
		switch( k ) {
		case Keys.ESC:
		case 3:
		case 12:
			return;
		case 'i':
		case 'a':
		case 'I':
		case 'A':
		case 'o':
		case 'O':
		case 'R':
			startInsert((char)k, n);
			return;
		case 'x':
		case Keys.DELETE: {
			if( len(row) == 0 ) {
				return;
			}
			Span s = charSpan(row, col, Math.min(len(row), col+n));
			delete(s, reg);
			return;
		}
		case 'X': {
			if( col == 0 ) {
				return;
			}
			delete(charSpan(row, Math.max(0, col-n), col), reg);
			return;
		}
		case 'D':
		case 'C': {
			int r2 = Math.min(lastLine(), row+n-1);
			Span s = new Span();
			s.r1 = row;
			s.c1 = col;
			s.r2 = r2;
			s.c2 = len(r2);
			if( k == 'D' ) {
				delete(s, reg);
			} else {
				apply('c', s, reg, 1);
			}
			return;
		}
		case 's': {
			if( len(row) == 0 ) {
				startInsert('i', 1);
				return;
			}
			apply('c', charSpan(row, col, Math.min(len(row), col+n)), reg, 1);
			return;
		}
		case 'S':
			apply('c', doubled(n), reg, 1);
			return;
		case 'Y':
			apply('y', doubled(n), reg, 1);
			return;
		case 'd':
		case 'c':
		case 'y':
		case '<':
		case '>':
		case '=':
		case '!':
			operator((char)k, false, reg, count, has);
			return;
		case 'J':
			join(row, Math.max(2, n), true);
			return;
		case 'p':
		case 'P':
			put(reg, n, k == 'p', false);
			return;
		case 'u':
			noDot = true;
			undo(n, false);
			return;
		case 18:
			noDot = true;
			undo(n, true);
			return;
		case '.': {
			noDot = true;
			Last l = last;
			if( l == null ) {
				return;
			}
			ArrayDeque<Integer> saved = replay;
			replay = new ArrayDeque<>(l.keys);
			replaying = true;
			try {
				int k2 = key();
				if( l.visual != null ) {
					select(l);
					doVisual(k2, l.reg, l.count, l.hasCount, l.hasCount ? Math.max(1, l.count) : 1);
					if( mode != Mode.NORMAL ) {
						leaveVisual();
					}
				} else {
					doNormal(k2, l.reg, has ? count : l.count, has || l.hasCount);
				}
			} finally {
				replay = saved;
				replaying = false;
			}
			return;
		}
		case 'r': {
			int c = key();
			if( c == Keys.ESC || c >= 0x10000 || len(row)-col < n ) {
				return;
			}
			if( c == Keys.CR ) {
				change(row, col, row, col+n, "\n"+(opt.autoIndent ? indentOf(row) : ""));
				setCursor(row+1, 0);
				return;
			}
			StringBuilder sb = new StringBuilder();
			for(int i = 0; i < n; i++) {
				sb.append((char)c);
			}
			change(row, col, row, col+n, sb.toString());
			setCursor(row, col+n-1);
			return;
		}
		case '~': {
			if( opt.tildeOp ) {
				operator('~', false, reg, count, has);
				return;
			}
			if( len(row) == 0 ) {
				return;
			}
			int e = Math.min(len(row), col+n);
			apply('~', charSpan(row, col, e), reg, 1);
			setCursor(row, e);
			return;
		}
		case 'v':
			mode = Mode.VISUAL;
			anchorR = row;
			anchorC = col;
			return;
		case 'V':
			mode = Mode.VISUAL_LINE;
			anchorR = row;
			anchorC = col;
			return;
		case 22:
			mode = Mode.VISUAL_BLOCK;
			anchorR = row;
			anchorC = col;
			return;
		case ':': {
			noDot = true;
			String cmd = readLine(':', has ? ".,.+"+(n-1) : "");
			if( cmd != null ) {
				ex.run(cmd);
			}
			return;
		}
		case '&':
			noDot = true;
			ex.run("s");
			return;
		case 'm': {
			int name = key();
			if( name >= 'a' && name <= 'z' || name >= 'A' && name <= 'Z' ) {
				setMark((char)name);
			} else if( name == '\'' || name == '`' ) {
				jumped();
			}
			return;
		}
		case 'q':
			noDot = true;
			if( macro != null ) {
				macro.remove(macro.size()-1);
				StringBuilder sb = new StringBuilder();
				for(int x : macro) {
					sb.append(x == Keys.CR ? '\n' : Keys.encode(x));
				}
				store(macroReg, sb.toString(), false, false);
				macro = null;
				return;
			}
			{
				int name = key();
				if( Character.isLetterOrDigit(name) ) {
					macroReg = name;
					macro = new ArrayList<>();
				}
			}
			return;
		case '@': {
			noDot = true;
			int name = key();
			if( name == '@' ) {
				name = lastMacro;
			}
			if( name == ':' ) {
				for(int i = 0; i < n; i++) {
					ex.repeat();
				}
				return;
			}
			Reg r = reg(name);
			if( r == null ) {
				error("E748: No previously used register");
				return;
			}
			lastMacro = name;
			List<Integer> keys = keysOf(r);
			for(int i = 0; i < n; i++) {
				for(int j = keys.size()-1; j >= 0; j--) {
					replay.addFirst(keys.get(j));
				}
			}
			return;
		}
		case 'Z': {
			int z = key();
			noDot = true;
			if( z == 'Z' ) {
				ex.run("x");
			} else if( z == 'Q' ) {
				ex.run("q!");
			}
			return;
		}
		case 1:
		case 24:
			increment((k == 1 ? 1 : -1)*n);
			return;
		case 6:
		case 2:
		case 4:
		case 21:
		case 5:
		case 25:
		case Keys.PAGE_UP:
		case Keys.PAGE_DOWN:
			scroll(k, n);
			return;
		case 7:
			noDot = true;
			msg = "\""+stored.file().getName()+"\""+(doc.isClean() ? "" : " [Modified]")+" "+lines()+" line"+(lines() == 1 ? "" : "s")
				+" --"+(100*(row+1)/lines())+"%--";
			return;
		case 15:
			noDot = true;
			jumpBy(-n);
			return;
		case Keys.TAB:
			noDot = true;
			jumpBy(n);
			return;
		case 'z': {
			noDot = true;
			zCommand(key(), has, n);
			return;
		}
		case 'g': {
			int sub = key();
			switch( sub ) {
			case 'v': {
				noDot = true;
				Mark a = named.get('<');
				Mark b = named.get('>');
				if( a == null || b == null || a.gone || b.gone || lastVisual == null ) {
					error("E20: Mark not set");
					return;
				}
				mode = lastVisual;
				anchorR = Math.min(a.row, lastLine());
				anchorC = a.col;
				row = Math.min(b.row, lastLine());
				col = b.col;
				clamp();
				return;
			}
			case 'i': {
				Mark m = named.get('^');
				if( m != null && !m.gone ) {
					row = Math.min(m.row, lastLine());
					col = Math.min(m.col, len(row));
				}
				startInsert('i', n);
				return;
			}
			case ';':
			case ',':
				noDot = true;
				changeBy(sub == ';' ? -n : n);
				return;
			case 'a': {
				noDot = true;
				if( len(row) == 0 ) {
					msg = "NUL";
				} else {
					char c = line(row).charAt(col);
					msg = "<"+(c < ' ' ? "^"+(char)(c+64) : String.valueOf(c))+">  "+(int)c+",  Hex "+String.format("%02x", (int)c)+",  Oct "+String.format("%03o", (int)c);
				}
				return;
			}
			case '~':
			case 'u':
			case 'U':
			case 'q':
			case 'w':
			case '?':
				operator((char)sub, true, reg, count, has);
				return;
			case 'J':
				join(row, Math.max(2, n), false);
				return;
			case 'p':
			case 'P':
				put(reg, n, sub == 'p', true);
				return;
			case 'I':
				startInsert('g', n);
				return;
			default: {
				Mv m = gMotion(sub, count, has, false, (char)0, false);
				if( m != null ) {
					moveTo(m, 'g');
				}
				return;
			}
			}
		}
		default: {
			noDot = true;
			Mv m = readMotion(k, count, has, false, (char)0, false);
			if( m != null ) {
				moveTo(m, k);
			}
			return;
		}
		}
	}

	// ------------------------------------------------------------------ visual mode

	/** select from the cursor as much as a change on a selection did, to do it again */
	private void select(Last l) {
		mode = l.visual;
		anchorR = row;
		anchorC = col;
		int r = Math.min(row+l.lines, lastLine());
		if( l.visual == Mode.VISUAL_BLOCK ) {
			int from = displayCol(line(row), col);
			row = r;
			if( l.cols == Integer.MAX_VALUE ) {
				want = l.cols;
				col = Math.max(0, len(r)-1);
			} else {
				col = Math.min(block.indexAt(line(r), from+l.cols), Math.max(0, len(r)-1));
			}
			return;
		}
		int c;
		if( l.visual == Mode.VISUAL_LINE ) {
			c = col;
		} else if( l.lines == 0 ) {
			c = col+l.cols;
		} else {
			c = l.cols;
		}
		row = r;
		col = c == Integer.MAX_VALUE ? Math.max(0, len(r)-1) : Math.min(c, Math.max(0, len(r)-1));
		if( c == Integer.MAX_VALUE ) {
			want = c;
		}
	}

	/** what is selected, as something an operator works on */
	private Span visualSpan() {
		int[] s = selection();
		Span sp = new Span();
		sp.r1 = s[0];
		sp.r2 = s[2];
		if( mode == Mode.VISUAL_LINE || mode == Mode.VISUAL_BLOCK ) {
			sp.line = true;
			return sp;
		}
		sp.c1 = Math.min(s[1], len(s[0]));
		int end = s[3]+1;
		if( end > len(s[2]) ) {
			if( s[2] < lastLine() && (want == Integer.MAX_VALUE || len(s[2]) == 0 || s[3] >= len(s[2]) ) && s[3] >= len(s[2])-1 ) {
				sp.r2 = s[2]+1;
				sp.c2 = 0;
				return sp;
			}
			end = len(s[2]);
		}
		sp.c2 = end;
		return sp;
	}

	void leaveVisual() {
		int[] s = selection();
		if( s != null ) {
			lastVisual = mode;
			for(char c : new char[] {'<', '>'}) {
				Mark old = named.get(c);
				if( old != null ) {
					forget(old);
				}
			}
			named.put('<', mark(s[0], s[1]));
			named.put('>', mark(s[2], s[3] == Integer.MAX_VALUE ? 0 : s[3]));
		}
		mode = Mode.NORMAL;
	}

	private void visualCommand() throws IOException {
		cmdStart = true;
		int k = key();
		msg = "";
		int reg = 0;
		int count = 0;
		boolean has = false;
		for(;;) {
			if( k == '"' ) {
				reg = key();
				k = key();
			} else if( k >= '1' && k <= '9' || k == '0' && has ) {
				count = count*10+(k-'0');
				has = true;
				k = key();
			} else {
				break;
			}
		}
		int n = has ? Math.max(1, count) : 1;
		int[] sel = selection();
		Mode was = mode;
		Block.Rect rect = was == Mode.VISUAL_BLOCK ? block.rect() : null;
		if( !replaying ) {
			rec = new ArrayList<>();
			rec.add(k);
		}
		int before = modCount;
		doc.beginGroup();
		try {
			doVisual(k, reg, count, has, n);
		} finally {
			doc.endGroup();
			// what a change on a selection did is done again by . on the same amount of text from the cursor
			if( !replaying && k != ':' && modCount != before && rec != null && mode == Mode.NORMAL && sel != null ) {
				int lines = sel[2]-sel[0];
				int cols = rect != null ? (rect.dollar ? Integer.MAX_VALUE : rect.right-rect.left) : lines == 0 ? sel[3]-sel[1] : sel[3];
				last = new Last(reg, count, has, new ArrayList<>(rec), was, lines, cols);
			}
			rec = null;
			if( mode == Mode.NORMAL ) {
				clamp();
			}
		}
	}

	private void doVisual(int k, int reg, int count, boolean has, int n) throws IOException {
		if( mode == Mode.VISUAL_BLOCK && block.handle(k, reg) ) {
			return;
		}
		switch( k ) {
		case Keys.ESC:
		case 3:
			leaveVisual();
			return;
		case 'v':
			if( mode == Mode.VISUAL ) {
				leaveVisual();
			} else {
				mode = Mode.VISUAL;
			}
			return;
		case 'V':
			if( mode == Mode.VISUAL_LINE ) {
				leaveVisual();
			} else {
				mode = Mode.VISUAL_LINE;
			}
			return;
		case 'o':
		case 'O': {
			int r = anchorR;
			int c = anchorC;
			anchorR = row;
			anchorC = col;
			row = r;
			col = c;
			clamp();
			return;
		}
		case 'i':
		case 'a': {
			Span s = textObject(k == 'i', key(), n);
			if( s != null ) {
				if( s.line ) {
					mode = Mode.VISUAL_LINE;
					anchorR = s.r1;
					anchorC = 0;
					row = s.r2;
					col = 0;
				} else {
					anchorR = s.r1;
					anchorC = s.c1;
					row = s.r2;
					col = Math.max(0, s.c2-1);
				}
				clamp();
			}
			return;
		}
		case 'd':
		case 'x':
		case Keys.DELETE:
		case 'X':
		case 'D': {
			Span s = visualSpan();
			if( k == 'X' || k == 'D' ) {
				s = lines(s.r1, s.r2);
			}
			leaveVisual();
			delete(s, reg);
			return;
		}
		case 'y':
		case 'Y': {
			Span s = visualSpan();
			if( k == 'Y' ) {
				s = lines(s.r1, s.r2);
			}
			leaveVisual();
			apply('y', s, reg, 1);
			if( !s.line ) {
				setCursor(s.r1, s.c1);
			} else {
				setCursor(s.r1, col);
			}
			return;
		}
		case 'c':
		case 's':
		case 'C':
		case 'S':
		case 'R': {
			Span s = visualSpan();
			if( k == 'C' || k == 'S' || k == 'R' ) {
				s = lines(s.r1, s.r2);
			}
			leaveVisual();
			apply('c', s, reg, 1);
			return;
		}
		case '>':
		case '<': {
			Span s = visualSpan();
			leaveVisual();
			apply((char)k, lines(s.r1, s.r2), reg, n);
			return;
		}
		case '=': {
			Span s = visualSpan();
			leaveVisual();
			apply('=', lines(s.r1, s.r2), reg, 1);
			return;
		}
		case '!': {
			leaveVisual();
			String cmd = readLine(':', "'<,'>!");
			if( cmd != null ) {
				ex.run(cmd);
			}
			return;
		}
		case '~':
		case 'u':
		case 'U': {
			Span s = visualSpan();
			leaveVisual();
			apply(k == '~' ? '~' : (char)k, s, reg, 1);
			return;
		}
		case 'J': {
			Span s = visualSpan();
			leaveVisual();
			join(s.r1, Math.max(2, s.r2-s.r1+1), true);
			return;
		}
		case 'r': {
			int c = key();
			if( c == Keys.ESC || c >= 0x10000 ) {
				return;
			}
			Span s = visualSpan();
			leaveVisual();
			int c1 = s.line ? 0 : s.c1;
			int c2 = s.line ? len(s.r2) : s.c2;
			String t = slice(s.r1, c1, s.r2, c2);
			StringBuilder sb = new StringBuilder();
			for(int i = 0; i < t.length(); i++) {
				sb.append(t.charAt(i) == '\n' ? '\n' : (char)c);
			}
			change(s.r1, c1, s.r2, c2, sb.toString());
			setCursor(s.r1, c1);
			return;
		}
		case 'p':
		case 'P': {
			Reg r = reg(reg);
			if( r == null ) {
				leaveVisual();
				return;
			}
			Span s = visualSpan();
			leaveVisual();
			int c1 = s.c1;
			delete(s, 0);
			// what was selected is in the unnamed register now; what is put is what was there before
			Reg deleted = unnamed;
			unnamed = r;
			if( s.line ) {
				row = Math.min(row, lastLine());
				if( r.line ) {
					put(0, 1, s.r1 > lastLine() || row < s.r1, false);
				} else {
					insertText(Math.min(s.r1, lastLine()), 0, r.text+"\n");
					setCursor(Math.min(s.r1, lastLine()), 0);
				}
			} else {
				put(0, 1, c1 >= len(row) && len(row) > 0, false);
			}
			unnamed = deleted;
			return;
		}
		case ':': {
			leaveVisual();
			String cmd = readLine(':', "'<,'>");
			if( cmd != null ) {
				ex.run(cmd);
			}
			return;
		}
		case 'g': {
			int sub = key();
			if( sub == 'u' || sub == 'U' || sub == '~' || sub == '?' || sub == 'q' || sub == 'w' ) {
				Span s = visualSpan();
				leaveVisual();
				apply((char)sub, s, reg, 1);
			} else if( sub == 'J' ) {
				Span s = visualSpan();
				leaveVisual();
				join(s.r1, Math.max(2, s.r2-s.r1+1), false);
			} else {
				Mv m = gMotion(sub, count, has, false, (char)0, false);
				if( m != null ) {
					moveTo(m, 'g');
				}
			}
			return;
		}
		case 22:
			if( mode == Mode.VISUAL_BLOCK ) {
				leaveVisual();
			} else {
				mode = Mode.VISUAL_BLOCK;
			}
			return;
		default: {
			Mv m = readMotion(k, count, has, false, (char)0, false);
			if( m != null ) {
				moveTo(m, k);
			}
			return;
		}
		}
	}

	// ------------------------------------------------------------------ saving

	/**
	 * Write the file.
	 * @param force write it even if it has changed since it was read
	 * @return true if it was written
	 */
	boolean write(boolean force) {
		try {
			Stored.Outcome o = stored.save(doc.text(), force);
			switch( o ) {
			case SAVED:
				doc.markClean();
				msg = "\""+stored.file().getName()+"\" "+lines()+(lines() == 1 ? " line" : " lines")+" written";
				return true;
			case LOCKED:
				error("E32: "+stored.file().getName()+" is locked by another process. Try again.");
				return false;
			default:
				error("E13: "+stored.file().getName()+" has changed since it was read (add ! to override)");
				return false;
			}
		} catch( IOException | RuntimeException e ) {
			keepCopy();
			error("E514: Write error: "+e.getMessage()+(recovery == null ? "" : " (a copy of your text is in "+recovery+")"));
			return false;
		}
	}

	/** Read the file again and drop what was changed. */
	boolean reload() {
		return open(stored.file());
	}

	/** Edit this file, in place of the one that is being edited: its text, with nothing of the other's marks or places. */
	private boolean open(FileSource file) {
		try {
			stored = Stored.read(file);
			doc = new Document(stored.text());
			marks.clear();
			named.clear();
			jumps.clear();
			jumpIdx = 0;
			changes.clear();
			changeIdx = 0;
			previous = new Mark(0, 0);
			row = 0;
			col = 0;
			want = 0;
			top = 0;
			return true;
		} catch( IOException e ) {
			error("E484: Can't read the file: "+e.getMessage());
			return false;
		}
	}

	/** the register a macro is being recorded in, or 0 */
	public int recording() {
		return macro == null ? 0 : macroReg;
	}

	void setQuit() {
		quit = true;
	}

	/** one command, in the mode there is */
	private void step() throws IOException {
		if( visual() ) {
			visualCommand();
		} else {
			normalCommand();
		}
	}

	/** Do keys given as text, as :normal does: a command that is not complete is dropped. */
	void normalKeys(String keys) throws IOException {
		ArrayDeque<Integer> saved = nested;
		ArrayDeque<Integer> mine = new ArrayDeque<>();
		for(int i = 0; i < keys.length(); i++) {
			char c = keys.charAt(i);
			mine.add(c == '\n' ? Keys.CR : Keys.decode(c));
		}
		nested = mine;
		try {
			while( !mine.isEmpty() && !quit ) {
				step();
			}
		} catch( Abort a ) {
			// the keys ran out in the middle of a command
		} finally {
			nested = saved;
			if( mode != Mode.NORMAL && mode != Mode.INSERT && mode != Mode.REPLACE ) {
				leaveVisual();
			}
			mode = Mode.NORMAL;
			clamp();
		}
	}

	/** Mark a line with a letter, as :k does. */
	void markLine(char name, int r) {
		Mark old = named.get(name);
		if( old != null ) {
			forget(old);
		}
		named.put(name, mark(r, 0));
	}

	/** the line a mark is on, or -1 */
	int markRow(int name) {
		Mark m = getMark(name);
		return m == null ? -1 : Math.min(m.row, lastLine());
	}

	void undoOnce(boolean redo) {
		undo(1, redo);
	}
}
