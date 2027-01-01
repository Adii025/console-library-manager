# Console Library Manager

## Build and run (from the folder containing LibraryApp.java)
    javac --release 17 LibraryApp.java
    java LibraryApp
    java LibraryApp --self-test

Verified with OpenJDK / javac 17.0.21.1 on Ubuntu 24.04. No dependencies.

## Design
- `Book`: one copy. Validates ID and title; controls borrow/return transitions.
- `Library`: the collection. Unique IDs, lookup, insertion order, search, save, load.
- `ConsoleMenu`: reads lines, parses integers, calls `Library`, prints results and errors. No book rules live here. Its input and output are injected, so menu behaviour is tested without a keyboard.

## File format
UTF-8 text, one book per line: `ID<TAB>title<TAB>AVAILABLE|BORROWED`. No header. An empty file is an empty library. Saving never overwrites. Loading builds a temporary library and replaces the active one only if every line is valid.

## Requirement checklist
- [x] Unique positive IDs, trimmed 1-120 unit titles, two statuses, repeated titles allowed
- [x] Invalid values rejected before state changes
- [x] Add, list, search, borrow, return, save, load, exit; clean EOF
- [x] Case-insensitive (Locale.ROOT) search; blank rejected; no-match message; insertion order
- [x] Duplicate, missing and repeated-transition operations rejected
- [x] UTF-8 tab-separated, create-new-only save; partial-write failure reported
- [x] Validated load with line numbers; active state preserved
- [x] 43 behaviour checks (test-output.txt)
- [x] Responsibilities explained above

## Bug diagnosed and fixed
The starter checked `title.isBlank()` on the raw title but stored `title.trim()`. These treat whitespace differently: `"\u0001"` is not blank, yet `trim()` removes it, so an empty title was stored. A small reproduction printed `passes old check=true storedLength=0`. The fix validates the trimmed value; the self-test includes this input.

A related gap: the starter's load rejected invalid UTF-8 without a line number. Load now decodes line by line.

## Limitations
- Unsaved changes are lost on exit, EOF or load, with no confirmation.
- A failed save may leave a partial file. A truncated file could still parse, so delete it after any save error. The partial-write path was not fault-tested.
- Console input uses the platform default charset; non-ASCII titles may need a UTF-8 terminal.
- A UTF-8 byte-order mark makes line 1 invalid.
- Single user, in memory; loads read the whole file.

## AI use
Code, tests and this document were drafted with an AI assistant (Claude). TODO: describe what you reviewed, ran and changed yourself.
