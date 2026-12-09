# Changelog

## 2026-12-08: on parley-term, no Lanterna

- vi draws on parley-term's `Screen` through fsh's `FullScreen` and takes its keys from the session's terminal (`ViView(FullScreen, Vi)`), so `edit --with vi` works on a browser terminal (parley-fsh-web) as well as on a console or an ssh session. `ViView.key` maps a parley-term `Key`.
- An Esc that comes together with the next key (typed fast, or pasted) is an Esc and then the key, not Alt and the key, which vi has no use for.
- Removed: Lanterna, the Lanterna `Tui` and Scribe's `SuspendGuard` from the plugin jar. The terminal is in raw mode while vi runs, so the Ctrl keys arrive as keys.

## 2026-11-28: the build installs the plugin

- `mvn package` copies the `-plugin` jar to `~/.parley/fsh/plugins` as `parley-fsh-vi.jar` (the copy step is in parley-parent). `-Dparley.fsh.plugins.skipInstall=true` turns the copy off (CI, release builds); `-Dparley.fsh.plugins.dir=DIR` copies somewhere else.

## 2026-11-28: startup file

- vi does `$VIRC` or `~/.virc` when it starts, and `:source file` does any file: ex commands one per line, `"` for comments. A line that fails is reported with its number and the rest still run. A file that sources itself stops at 10 deep.

## 2026-11-28: mappings, abbreviations, more ex

- `:map :nmap :vmap :imap`, the `noremap` forms, `:unmap` and `:mapclear`; recursive mappings are looked through to 20 deep. The code is in `KeyMaps`.
- `:ab`, `:unab`, `:abclear`: abbreviations in insert mode.
- `:@x` runs the lines of a register as ex commands; `:@:` repeats the last one.
- `:retab[!] [N]`, `:center`, `:left`, `:right`; `|` ends a command and starts the next (`:g`, `:normal` and `:!` take it as part of their argument).
- `:s` replacement `~` (the previous replacement) and `\=expression`; the evaluator is `Expr`.
- Not built: folds, `:split`, `:next` and several buffers (the editor holds one file).

## 2026-11-28: insert keys, formatting, filters

- Insert mode: `Ctrl-A` (insert what was last inserted), `Ctrl-@` (the same, then leave), `Ctrl-Y` and `Ctrl-E` (the character above or below), `Ctrl-O` (one normal command), `Ctrl-N` and `Ctrl-P` (complete the word from the words in the text).
- Operators: `gq` and `gw` (format to `textwidth`, or 79), `=` (indent as the line before, one more after a `{`), `!` (filter through a command), `g?` (rot13); the option `tildeop` makes `~` an operator.
- `:!cmd`, `:range!cmd` (filter), `:r !cmd`, `:w !cmd`: the command runs on the machine fsh runs on, with `/bin/sh -c` (`cmd /c` on Windows), and is stopped after 30 seconds.
- The registers `":` (the last ex command) and `"/` (the last search pattern).

## 2026-11-28: options and patterns

- Options: `wrap` (on by default: a long line goes on in the next screen line), `list`, `hlsearch` (matches underlined, `:noh` clears), `incsearch`, `smartindent`, `relativenumber` (with `number` the cursor's line shows its own number), `textwidth` and `scrolloff`.
- Patterns: `\{n,m}`, `\{-n,m}`, `\v`, `\%(`, `\zs`, `\ze`, `\@=`, `\@!`, `\@<=`, `\@<!`, `\c`, `\C`.
- Keys that ended while in visual mode leave the mode alone (so a screen can be drawn from a script).

## 2026-11-28: jumps, change marks, z and g commands

- `Ctrl-O` and `Tab` go back and forward in the jump list; the marks `. ^ [ ]` and `A`-`Z` work; `g;` and `g,` go through the places the text changed; `gi` inserts where insert last ended; `gv` selects again; `ga` says the character's code.
- `zt zz zb` and `z<CR> z. z-` move the view (a count goes to that line first). Folds (`zf zo zc ...`) are not supported.

## 2026-11-28: visual block

- `Ctrl-V` starts visual block mode: `d x D y Y p P c C I A r u U ~ o O $` on a rectangle of screen columns (a tab is as wide as it is drawn). `I`, `A` and `c` type once and the text goes in every line of the block (`I` and `c` skip lines too short to reach it, `A` pads them, `$A` appends at each line's end). A yanked block is put back as a rectangle. `.` repeats a block change on the same shape. The code is in `Block`.
- Classes are no longer `final`.

## 2026-11-28: dot repeats a visual change

- `.` repeats a change made on a visual selection (`d`, `c`, `>`, `U`, `r`, `J`, `p` ...) on the same amount of text from the cursor: the same number of characters on one line, the same number of lines otherwise. `y` and `:` are not repeated.

## 2026-11-28: first version

- A vi plugin for fsh's `edit` (`edit --with vi`): normal, insert, replace, visual and `:` modes, counts, operators and text objects, registers, marks, macros, dot, undo and redo, `/` search, and the ex commands listed in the README.
- Saves with Scribe's `Stored`; undo is Scribe's `Document`.
