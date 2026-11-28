# Changelog

## 2026-11-28: options and patterns

- Options: `wrap` (on by default: a long line goes on in the next screen line), `list`, `hlsearch` (matches underlined, `:noh` clears), `incsearch`, `smartindent`, `relativenumber` (with `number` the cursor's line shows its own number), `textwidth` and `scrolloff`.
- Patterns: `\\{n,m}`, `\\{-n,m}`, `\\v`, `\\%(`, `\\zs`, `\\ze`, `\\@=`, `\\@!`, `\\@<=`, `\\@<!`, `\\c`, `\\C`.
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
