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
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.fsh.scribe.Stored;

/**
 * The commands typed after a colon: :w :q :wq :x :e! :r :s :g :v :d :y :pu :m :t :j :&gt; :&lt; :normal :set :sort
 * :k :u :red :noh :f :nu :p :&amp; and a line number or range with nothing after it. A range is lines
 * separated by , or ; : a number, . $ % 'x /pat/ ?pat? and + or - an amount.
 */
class Ex {

	/** the commands, the shortest a name can be and the full name */
	private static final String[][] COMMANDS = {
		{"write", "1"}, {"wq", "2"}, {"wall", "2"}, {"wqall", "3"}, {"xit", "1"}, {"xall", "2"}, {"quit", "1"}, {"qall", "2"},
		{"edit", "1"}, {"substitute", "1"}, {"delete", "1"}, {"yank", "1"}, {"put", "2"}, {"move", "1"}, {"t", "1"},
		{"copy", "2"}, {"join", "1"}, {"global", "1"}, {"vglobal", "1"}, {"normal", "4"}, {"set", "2"}, {"nohlsearch", "3"},
		{"read", "1"}, {"undo", "1"}, {"redo", "3"}, {"k", "1"}, {"mark", "2"}, {"file", "1"}, {"number", "2"}, {"print", "1"},
		{"list", "1"}, {"registers", "3"}, {"display", "2"}, {"sort", "3"}, {"syntax", "2"}, {"filetype", "5"}, {"redraw", "4"},
		{"map", "3"}, {"nmap", "2"}, {"vmap", "2"}, {"imap", "2"}, {"noremap", "2"}, {"nnoremap", "2"}, {"vnoremap", "2"}, {"inoremap", "3"},
		{"unmap", "3"}, {"nunmap", "3"}, {"vunmap", "2"}, {"iunmap", "2"}, {"mapclear", "4"}, {"nmapclear", "5"}, {"vmapclear", "5"}, {"imapclear", "5"},
		{"abbreviate", "2"}, {"iabbrev", "2"}, {"noreabbrev", "5"}, {"inoreabbrev", "6"}, {"unabbreviate", "3"}, {"iunabbrev", "3"}, {"abclear", "3"}, {"iabclear", "4"},
		{"next", "1"}, {"Next", "1"}, {"previous", "4"}, {"rewind", "3"}, {"first", "3"}, {"last", "2"}, {"args", "2"}, {"wnext", "2"}, {"wNext", "2"}, {"wprevious", "2"},
		{"source", "2"}, {"retab", "3"}, {"center", "2"}, {"left", "2"}, {"right", "2"},
	};

	private final Vi vi;
	private String lastCommand;
	private String s;
	private int pos;

	Ex(Vi vi) {
		this.vi = vi;
	}

	/** do the command last typed again (@:) */
	/** the last ex command that was run, for the : register */
	String lastCommand() {
		return lastCommand == null ? "" : lastCommand;
	}

	void repeat() throws IOException {
		if( lastCommand != null ) {
			exec(lastCommand);
		}
	}

	/** Run what was typed after the colon. */
	void run(String cmd) throws IOException {
		String c = cmd.trim();
		if( !c.isEmpty() && !c.startsWith("@") && !c.startsWith("*") ) {
			lastCommand = c;
		}
		exec(c);
	}

	private void fail(String m) {
		failed = true;
		vi.error(m);
	}

	private char peek() {
		return pos < s.length() ? s.charAt(pos) : 0;
	}

	private void blanks() {
		while( pos < s.length() && (s.charAt(pos) == ' ' || s.charAt(pos) == '\t') ) {
			pos++;
		}
	}

	// ------------------------------------------------------------------ ranges

	private boolean bad;

	/** a line number, 1-based (0 is before the first line), or null if there is none here */
	private Integer address() {
		blanks();
		char c = peek();
		Integer base = null;
		if( c == '.' ) {
			pos++;
			base = vi.row+1;
		} else if( c == '$' ) {
			pos++;
			base = vi.lines();
		} else if( Character.isDigit(c) ) {
			int st = pos;
			while( Character.isDigit(peek()) ) {
				pos++;
			}
			base = Integer.parseInt(s.substring(st, pos));
		} else if( c == '\'' ) {
			pos++;
			char name = peek();
			pos++;
			int r = vi.markRow(name);
			if( r < 0 ) {
				fail("E20: Mark not set");
				bad = true;
				return null;
			}
			base = r+1;
		} else if( c == '/' || c == '?' ) {
			pos++;
			String pat = until(c);
			if( !pat.isEmpty() && !vi.setPattern(pat) ) {
				bad = true;
				return null;
			}
			if( vi.lastPattern == null ) {
				fail("E35: No previous regular expression");
				bad = true;
				return null;
			}
			int[] p = vi.nextMatch(vi.lastPattern, c == '/' ? vi.row : vi.row, c == '/' ? Integer.MAX_VALUE/2 : 0, c == '/');
			if( p == null ) {
				bad = true;
				return null;
			}
			base = p[0]+1;
		}
		for(;;) {
			blanks();
			char o = peek();
			if( o != '+' && o != '-' ) {
				break;
			}
			pos++;
			int st = pos;
			while( Character.isDigit(peek()) ) {
				pos++;
			}
			int n = pos > st ? Integer.parseInt(s.substring(st, pos)) : 1;
			if( base == null ) {
				base = vi.row+1;
			}
			base += o == '+' ? n : -n;
		}
		return base;
	}

	/** the text up to the next delimiter that is not escaped (the delimiter is passed) */
	private String until(char d) {
		StringBuilder sb = new StringBuilder();
		while( pos < s.length() ) {
			char c = s.charAt(pos++);
			if( c == '\\' && pos < s.length() ) {
				char n = s.charAt(pos++);
				if( n == d ) {
					// an escaped delimiter is the character itself, unless that is special
					if( "/?".indexOf(d) < 0 ) {
						sb.append('\\');
					}
					sb.append(n);
				} else {
					sb.append('\\').append(n);
				}
				continue;
			}
			if( c == d ) {
				return sb.toString();
			}
			sb.append(c);
		}
		return sb.toString();
	}

	// ------------------------------------------------------------------ one command

	private void exec(String cmd) throws IOException {
		s = cmd;
		pos = 0;
		bad = false;
		while( peek() == ':' || peek() == ' ' ) {
			pos++;
		}
		int r1 = vi.row+1;
		int r2 = r1;
		int given = 0;
		blanks();
		if( peek() == '%' ) {
			pos++;
			r1 = 1;
			r2 = vi.lines();
			given = 2;
		} else {
			Integer a = address();
			if( bad ) {
				return;
			}
			if( a != null ) {
				r1 = a;
				r2 = a;
				given = 1;
			}
			while( peek() == ',' || peek() == ';' ) {
				boolean semi = peek() == ';';
				pos++;
				if( semi && given > 0 ) {
					vi.setCursor(Math.max(1, Math.min(r2, vi.lines()))-1, 0);
				}
				Integer b = address();
				if( bad ) {
					return;
				}
				r1 = given > 0 ? r2 : vi.row+1;
				r2 = b == null ? vi.row+1 : b;
				given = 2;
			}
		}
		if( r1 > r2 ) {
			int t = r1;
			r1 = r2;
			r2 = t;
		}
		blanks();
		if( pos >= s.length() ) {
			if( given > 0 ) {
				gotoLine(r2);
			}
			return;
		}
		String name = commandName();
		boolean bang = false;
		if( peek() == '!' && !name.equals("!") ) {
			bang = true;
			pos++;
		}
		String full = resolve(name);
		if( full == null ) {
			fail("E492: Not an editor command: "+s.trim());
			return;
		}
		String rest = s.substring(pos);
		String arg = rest.trim();
		boolean needsRange = !full.equals("write") && !full.equals("global") && !full.equals("vglobal") && !full.equals("sort");
		if( given > 0 && needsRange && (r1 < 0 || r2 > vi.lines() || r1 == 0 && !full.equals("read") && !full.equals("put")) ) {
			fail("E16: Invalid range");
			return;
		}
		if( given > 0 && r2 > vi.lines() ) {
			fail("E16: Invalid range");
			return;
		}
		String tail = null;
		if( splitsOnBar(full, arg) ) {
			StringBuilder head = new StringBuilder();
			// a | inside the pattern or the replacement of :s is theirs
			int from = full.equals("substitute") || full.equals("&") ? afterReplacement(rest) : 0;
			head.append(rest, 0, from);
			for(int i = from; i < rest.length(); i++) {
				char c = rest.charAt(i);
				if( c == '\\' && i+1 < rest.length() && rest.charAt(i+1) == '|' ) {
					// in a pattern \| is the alternation, anywhere else it is a | that does not end the command
					if( full.equals("substitute") || full.equals("&") ) {
						head.append(c);
					}
					head.append('|');
					i++;
				} else if( c == '|' ) {
					tail = rest.substring(i+1);
					break;
				} else {
					head.append(c);
				}
			}
			if( tail != null ) {
				rest = head.toString();
				arg = rest.trim();
			}
		}
		failed = false;
		dispatch(full, bang, rest, arg, r1, r2, given);
		if( tail != null && !failed && !vi.quit ) {
			exec(tail);
		}
	}

	/** where the pattern and the replacement of :s/pat/rep/ end */
	private static int afterReplacement(String rest) {
		int i = 0;
		while( i < rest.length() && rest.charAt(i) == ' ' ) {
			i++;
		}
		if( i >= rest.length() || Character.isLetterOrDigit(rest.charAt(i)) || rest.charAt(i) == '|' || rest.charAt(i) == '"' ) {
			return 0;
		}
		char d = rest.charAt(i++);
		for(int part = 0; part < 2; part++) {
			while( i < rest.length() && rest.charAt(i) != d ) {
				i += rest.charAt(i) == '\\' ? 2 : 1;
			}
			if( i < rest.length() ) {
				i++;
			}
		}
		return Math.min(i, rest.length());
	}

	/** most commands end at a |, and the next command follows; these take it as part of their argument */
	private static boolean splitsOnBar(String full, String arg) {
		switch( full ) {
		case "global":
		case "vglobal":
		case "normal":
		case "!":
		case "@":
		case "*":
			return false;
		case "read":
		case "write":
			return !arg.startsWith("!");
		default:
			return true;
		}
	}

	private boolean failed;

	private String commandName() {
		char c = peek();
		if( c == '>' || c == '<' ) {
			int st = pos;
			while( peek() == c ) {
				pos++;
			}
			return s.substring(st, pos);
		}
		if( c == '&' || c == '=' || c == '#' || c == '!' || c == '@' || c == '~' || c == '*' ) {
			pos++;
			return String.valueOf(c);
		}
		int st = pos;
		while( Character.isLetter(peek()) ) {
			pos++;
		}
		String n = s.substring(st, pos);
		// :ka marks a line with a, :k a too
		if( n.length() == 2 && n.charAt(0) == 'k' && resolve(n) == null ) {
			pos--;
			return "k";
		}
		return n;
	}

	private String resolve(String name) {
		if( name.isEmpty() ) {
			return null;
		}
		if( !Character.isLetter(name.charAt(0)) ) {
			return name;
		}
		if( name.equals("x") ) {
			return "xit";
		}
		for(String[] c : COMMANDS) {
			if( name.length() >= Integer.parseInt(c[1]) && c[0].startsWith(name) ) {
				return c[0];
			}
		}
		switch( name ) {
		case "wa":
			return "wall";
		case "qa":
			return "qall";
		case "xa":
		case "wqa":
			return "wqall";
		default:
			return null;
		}
	}

	private void gotoLine(int r) {
		int line = Math.max(1, Math.min(r, vi.lines()));
		vi.jumped();
		vi.setCursor(line-1, 0);
		vi.col = vi.firstNonBlank(vi.row);
		vi.want = vi.col;
	}

	/** :q and :wq with files of the argument list not edited yet say so once, as vi does; the next one leaves */
	private void leave(boolean bang) {
		int more = bang ? 0 : vi.moreFiles();
		if( more > 0 && !vi.quitWarned ) {
			vi.quitWarned = true;
			fail("E173: "+more+" more file"+(more == 1 ? "" : "s")+" to edit");
		} else {
			vi.setQuit();
		}
	}

	private void dispatch(String c, boolean bang, String rest, String arg, int r1, int r2, int given) throws IOException {
		if( !c.equals("quit") && !c.equals("wq") && !c.equals("xit") ) {
			vi.quitWarned = false;
		}
		switch( c ) {
		case "write":
			write(bang, arg, r1, r2, given);
			return;
		case "wq":
		case "xit":
			if( c.equals("xit") && vi.isClean() ) {
				leave(bang);
				return;
			}
			if( vi.write(bang) ) {
				leave(bang);
			}
			return;
		case "wall":
			vi.write(bang);
			return;
		case "wqall":
			if( vi.write(bang) ) {
				vi.setQuit();
			}
			return;
		case "quit":
		case "qall":
			if( !vi.isClean() && !bang ) {
				fail("E37: No write since last change (add ! to override)");
			} else if( c.equals("quit") ) {
				leave(bang);
			} else {
				vi.setQuit();
			}
			return;
		case "next":
			if( !arg.isEmpty() ) {
				if( !vi.newArgs(arg, bang) ) {
					failed = true;
				}
			} else if( !vi.gotoArg(vi.argIndex()+1, bang) ) {
				failed = true;
			}
			return;
		case "wnext":
			if( vi.write(bang) && !vi.gotoArg(vi.argIndex()+1, bang) ) {
				failed = true;
			}
			return;
		case "Next":
		case "previous":
			if( !vi.gotoArg(vi.argIndex()-1, bang) ) {
				failed = true;
			}
			return;
		case "wNext":
		case "wprevious":
			if( vi.write(bang) && !vi.gotoArg(vi.argIndex()-1, bang) ) {
				failed = true;
			}
			return;
		case "rewind":
		case "first":
			if( !vi.gotoArg(0, bang) ) {
				failed = true;
			}
			return;
		case "last":
			if( !vi.gotoArg(vi.argCount()-1, bang) ) {
				failed = true;
			}
			return;
		case "args":
			vi.msg = vi.argsLine();
			return;
		case "edit":
			if( !arg.isEmpty() ) {
				fail("Only one file can be edited here");
			} else if( !vi.isClean() && !bang ) {
				fail("E37: No write since last change (add ! to override)");
			} else if( vi.reload() ) {
				vi.msg = "\""+vi.stored.file().getName()+"\" "+vi.lines()+" lines";
			}
			return;
		case "read":
			read(arg, r2, given);
			return;
		case "substitute":
		case "&":
			substitute(rest, r1, r2, c.equals("&"));
			return;
		case "global":
		case "vglobal":
			global(rest, given == 0 ? 1 : r1, given == 0 ? vi.lines() : r2, bang || c.equals("vglobal"));
			return;
		case "delete":
		case "yank": {
			int[] a = regAndCount(arg, r2);
			int from = a[1] > 0 ? r2 : r1;
			int to = a[1] > 0 ? Math.min(vi.lines(), r2+a[1]-1) : r2;
			Vi.Span sp = new Vi.Span();
			sp.line = true;
			sp.r1 = from-1;
			sp.r2 = to-1;
			if( c.equals("delete") ) {
				vi.delete(sp, a[0]);
			} else {
				int row = vi.row;
				vi.apply('y', sp, a[0], 1);
				vi.row = row;
				vi.clamp();
			}
			return;
		}
		case "put": {
			int reg = arg.isEmpty() ? 0 : arg.charAt(0);
			Vi.Reg r = vi.reg(reg);
			if( r == null ) {
				fail("E353: Nothing in register "+(arg.isEmpty() ? "\"" : arg));
				return;
			}
			String text = r.text;
			if( bang ) {
				int at = Math.max(1, r2)-1;
				vi.insertText(at, 0, text+"\n");
				vi.setCursor(at, 0);
			} else if( r2 == 0 ) {
				vi.insertText(0, 0, text+"\n");
				vi.setCursor(0, 0);
			} else {
				vi.insertText(r2-1, vi.len(r2-1), "\n"+text);
				vi.setCursor(r2, 0);
			}
			vi.col = vi.firstNonBlank(vi.row);
			return;
		}
		case "move":
		case "t":
		case "copy":
			moveOrCopy(c.equals("move"), arg, r1, r2);
			return;
		case "join": {
			int to = r2;
			if( given < 2 ) {
				to = r1+1;
			}
			if( !arg.isEmpty() && Character.isDigit(arg.charAt(0)) ) {
				to = r2+Integer.parseInt(arg)-1;
				r1 = r2;
			}
			to = Math.min(to, vi.lines());
			vi.join(r1-1, to-r1+1, !bang);
			return;
		}
		case ">":
		case "<":
		case ">>":
		case "<<":
		case ">>>":
		case "<<<": {
			int times = c.length();
			for(int r = r1; r <= r2; r++) {
				if( vi.len(r-1) > 0 ) {
					vi.shiftLine(r-1, (c.charAt(0) == '>' ? 1 : -1)*vi.opt.shiftWidth*times);
				}
			}
			vi.setCursor(r2-1, vi.firstNonBlank(r2-1));
			return;
		}
		case "normal": {
			String keys = rest.startsWith(" ") ? rest.substring(1) : rest;
			if( given == 0 ) {
				vi.normalKeys(keys);
				return;
			}
			List<Vi.Mark> ms = new ArrayList<>();
			for(int r = r1; r <= r2; r++) {
				ms.add(vi.mark(r-1, 0));
			}
			try {
				for(Vi.Mark m : ms) {
					if( !m.gone && !vi.quit ) {
						vi.setCursor(m.row, 0);
						vi.normalKeys(keys);
					}
				}
			} finally {
				vi.release(ms);
			}
			return;
		}
		case "set":
			set(arg);
			return;
		case "nohlsearch":
			vi.hlOff = true;
			return;
		case "syntax":
		case "filetype":
		case "redraw":
			return;
		case "undo":
			vi.undoOnce(false);
			return;
		case "redo":
			vi.undoOnce(true);
			return;
		case "k":
		case "mark": {
			if( arg.isEmpty() || !Character.isLetter(arg.charAt(0)) ) {
				fail("E471: Argument required");
				return;
			}
			vi.markLine(arg.charAt(0), r2-1);
			return;
		}
		case "file":
			vi.msg = "\""+vi.stored.file().getName()+"\""+(vi.isClean() ? "" : " [Modified]")+" "+vi.lines()+" lines"
					+(vi.argCount() > 1 ? " (file "+(vi.argIndex()+1)+" of "+vi.argCount()+")" : "");
			return;
		case "=":
			vi.msg = String.valueOf(given == 0 ? vi.lines() : r2);
			return;
		case "number":
		case "#":
		case "print":
		case "list": {
			StringBuilder sb = new StringBuilder();
			for(int r = r1; r <= r2 && sb.length() < 400; r++) {
				if( sb.length() > 0 ) {
					sb.append(" | ");
				}
				if( c.equals("number") || c.equals("#") ) {
					sb.append(r).append(' ');
				}
				sb.append(vi.line(r-1));
			}
			vi.msg = sb.toString();
			vi.setCursor(r2-1, vi.col);
			return;
		}
		case "registers":
		case "display": {
			StringBuilder sb = new StringBuilder();
			for(char n : "\"0123456789-abcdefghijklmnopqrstuvwxyz".toCharArray()) {
				Vi.Reg r = vi.reg(n);
				if( r != null && !r.text.isEmpty() ) {
					String t = r.text.replace("\n", "^J");
					sb.append('"').append(n).append("  ").append(t.length() > 30 ? t.substring(0, 30)+"..." : t).append("   ");
				}
			}
			vi.msg = sb.length() == 0 ? "no registers in use" : sb.toString().trim();
			return;
		}
		case "sort":
			sort(bang, arg, given == 0 ? 1 : r1, given == 0 ? vi.lines() : r2);
			return;
		case "!":
			shell(arg, given, r1, r2);
			return;
		case "@":
		case "*":
			atRegister(arg);
			return;
		case "map":
		case "noremap":
		case "unmap":
		case "mapclear":
			mapping(c, "nv", arg);
			return;
		case "nmap":
		case "nnoremap":
		case "nunmap":
		case "nmapclear":
			mapping(c, "n", arg);
			return;
		case "vmap":
		case "vnoremap":
		case "vunmap":
		case "vmapclear":
			mapping(c, "v", arg);
			return;
		case "imap":
		case "inoremap":
		case "iunmap":
		case "imapclear":
			mapping(c, "i", arg);
			return;
		case "abbreviate":
		case "iabbrev":
		case "noreabbrev":
		case "inoreabbrev":
		case "unabbreviate":
		case "iunabbrev":
		case "abclear":
		case "iabclear":
			abbreviation(c, arg);
			return;
		case "source":
			source(arg);
			return;
		case "retab":
			retab(bang, arg, given == 0 ? 1 : r1, given == 0 ? vi.lines() : r2);
			return;
		case "center":
		case "left":
		case "right":
			align(c, arg, r1, r2);
			return;
		default:
			fail("E492: Not an editor command: "+s.trim());
			return;
		}
	}

	/** a register letter and a count after :d and :y */
	private int[] regAndCount(String arg, int r2) {
		int reg = 0;
		int count = 0;
		String a = arg.trim();
		if( !a.isEmpty() && !Character.isDigit(a.charAt(0)) ) {
			reg = a.charAt(0);
			a = a.substring(1).trim();
		}
		if( !a.isEmpty() && Character.isDigit(a.charAt(0)) ) {
			try {
				count = Integer.parseInt(a);
			} catch( NumberFormatException e ) {
				count = 0;
			}
		}
		return new int[] {reg, count};
	}

	// ------------------------------------------------------------------ script files

	private int sourceDepth;

	/**
	 * Do the lines of a script as ex commands: a blank line and a line that starts with " do nothing, and a
	 * colon before a command is allowed. A line that fails does not stop the rest.
	 *
	 * @return the first error as "line N: message", or null if there was none
	 */
	String script(String text) throws IOException {
		String first = null;
		String keepLast = lastCommand;
		String keepS = s;
		int keepPos = pos;
		int n = 0;
		try {
			for(String line : text.split("\\r?\\n", -1)) {
				n++;
				String t = line.trim();
				if( t.isEmpty() || t.startsWith("\"") || vi.quit ) {
					continue;
				}
				failed = false;
				vi.msg = "";
				exec(t);
				if( failed && first == null ) {
					first = "line "+n+": "+vi.msg;
				}
			}
		} finally {
			lastCommand = keepLast;
			s = keepS;
			pos = keepPos;
		}
		return first;
	}

	/** :source file */
	private void source(String arg) throws IOException {
		if( arg.isEmpty() ) {
			fail("E471: Argument required");
			return;
		}
		if( sourceDepth >= 10 ) {
			fail("E169: Command too recursive");
			return;
		}
		String name = arg;
		FileSource f;
		try {
			if( name.equals("~") || name.startsWith("~/") ) {
				f = vi.stored.file().getFileSourceFactory().createFileSource(System.getProperty("user.home")+name.substring(1));
			} else {
				f = resolveFile(name);
			}
			if( !f.exists() ) {
				fail("E484: Can't open file "+arg);
				return;
			}
		} catch( IOException e ) {
			fail("E484: Can't open file "+arg);
			return;
		}
		String text = Stored.read(f).text();
		sourceDepth++;
		String err;
		try {
			err = script(text);
		} finally {
			sourceDepth--;
		}
		if( err != null ) {
			fail(arg+" "+err);
		}
	}

	// ------------------------------------------------------------------ mappings, abbreviations, retab, center

	/** :@x runs the lines of register x as ex commands; :@: the last command; :@@ the last register run */
	private char lastAt;

	private void atRegister(String arg) throws IOException {
		char name = arg.isEmpty() ? '@' : arg.charAt(0);
		if( name == '@' ) {
			if( lastAt == 0 ) {
				fail("E748: No previously used register");
				return;
			}
			name = lastAt;
		}
		if( name == ':' ) {
			repeat();
			return;
		}
		Vi.Reg r = vi.reg(name);
		if( r == null ) {
			fail("E748: No previously used register");
			return;
		}
		lastAt = name;
		String keepS = s;
		int keepPos = pos;
		try {
			String text = r.text;
			for(String line : text.split("\n", -1)) {
				if( vi.quit || bad ) {
					break;
				}
				if( !line.trim().isEmpty() ) {
					exec(line);
				}
			}
		} finally {
			s = keepS;
			pos = keepPos;
		}
	}

	private static int[] keysOf(String t) {
		return Keys.parse(t);
	}

	/** :map lhs rhs, :unmap lhs, :mapclear and the forms for one mode */
	private void mapping(String cmd, String modes, String arg) {
		boolean un = cmd.endsWith("unmap");
		boolean clear = cmd.endsWith("mapclear");
		boolean nore = cmd.endsWith("noremap");
		if( clear ) {
			for(char m : modes.toCharArray()) {
				vi.maps.clear(m);
			}
			return;
		}
		String[] w = arg.trim().split("\\s+", 2);
		if( w[0].isEmpty() ) {
			StringBuilder sb = new StringBuilder();
			for(char m : modes.toCharArray()) {
				for(KeyMaps.Entry e : vi.maps.list(m)) {
					sb.append(sb.length() > 0 ? "; " : "").append(m).append(' ').append(KeyMaps.show(e.lhs)).append(' ').append(e.noremap ? '*' : ' ').append(KeyMaps.show(e.rhs));
				}
			}
			vi.msg = sb.length() == 0 ? "No mapping found" : sb.toString();
			return;
		}
		int[] lhs = keysOf(w[0]);
		if( un ) {
			boolean any = false;
			for(char m : modes.toCharArray()) {
				any |= vi.maps.remove(m, lhs);
			}
			if( !any ) {
				fail("E31: No such mapping");
			}
			return;
		}
		if( w.length < 2 ) {
			StringBuilder sb = new StringBuilder();
			for(char m : modes.toCharArray()) {
				for(KeyMaps.Entry e : vi.maps.list(m)) {
					if( java.util.Arrays.equals(e.lhs, lhs) ) {
						sb.append(sb.length() > 0 ? "; " : "").append(m).append(' ').append(KeyMaps.show(e.lhs)).append(' ').append(e.noremap ? '*' : ' ').append(KeyMaps.show(e.rhs));
					}
				}
			}
			vi.msg = sb.length() == 0 ? "No mapping found" : sb.toString();
			return;
		}
		int[] rhs = keysOf(w[1]);
		for(char m : modes.toCharArray()) {
			vi.maps.add(m, lhs, rhs, nore);
		}
	}

	/** :ab lhs rhs, :unab lhs, :abclear */
	private void abbreviation(String cmd, String arg) {
		if( cmd.endsWith("abclear") ) {
			vi.maps.clearAbbreviations();
			return;
		}
		String[] w = arg.trim().split("\\s+", 2);
		if( cmd.endsWith("unabbreviate") || cmd.equals("iunabbrev") ) {
			if( w[0].isEmpty() || !vi.maps.unabbreviate(w[0]) ) {
				fail("E24: No such abbreviation");
			}
			return;
		}
		if( w[0].isEmpty() ) {
			StringBuilder sb = new StringBuilder();
			for(java.util.Map.Entry<String, String> e : vi.maps.abbreviations().entrySet()) {
				sb.append(sb.length() > 0 ? "; " : "").append("i  ").append(e.getKey()).append("  ").append(e.getValue());
			}
			vi.msg = sb.length() == 0 ? "No abbreviation found" : sb.toString();
			return;
		}
		if( w.length < 2 ) {
			String r = vi.maps.abbreviation(w[0]);
			vi.msg = r == null ? "No abbreviation found" : "i  "+w[0]+"  "+r;
			return;
		}
		for(int i = 0; i < w[0].length(); i++) {
			if( !Character.isLetterOrDigit(w[0].charAt(i)) && w[0].charAt(i) != '_' ) {
				fail("E474: Invalid argument: only letters, digits and _ in an abbreviation");
				return;
			}
		}
		vi.maps.abbreviate(w[0], w[1]);
	}

	/** :retab[!] [N]: white space with a tab in it (all of it with !) becomes tabs and spaces for the new tab stop */
	private void retab(boolean all, String arg, int r1, int r2) {
		int old = vi.opt.tabStop;
		int ts = old;
		if( !arg.isEmpty() ) {
			try {
				ts = Integer.parseInt(arg.trim());
			} catch( NumberFormatException e ) {
				fail("E474: Invalid argument: "+arg);
				return;
			}
			if( ts < 1 || ts > 9999 ) {
				fail("E487: Argument must be positive");
				return;
			}
		}
		int changed = 0;
		for(int r = r1-1; r <= r2-1; r++) {
			String line = vi.line(r);
			StringBuilder out = new StringBuilder();
			int col = 0;
			int i = 0;
			while( i < line.length() ) {
				char c = line.charAt(i);
				if( c != ' ' && c != '\t' ) {
					out.append(c);
					col++;
					i++;
					continue;
				}
				int start = col;
				boolean tab = false;
				int j = i;
				while( j < line.length() && (line.charAt(j) == ' ' || line.charAt(j) == '\t') ) {
					if( line.charAt(j) == '\t' ) {
						tab = true;
						col += old-col%old;
					} else {
						col++;
					}
					j++;
				}
				if( tab || all ) {
					if( vi.opt.expandTab ) {
						for(int k = start; k < col; k++) {
							out.append(' ');
						}
					} else {
						int at = start;
						while( (at/ts+1)*ts <= col ) {
							out.append('\t');
							at = (at/ts+1)*ts;
						}
						for(; at < col; at++) {
							out.append(' ');
						}
					}
				} else {
					out.append(line, i, j);
				}
				i = j;
			}
			String res = out.toString();
			if( !res.equals(line) ) {
				vi.change(r, 0, r, line.length(), res);
				changed++;
			}
		}
		vi.opt.tabStop = ts;
		vi.msg = changed+(changed == 1 ? " line" : " lines")+" retabbed";
	}

	/** :center [width], :left [indent], :right [width] */
	private void align(String cmd, String arg, int r1, int r2) {
		int n = cmd.equals("left") ? 0 : vi.opt.textWidth > 0 ? vi.opt.textWidth : 80;
		if( !arg.isEmpty() ) {
			try {
				n = Integer.parseInt(arg.trim());
			} catch( NumberFormatException e ) {
				fail("E474: Invalid argument: "+arg);
				return;
			}
		}
		for(int r = r1-1; r <= r2-1; r++) {
			String line = vi.line(r);
			String t = line.trim();
			int w = t.isEmpty() ? 0 : cmd.equals("left") ? n : cmd.equals("right") ? n-vi.displayCol(t, t.length()) : (n-vi.displayCol(t, t.length()))/2;
			String res = t.isEmpty() ? "" : vi.indentString(Math.max(0, w))+t;
			if( cmd.equals("left") && !t.isEmpty() ) {
				res = vi.indentString(Math.max(0, n))+t;
			}
			if( !res.equals(line) ) {
				vi.change(r, 0, r, line.length(), res);
			}
		}
		vi.setCursor(r2-1, vi.firstNonBlank(r2-1));
	}

	// ------------------------------------------------------------------ files

	private FileSource resolveFile(String name) throws IOException {
		FileSource me = vi.stored.file();
		if( name.startsWith("/") ) {
			return me.getFileSourceFactory().createFileSource(name);
		}
		FileSource parent = me.getParentFile();
		if( parent == null ) {
			return me.getFileSourceFactory().createFileSource("/"+name);
		}
		return parent.getChild(name);
	}

	private void write(boolean bang, String arg, int r1, int r2, int given) {
		if( arg.isEmpty() ) {
			vi.write(bang);
			return;
		}
		if( arg.startsWith("!") ) {
			String text = given == 0 ? vi.doc.text() : vi.slice(r1-1, 0, r2-1, vi.len(r2-1));
			try {
				showOutput(Shell.run(arg.substring(1).trim(), text+"\n", 30));
			} catch( IOException x ) {
				fail("E282: "+x.getMessage());
			}
			return;
		}
		try {
			FileSource target = resolveFile(arg);
			boolean exists = target.exists();
			if( exists && !bang ) {
				fail("E13: File exists (add ! to override)");
				return;
			}
			String text = given == 0 ? vi.doc.text() : vi.slice(r1-1, 0, r2-1, vi.len(r2-1));
			Stored other = exists ? Stored.replacing(target) : Stored.read(target);
			Stored.Outcome o = other.save(text, exists);
			if( o != Stored.Outcome.SAVED ) {
				fail("E13: "+arg+" is "+(o == Stored.Outcome.LOCKED ? "locked" : "changed"));
				return;
			}
			vi.msg = "\""+arg+"\" written";
		} catch( IOException | RuntimeException e ) {
			fail("E514: Write error: "+e.getMessage());
		}
	}

	/** what a command wrote, as the message (the lines one after the other) */
	private void showOutput(Shell.Result res) {
		String out = res.output.trim().replace("\n", " | ");
		vi.msg = (out.isEmpty() ? "" : out)+(res.status == 0 ? "" : (out.isEmpty() ? "" : "  ")+"shell returned "+res.status);
		if( vi.msg.isEmpty() ) {
			vi.msg = "done";
		}
	}

	/** :!cmd runs a command; with a range, the lines go through it and are replaced by what it writes */
	private void shell(String arg, int given, int r1, int r2) {
		if( arg.isEmpty() ) {
			fail("E471: Argument required");
			return;
		}
		try {
			if( given == 0 ) {
				showOutput(Shell.run(arg, null, 30));
				return;
			}
			String in = vi.slice(r1-1, 0, r2-1, vi.len(r2-1))+"\n";
			Shell.Result res = Shell.run(arg, in, 30);
			String out = res.output.endsWith("\n") ? res.output.substring(0, res.output.length()-1) : res.output;
			if( res.output.isEmpty() ) {
				vi.delete(lineSpan(r1-1, r2-1), 0);
			} else {
				vi.change(r1-1, 0, r2-1, vi.len(r2-1), out);
				vi.setCursor(r1-1, 0);
			}
			int count = r2-r1+1;
			vi.msg = count+" lines filtered"+(res.status == 0 ? "" : ", shell returned "+res.status);
		} catch( IOException x ) {
			fail("E282: "+x.getMessage());
		}
	}

	private Vi.Span lineSpan(int r1, int r2) {
		Vi.Span sp = new Vi.Span();
		sp.line = true;
		sp.r1 = r1;
		sp.r2 = r2;
		return sp;
	}

	private void read(String arg, int r2, int given) {
		if( arg.isEmpty() ) {
			fail("E32: No file name");
			return;
		}
		if( arg.startsWith("!") ) {
			try {
				Shell.Result res = Shell.run(arg.substring(1).trim(), null, 30);
				String out = res.output.endsWith("\n") ? res.output.substring(0, res.output.length()-1) : res.output;
				int at = given == 0 ? vi.row+1 : r2;
				if( at == 0 ) {
					vi.insertText(0, 0, out+"\n");
					vi.setCursor(0, 0);
				} else {
					vi.insertText(at-1, vi.len(at-1), "\n"+out);
					vi.setCursor(at, 0);
				}
				vi.col = vi.firstNonBlank(vi.row);
			} catch( IOException x ) {
				fail("E282: "+x.getMessage());
			}
			return;
		}
		try {
			FileSource f = resolveFile(arg);
			if( !f.exists() ) {
				fail("E484: Can't open file "+arg);
				return;
			}
			String text = Stored.read(f).text();
			int at = given == 0 ? vi.row+1 : r2;
			if( at == 0 ) {
				vi.insertText(0, 0, text+"\n");
				vi.setCursor(0, 0);
			} else {
				vi.insertText(at-1, vi.len(at-1), "\n"+text);
				vi.setCursor(at, 0);
			}
			vi.col = vi.firstNonBlank(vi.row);
		} catch( IOException | RuntimeException e ) {
			fail("E484: Can't read "+arg+": "+e.getMessage());
		}
	}

	// ------------------------------------------------------------------ substitute

	private void substitute(String rest, int r1, int r2, boolean again) throws IOException {
		String pat;
		String rep;
		String flags;
		String tail = "";
		String body = again ? "" : rest;
		if( again || body.trim().isEmpty() || Character.isLetterOrDigit(body.trim().charAt(0)) && !body.startsWith(" ") && false ) {
			if( vi.lastSubPattern == null ) {
				fail("E35: No previous regular expression");
				return;
			}
			pat = vi.lastSubPattern;
			rep = vi.lastSubReplace;
			flags = body.trim();
			if( flags.startsWith("&") ) {
				flags = vi.lastSubFlags+flags.substring(1);
			}
		} else {
			String b = body;
			int i = 0;
			while( i < b.length() && b.charAt(i) == ' ' ) {
				i++;
			}
			char d = b.charAt(i);
			if( Character.isLetterOrDigit(d) || d == '\\' || d == '"' || d == '|' ) {
				fail("E146: Regular expressions can't be delimited by letters");
				return;
			}
			int save = pos;
			String old = s;
			s = b;
			pos = i+1;
			pat = until(d);
			rep = until(d);
			flags = s.substring(Math.min(pos, s.length())).trim();
			s = old;
			pos = save;
			if( pat.isEmpty() ) {
				pat = vi.lastPatternText;
			}
		}
		int k = 0;
		while( k < flags.length() && "gciIe&".indexOf(flags.charAt(k)) >= 0 ) {
			k++;
		}
		tail = flags.substring(k).trim();
		flags = flags.substring(0, k);
		if( !tail.isEmpty() && Character.isDigit(tail.charAt(0)) ) {
			try {
				int n = Integer.parseInt(tail);
				r1 = r2;
				r2 = Math.min(vi.lines(), r2+n-1);
			} catch( NumberFormatException e ) {
				fail("E488: Trailing characters");
				return;
			}
		}
		if( pat == null || pat.isEmpty() ) {
			fail("E35: No previous regular expression");
			return;
		}
		boolean global = flags.indexOf('g') >= 0;
		boolean confirm = flags.indexOf('c') >= 0;
		boolean quiet = flags.indexOf('e') >= 0;
		int cflags = vi.compile(pat) == null ? 0 : vi.compile(pat).flags();
		if( flags.indexOf('i') >= 0 ) {
			cflags |= Pattern.CASE_INSENSITIVE;
		}
		if( flags.indexOf('I') >= 0 ) {
			cflags &= ~Pattern.CASE_INSENSITIVE;
		}
		Pattern p;
		try {
			p = Pattern.compile(Vi.javaPattern(pat), cflags);
		} catch( PatternSyntaxException e ) {
			fail("E486: Invalid pattern: "+pat);
			return;
		}
		if( !rep.startsWith("\\=") ) {
			rep = previous(rep);
		}
		vi.lastSubPattern = pat;
		vi.lastSubReplace = rep;
		vi.lastSubFlags = flags;
		vi.lastPattern = p;
		vi.lastPatternText = pat;
		int subs = 0;
		int changed = 0;
		int lastRow = -1;
		boolean all = false;
		boolean stop = false;
		for(int r = r1-1; r <= r2-1 && !stop; r++) {
			String line = vi.line(r);
			Matcher m = p.matcher(line);
			StringBuilder out = new StringBuilder();
			int at = 0;
			int here = 0;
			while( m.find() ) {
				if( confirm && !all ) {
					vi.setCursor(r, Vi.mstart(m));
					int a = vi.ask("replace with "+rep+" (y/n/a/q/l)?");
					if( a == 'q' || a == 0 ) {
						stop = true;
						break;
					}
					if( a == 'n' ) {
						if( !global ) {
							break;
						}
						continue;
					}
					if( a == 'a' ) {
						all = true;
					}
					if( a == 'l' ) {
						stop = true;
					}
				}
				String with;
				try {
					with = replacement(rep, m, r);
				} catch( Expr.Error x ) {
					fail(x.getMessage());
					return;
				}
				out.append(line, at, Vi.mstart(m)).append(with);
				at = Vi.mend(m);
				here++;
				if( !global || stop ) {
					break;
				}
				if( Vi.mend(m) == Vi.mstart(m) && Vi.mend(m) >= line.length() ) {
					break;
				}
			}
			if( here > 0 ) {
				out.append(line.substring(at));
				String result = out.toString().replace('\r', '\n');
				vi.change(r, 0, r, line.length(), result);
				int extra = 0;
				for(int i = result.indexOf('\n'); i >= 0; i = result.indexOf('\n', i+1)) {
					extra++;
				}
				r += extra;
				r2 += extra;
				subs += here;
				changed++;
				lastRow = r;
			}
		}
		if( subs == 0 ) {
			if( !quiet && !stop ) {
				fail("E486: Pattern not found: "+pat);
			}
			return;
		}
		vi.setCursor(lastRow, 0);
		vi.col = vi.firstNonBlank(vi.row);
		vi.want = vi.col;
		vi.msg = subs+(subs == 1 ? " substitution" : " substitutions")+" on "+changed+(changed == 1 ? " line" : " lines");
	}

	/** a ~ in a replacement is the replacement the last :s used */
	private String previous(String rep) {
		if( rep.indexOf('~') < 0 ) {
			return rep;
		}
		String before = vi.lastSubReplace == null ? "" : vi.lastSubReplace;
		StringBuilder sb = new StringBuilder();
		for(int i = 0; i < rep.length(); i++) {
			char c = rep.charAt(i);
			if( c == '\\' && i+1 < rep.length() ) {
				sb.append(c).append(rep.charAt(++i));
			} else if( c == '~' ) {
				sb.append(before);
			} else {
				sb.append(c);
			}
		}
		return sb.toString();
	}

	/** what one match is replaced with: the replacement, or the value of the expression if it starts with \= */
	private String replacement(String rep, Matcher m, int row) {
		if( !rep.startsWith("\\=") ) {
			return expand(rep, m);
		}
		return Expr.eval(rep.substring(2), new Expr.Context() {
			@Override
			public String submatch(int n) {
				return Vi.mgroup(m, n);
			}

			@Override
			public long line(String what) {
				return what.equals("$") ? vi.lines() : what.equals(".") ? row+1 : vi.markRow(what.isEmpty() ? '.' : what.charAt(0))+1;
			}
		});
	}

	/** what a match is replaced with: & is the match, \1 to \9 the groups, \n \r a line break, \t a tab, and the case changes u U l L e E after a backslash */
	static String expand(String rep, Matcher m) {
		StringBuilder sb = new StringBuilder();
		char once = 0;
		char mode = 0;
		for(int i = 0; i < rep.length(); i++) {
			char c = rep.charAt(i);
			String piece = null;
			if( c == '&' ) {
				piece = Vi.mgroup(m, 0);
			} else if( c == '\\' && i+1 < rep.length() ) {
				char n = rep.charAt(++i);
				if( n >= '0' && n <= '9' ) {
					int g = n-'0';
					piece = Vi.mgroup(m, g);
				} else if( n == 'n' || n == 'r' ) {
					piece = "\n";
				} else if( n == 't' ) {
					piece = "\t";
				} else if( n == 'u' || n == 'l' ) {
					once = n;
					continue;
				} else if( n == 'U' || n == 'L' ) {
					mode = n;
					continue;
				} else if( n == 'e' || n == 'E' ) {
					mode = 0;
					continue;
				} else {
					piece = String.valueOf(n);
				}
			} else {
				piece = String.valueOf(c);
			}
			if( mode == 'U' ) {
				piece = piece.toUpperCase();
			} else if( mode == 'L' ) {
				piece = piece.toLowerCase();
			}
			if( once != 0 && !piece.isEmpty() ) {
				piece = (once == 'u' ? piece.substring(0, 1).toUpperCase() : piece.substring(0, 1).toLowerCase())+piece.substring(1);
				once = 0;
			}
			sb.append(piece);
		}
		return sb.toString();
	}

	// ------------------------------------------------------------------ global

	private void global(String rest, int r1, int r2, boolean invert) throws IOException {
		String b = rest.trim();
		if( b.isEmpty() ) {
			fail("E35: No previous regular expression");
			return;
		}
		char d = b.charAt(0);
		if( Character.isLetterOrDigit(d) || d == '\\' || d == '"' || d == '|' ) {
			fail("E146: Regular expressions can't be delimited by letters");
			return;
		}
		String old = s;
		int save = pos;
		s = b;
		pos = 1;
		String pat = until(d);
		String cmd = s.substring(Math.min(pos, s.length())).trim();
		s = old;
		pos = save;
		if( pat.isEmpty() ) {
			pat = vi.lastPatternText;
		}
		if( !vi.setPattern(pat) ) {
			return;
		}
		if( cmd.isEmpty() ) {
			cmd = "p";
		}
		Pattern p = vi.lastPattern;
		List<Vi.Mark> ms = new ArrayList<>();
		for(int r = r1-1; r <= r2-1; r++) {
			if( p.matcher(vi.line(r)).find() != invert ) {
				ms.add(vi.mark(r, 0));
			}
		}
		if( ms.isEmpty() ) {
			vi.release(ms);
			fail((invert ? "E538: Pattern found in every line: " : "E486: Pattern not found: ")+pat);
			return;
		}
		String keepLast = lastCommand;
		try {
			for(Vi.Mark m : ms) {
				if( m.gone || vi.quit ) {
					continue;
				}
				vi.setCursor(m.row, 0);
				String saved = s;
				int sp = pos;
				exec(cmd);
				s = saved;
				pos = sp;
			}
		} finally {
			vi.release(ms);
			lastCommand = keepLast;
		}
	}

	// ------------------------------------------------------------------ move, copy, sort, set

	private void moveOrCopy(boolean move, String arg, int r1, int r2) {
		String old = s;
		int save = pos;
		s = arg;
		pos = 0;
		bad = false;
		Integer dest = address();
		s = old;
		pos = save;
		if( bad ) {
			return;
		}
		if( dest == null || dest < 0 || dest > vi.lines() ) {
			fail("E16: Invalid range");
			return;
		}
		int n = r2-r1+1;
		if( move && dest >= r1 && dest < r2 ) {
			fail("E134: Cannot move a range of lines into itself");
			return;
		}
		String block = vi.slice(r1-1, 0, r2-1, vi.len(r2-1));
		if( move && (dest == r2 || dest == r1-1) ) {
			vi.setCursor(r2-1, 0);
			return;
		}
		if( dest == 0 ) {
			vi.insertText(0, 0, block+"\n");
		} else {
			vi.insertText(dest-1, vi.len(dest-1), "\n"+block);
		}
		int landed = dest;
		if( move ) {
			int start = dest < r1 ? r1+n : r1;
			Vi.Span sp = new Vi.Span();
			sp.line = true;
			sp.r1 = start-1;
			sp.r2 = start-1+n-1;
			int row = vi.row;
			vi.delete(sp, '_');
			vi.row = row;
			landed = dest < r1 ? dest+n : dest;
		} else {
			landed = dest+n;
		}
		vi.setCursor(landed-1, 0);
		vi.col = vi.firstNonBlank(vi.row);
		vi.want = vi.col;
	}

	private void sort(boolean reverse, String arg, int r1, int r2) {
		boolean numeric = arg.indexOf('n') >= 0;
		boolean fold = arg.indexOf('i') >= 0;
		boolean unique = arg.indexOf('u') >= 0;
		List<String> lines = new ArrayList<>();
		for(int r = r1-1; r <= r2-1; r++) {
			lines.add(vi.line(r));
		}
		Pattern num = Pattern.compile("-?\\d+");
		java.util.Comparator<String> cmp = (a, b)->{
			if( numeric ) {
				Matcher x = num.matcher(a);
				Matcher y = num.matcher(b);
				boolean hx = x.find();
				boolean hy = y.find();
				if( hx && hy ) {
					return Long.compare(Long.parseLong(x.group()), Long.parseLong(y.group()));
				}
				return hx == hy ? 0 : hx ? 1 : -1;
			}
			return fold ? a.compareToIgnoreCase(b) : a.compareTo(b);
		};
		Collections.sort(lines, reverse ? cmp.reversed() : cmp);
		if( unique ) {
			List<String> u = new ArrayList<>();
			for(String l : lines) {
				if( u.isEmpty() || cmp.compare(u.get(u.size()-1), l) != 0 ) {
					u.add(l);
				}
			}
			lines = u;
		}
		vi.change(r1-1, 0, r2-1, vi.len(r2-1), String.join("\n", lines));
		vi.setCursor(r1-1, 0);
	}

	private void set(String arg) {
		if( arg.isEmpty() ) {
			vi.msg = "ts="+vi.opt.tabStop+" sw="+vi.opt.shiftWidth+(vi.opt.autoIndent ? " ai" : " noai")+(vi.opt.expandTab ? " et" : " noet")
				+(vi.opt.ignoreCase ? " ic" : " noic")+(vi.opt.smartCase ? " scs" : " noscs")+(vi.opt.wrapScan ? " ws" : " nows")+(vi.opt.number ? " nu" : " nonu");
			return;
		}
		for(String item : arg.split("\\s+")) {
			String name = item;
			String val = null;
			int eq = item.indexOf('=');
			if( eq > 0 ) {
				name = item.substring(0, eq);
				val = item.substring(eq+1);
			}
			boolean on = true;
			boolean toggle = false;
			if( name.endsWith("!") ) {
				toggle = true;
				name = name.substring(0, name.length()-1);
			} else if( name.endsWith("?") ) {
				vi.msg = name.substring(0, name.length()-1)+"="+show(name.substring(0, name.length()-1));
				continue;
			} else if( name.startsWith("no") && !name.equals("number") && !name.equals("nu") ) {
				on = false;
				name = name.substring(2);
			} else if( name.startsWith("inv") ) {
				toggle = true;
				name = name.substring(3);
			}
			if( !option(name, on, toggle, val) ) {
				fail("E518: Unknown option: "+item);
				return;
			}
		}
	}

	private String show(String name) {
		switch( name ) {
		case "ts":
		case "tabstop":
			return String.valueOf(vi.opt.tabStop);
		case "sw":
		case "shiftwidth":
			return String.valueOf(vi.opt.shiftWidth);
		case "tw":
		case "textwidth":
			return String.valueOf(vi.opt.textWidth);
		case "so":
		case "scrolloff":
			return String.valueOf(vi.opt.scrollOff);
		default:
			return "";
		}
	}

	private boolean option(String name, boolean on, boolean toggle, String val) {
		Vi.Options o = vi.opt;
		switch( name ) {
		case "ic":
		case "ignorecase":
			o.ignoreCase = toggle ? !o.ignoreCase : on;
			return true;
		case "scs":
		case "smartcase":
			o.smartCase = toggle ? !o.smartCase : on;
			return true;
		case "ws":
		case "wrapscan":
			o.wrapScan = toggle ? !o.wrapScan : on;
			return true;
		case "nu":
		case "number":
			o.number = toggle ? !o.number : on;
			return true;
		case "ai":
		case "autoindent":
			o.autoIndent = toggle ? !o.autoIndent : on;
			return true;
		case "et":
		case "expandtab":
			o.expandTab = toggle ? !o.expandTab : on;
			return true;
		case "hls":
		case "hlsearch":
			o.hlSearch = toggle ? !o.hlSearch : on;
			return true;
		case "wrap":
			o.wrap = toggle ? !o.wrap : on;
			return true;
		case "top":
		case "tildeop":
			o.tildeOp = toggle ? !o.tildeOp : on;
			return true;
		case "list":
			o.list = toggle ? !o.list : on;
			return true;
		case "is":
		case "incsearch":
			o.incSearch = toggle ? !o.incSearch : on;
			return true;
		case "si":
		case "smartindent":
			o.smartIndent = toggle ? !o.smartIndent : on;
			return true;
		case "rnu":
		case "relativenumber":
			o.relativeNumber = toggle ? !o.relativeNumber : on;
			return true;
		case "tw":
		case "textwidth":
		case "so":
		case "scrolloff": {
			if( val == null ) {
				vi.msg = name+"="+show(name);
				return true;
			}
			try {
				int n = Integer.parseInt(val);
				if( n < 0 || n > 1000 ) {
					fail("E474: Invalid argument: "+name+"="+val);
					return true;
				}
				if( name.startsWith("t") ) {
					o.textWidth = n;
				} else {
					o.scrollOff = n;
				}
			} catch( NumberFormatException x ) {
				fail("E521: Number required after =: "+name+"="+val);
			}
			return true;
		}
		case "ts":
		case "tabstop":
		case "sw":
		case "shiftwidth": {
			if( val == null ) {
				vi.msg = name+"="+show(name);
				return true;
			}
			try {
				int n = Integer.parseInt(val);
				if( n < 1 || n > 64 ) {
					fail("E474: Invalid argument: "+name+"="+val);
					return true;
				}
				if( name.startsWith("t") ) {
					o.tabStop = n;
				} else {
					o.shiftWidth = n;
				}
			} catch( NumberFormatException e ) {
				fail("E521: Number required after =: "+name+"="+val);
			}
			return true;
		}
		default:
			return false;
		}
	}
}
