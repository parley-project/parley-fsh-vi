# parley-fsh-vi

A vi for [fsh](../parley-fsh)'s `edit` command: an fsh plugin (one jar in a plugin folder) that
implements `EditorProvider`. Like [Scribe](../parley-fsh-scribe) it edits a file **where it is**, on
any file system fsh is connected to, and saves it with Scribe's safe save (a check that the file
has not changed, the lock, line endings and final newline kept). It shares Scribe's `Stored`,
`Document` (undo).

```
parley:mx1> edit --list
parley:mx1> edit --with vi /mx1/etc/aliases
parley:mx1> alias edit='edit --with vi'
```

## Installing

Install `parley-fsh-scribe` first (`mvn install` there), then `mvn package` here: it copies the plugin
jar to `~/.parley/fsh/plugins` as `parley-fsh-vi.jar`. (`-Dparley.fsh.plugins.skipInstall=true` turns the copy off (CI, release builds); `-Dparley.fsh.plugins.dir=DIR` copies somewhere else.) For everyone, put
`target/parley-fsh-vi-VERSION-plugin.jar` in `/usr/local/lib/parley/fsh/plugins`. Start fsh again; `plugins` lists it under "editors".

## What it does

1. Modes: normal, insert, replace (`R`), visual (`v`, `V`) and the `:` command line.
2. Motions with counts: `h j k l w W b B e E ge 0 ^ $ f F t T ; , % { } ( ) H M L G gg`, `/ ? n N * #`, marks `` ma 'a `a ``.
3. Operators: `d c y > < = ! g~ gu gU g? gq gw`, doubled for lines, with motions and text objects (`iw aw i" a" i( a( i{ a{ i[ a[ i< a< ip ap`).
4. Other editing: `x X D C s S r ~ J gJ p P . u Ctrl-R Ctrl-A Ctrl-X`, `i a I A o O gi`. Insert mode: `Ctrl-W Ctrl-U Ctrl-T Ctrl-D Ctrl-V Ctrl-R Ctrl-A Ctrl-@ Ctrl-Y Ctrl-E Ctrl-O Ctrl-N Ctrl-P`.
5. Registers: `""`, `"/`, `":`, `"0`, `"1`-`"9`, `"-`, `"a`-`"z` (`"A` appends), `"_`; macros `q` and `@`.
6. Ex commands: `:w :wq :x :q :q! :e! :r :! :s :& :g :v :d :y :pu :m :t :co :j :> :< :normal :set :noh :u :red :k :f := :nu :p :reg :sort`, with ranges (`%`, `.`, `$`, numbers, `'a`, `/pat/`, `+n`, `;`).
7. `:s` flags `g c i I e &`, with `& \1`-`\9 \n \r \t \u \U \l \L \e \E` in the replacement. `:g` is one undo.
8. Options (`:set`): `ai et ic scs ws nu rnu sw ts tw so wrap list hls is si`.
9. Patterns: `\{n,m}` `\{-n,m}` `\v` `\%(` `\zs` `\ze` `\@=` `\@!` `\@<=` `\@<!` `\c` `\C`; `hls` draws the matches, `is` shows where a search being typed goes.
10. `.` repeats a change made on a selection, on the same amount of text from the cursor.
11. Visual block (`Ctrl-V`): `d x D y p P c C I A r u U ~ o O $`, put back as a rectangle with short lines padded; columns are screen columns, so tabs line up. `>` `<` `J` work on the whole lines of the block.
12. Mappings: `:map :nmap :vmap :imap` and the `noremap` forms, `:unmap`, `:mapclear` (`<Esc> <CR> <C-x> <Space> <lt>` are written as in `:normal`). A key that starts a longer mapping waits for the next key; there is no timeout. Abbreviations in insert mode: `:ab lhs rhs`, `:unab`, `:abclear` (the word before the cursor is replaced when you type a non-word character, `<CR>`, `<Tab>` or `<Esc>`).
13. More ex: `:@x` (run a register as ex commands), `:@:`, `:retab[!] [N]`, `:center :left :right`, `|` between commands, `:s` with `~` (the last replacement) and `\=expr` (numbers, strings, `. + - * / %`, comparisons, `?:`, `submatch() line() toupper() tolower() len() strpart() repeat() trim() str2nr() abs()`).
14. Startup file: when vi starts it does the lines of the file named by the environment variable `VIRC`, or else `~/.virc`, as ex commands (`set`, `map`, `ab` ...; a blank line or a line starting with `"` does nothing). A bad line is shown as `line N: message` and the rest still run. `:source file` does the same for any file (relative to the edited file's folder, or `~/`).
15. More than one file, as in `vi a b` (`edit --with vi a b`, a pattern such as `*.xml` names every match): one session with an argument list. `:n[!] [files]` (with names, a new list), `:N`, `:prev`, `:rew`, `:fir`, `:la`, `:args` (the one being edited in brackets), `:wn`, `:wN`; `:q` says "E173: N more files to edit" once and the next one leaves, `:q!` leaves at once; going on with changes unsaved is E37 unless `!`; `:f` adds "(file 2 of 3)". Registers and the search are kept from one file to the next, undo and marks are not.
16. `ZZ` and `ZQ`. A failed save keeps a copy of the text, and says where.

## Not yet

1. Folds (`zf zo zc ...`), more than one window (`:split`, buffers, `:e other`).
2. `Ctrl-E` and `Ctrl-Y` only scroll the view; searches and patterns work on one line.

## Building

`mvn package` (Java 11). The plugin jar includes the Scribe classes it uses (`Stored`, `Document`); it draws with parley-term, which fsh runs on, so there is no Lanterna. It runs on the session's own terminal, so `edit --with vi` works on a console, over ssh and in a browser terminal.
