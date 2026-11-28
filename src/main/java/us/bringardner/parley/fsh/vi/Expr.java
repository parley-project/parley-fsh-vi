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

import java.util.function.IntFunction;

/**
 * The small expression language of {@code :s/pat/\=expr/}: numbers, strings in single or double quotes,
 * the operators {@code . .. + - * / % == != < > <= >= && || ! ?:} and parentheses, and the functions
 * submatch(n) line('.') line('$') toupper tolower len strlen strpart repeat trim str2nr abs. A value is a
 * Long or a String.
 */
public class Expr {

	/** what the expression can ask of its surroundings */
	public interface Context {
		/** text of group n of the match */
		String submatch(int n);

		/** the line number named by . or $ (or a mark) */
		long line(String what);
	}

	/** the expression is wrong */
	public static class Error extends RuntimeException {
		private static final long serialVersionUID = 1L;

		Error(String m) {
			super(m);
		}
	}

	private final String s;
	private final Context ctx;
	private int pos;

	private Expr(String s, Context ctx) {
		this.s = s;
		this.ctx = ctx;
	}

	/** the text the expression comes to */
	public static String eval(String expr, Context ctx) {
		Expr e = new Expr(expr, ctx);
		Object v = e.ternary();
		e.blanks();
		if( e.pos < e.s.length() ) {
			throw new Error("E15: Invalid expression: "+expr);
		}
		return text(v);
	}

	static String text(Object v) {
		return v.toString();
	}

	static long number(Object v) {
		if( v instanceof Long ) {
			return (Long)v;
		}
		String t = ((String)v).trim();
		int i = 0;
		if( i < t.length() && (t.charAt(i) == '-' || t.charAt(i) == '+') ) {
			i++;
		}
		while( i < t.length() && Character.isDigit(t.charAt(i)) ) {
			i++;
		}
		try {
			return i == 0 ? 0 : Long.parseLong(t.substring(0, i));
		} catch( NumberFormatException e ) {
			return 0;
		}
	}

	private void blanks() {
		while( pos < s.length() && Character.isWhitespace(s.charAt(pos)) ) {
			pos++;
		}
	}

	private boolean eat(String t) {
		blanks();
		if( s.startsWith(t, pos) ) {
			pos += t.length();
			return true;
		}
		return false;
	}

	/** an operator that is not the start of a longer one */
	private boolean eatOp(String t, String... notFollowedBy) {
		blanks();
		if( !s.startsWith(t, pos) ) {
			return false;
		}
		for(String n : notFollowedBy) {
			if( s.startsWith(n, pos+t.length()) ) {
				return false;
			}
		}
		pos += t.length();
		return true;
	}

	private Object ternary() {
		Object c = or();
		if( eat("?") ) {
			Object a = ternary();
			if( !eat(":") ) {
				throw new Error("E109: Missing ':' after '?'");
			}
			Object b = ternary();
			return number(c) != 0 ? a : b;
		}
		return c;
	}

	private Object or() {
		Object l = and();
		while( eat("||") ) {
			Object r = and();
			l = number(l) != 0 || number(r) != 0 ? 1L : 0L;
		}
		return l;
	}

	private Object and() {
		Object l = compare();
		while( eat("&&") ) {
			Object r = compare();
			l = number(l) != 0 && number(r) != 0 ? 1L : 0L;
		}
		return l;
	}

	private Object compare() {
		Object l = concat();
		for(;;) {
			String op = null;
			for(String t : new String[] {"==", "!=", "<=", ">=", "<", ">"}) {
				if( eat(t) ) {
					op = t;
					break;
				}
			}
			if( op == null ) {
				return l;
			}
			Object r = concat();
			int c = l instanceof String && r instanceof String ? ((String)l).compareTo((String)r) : Long.compare(number(l), number(r));
			boolean b;
			switch( op ) {
			case "==":
				b = c == 0;
				break;
			case "!=":
				b = c != 0;
				break;
			case "<=":
				b = c <= 0;
				break;
			case ">=":
				b = c >= 0;
				break;
			case "<":
				b = c < 0;
				break;
			default:
				b = c > 0;
				break;
			}
			l = b ? 1L : 0L;
		}
	}

	private Object concat() {
		Object l = add();
		for(;;) {
			if( eatOp("..") || eatOp(".", ".") ) {
				l = text(l)+text(add());
			} else {
				return l;
			}
		}
	}

	private Object add() {
		Object l = mul();
		for(;;) {
			if( eat("+") ) {
				l = number(l)+number(mul());
			} else if( eat("-") ) {
				l = number(l)-number(mul());
			} else {
				return l;
			}
		}
	}

	private Object mul() {
		Object l = unary();
		for(;;) {
			if( eat("*") ) {
				l = number(l)*number(unary());
			} else if( eat("/") ) {
				long d = number(unary());
				l = d == 0 ? 0L : number(l)/d;
			} else if( eat("%") ) {
				long d = number(unary());
				l = d == 0 ? 0L : number(l)%d;
			} else {
				return l;
			}
		}
	}

	private Object unary() {
		if( eat("!") ) {
			return number(unary()) == 0 ? 1L : 0L;
		}
		if( eat("-") ) {
			return -number(unary());
		}
		if( eat("+") ) {
			return number(unary());
		}
		return primary();
	}

	private Object primary() {
		blanks();
		if( pos >= s.length() ) {
			throw new Error("E15: Invalid expression: "+s);
		}
		char c = s.charAt(pos);
		if( c == '(' ) {
			pos++;
			Object v = ternary();
			if( !eat(")") ) {
				throw new Error("E110: Missing ')'");
			}
			return v;
		}
		if( Character.isDigit(c) ) {
			int st = pos;
			while( pos < s.length() && Character.isDigit(s.charAt(pos)) ) {
				pos++;
			}
			return Long.parseLong(s.substring(st, pos));
		}
		if( c == '\'' ) {
			StringBuilder sb = new StringBuilder();
			pos++;
			while( pos < s.length() ) {
				char d = s.charAt(pos++);
				if( d == '\'' ) {
					if( pos < s.length() && s.charAt(pos) == '\'' ) {
						sb.append('\'');
						pos++;
						continue;
					}
					return sb.toString();
				}
				sb.append(d);
			}
			throw new Error("E115: Missing quote: "+s);
		}
		if( c == '"' ) {
			StringBuilder sb = new StringBuilder();
			pos++;
			while( pos < s.length() ) {
				char d = s.charAt(pos++);
				if( d == '"' ) {
					return sb.toString();
				}
				if( d == '\\' && pos < s.length() ) {
					char n = s.charAt(pos++);
					sb.append(n == 'n' ? '\n' : n == 't' ? '\t' : n == 'r' ? '\r' : n == 'e' ? (char)27 : n);
				} else {
					sb.append(d);
				}
			}
			throw new Error("E114: Missing quote: "+s);
		}
		if( Character.isLetter(c) ) {
			int st = pos;
			while( pos < s.length() && (Character.isLetterOrDigit(s.charAt(pos)) || s.charAt(pos) == '_') ) {
				pos++;
			}
			String name = s.substring(st, pos);
			if( !eat("(") ) {
				throw new Error("E121: Undefined variable: "+name);
			}
			java.util.List<Object> args = new java.util.ArrayList<>();
			if( !eat(")") ) {
				do {
					args.add(ternary());
				} while( eat(",") );
				if( !eat(")") ) {
					throw new Error("E116: Invalid arguments for function "+name);
				}
			}
			return call(name, args);
		}
		throw new Error("E15: Invalid expression: "+s);
	}

	private Object call(String name, java.util.List<Object> a) {
		IntFunction<Object> arg = i -> {
			if( i >= a.size() ) {
				throw new Error("E119: Not enough arguments for function: "+name);
			}
			return a.get(i);
		};
		switch( name ) {
		case "submatch":
			return ctx.submatch((int)number(arg.apply(0)));
		case "line":
			return ctx.line(text(arg.apply(0)));
		case "toupper":
			return text(arg.apply(0)).toUpperCase();
		case "tolower":
			return text(arg.apply(0)).toLowerCase();
		case "len":
		case "strlen":
			return (long)text(arg.apply(0)).length();
		case "strpart": {
			String t = text(arg.apply(0));
			int from = (int)Math.max(0, Math.min(t.length(), number(arg.apply(1))));
			int len = a.size() > 2 ? (int)Math.max(0, number(a.get(2))) : t.length();
			return t.substring(from, (int)Math.min(t.length(), (long)from+len));
		}
		case "repeat": {
			String t = text(arg.apply(0));
			long n = Math.max(0, Math.min(10000, number(arg.apply(1))));
			StringBuilder sb = new StringBuilder();
			for(long i = 0; i < n; i++) {
				sb.append(t);
			}
			return sb.toString();
		}
		case "trim":
			return text(arg.apply(0)).trim();
		case "str2nr":
			return number(text(arg.apply(0)));
		case "abs":
			return Math.abs(number(arg.apply(0)));
		default:
			throw new Error("E117: Unknown function: "+name);
		}
	}
}
