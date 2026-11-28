# Changelog

## 2026-11-28: dot repeats a visual change

- `.` repeats a change made on a visual selection (`d`, `c`, `>`, `U`, `r`, `J`, `p` ...) on the same amount of text from the cursor: the same number of characters on one line, the same number of lines otherwise. `y` and `:` are not repeated.

## 2026-11-28: first version

- A vi plugin for fsh's `edit` (`edit --with vi`): normal, insert, replace, visual and `:` modes, counts, operators and text objects, registers, marks, macros, dot, undo and redo, `/` search, and the ex commands listed in the README.
- Saves with Scribe's `Stored`; undo is Scribe's `Document`.
