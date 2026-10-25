# AGENTS.md

## Zig Development

Always use `zigdoc` to discover APIs for the Zig standard library and any third-party dependencies.

Examples:
```bash
zigdoc std.fs
zigdoc std.posix.getuid
zigdoc ghostty-vt.Terminal
zigdoc vaxis.Window
```

## Common Zig Patterns

These patterns reflect current Zig APIs and may differ from older documentation.

**ArrayList:**
```zig
var list: std.ArrayList(u32) = .empty;
defer list.deinit(allocator);
try list.append(allocator, 42);
```

**stdout/stderr Writer:**
```zig
var buf: [4096]u8 = undefined;
const writer = std.fs.File.stdout().writer(&buf);
defer writer.flush() catch {};
try writer.print("hello {s}\n", .{"world"});
```

**build.zig executable/test:**
```zig
b.addExecutable(.{
    .name = "foo",
    .root_module = b.createModule(.{
        .root_source_file = b.path("src/main.zig"),
        .target = target,
        .optimize = optimize,
    }),
});
```

## Zig Code Style

**Naming:**
- `camelCase` for functions and methods
- `snake_case` for variables and parameters
- `PascalCase` for types, structs, and enums
- `SCREAMING_SNAKE_CASE` for constants

**Struct initialization:** Prefer explicit type annotation with anonymous literals:
```zig
const foo: Type = .{ .field = value };  // Good
const foo = Type{ .field = value };     // Avoid
```

**File structure:**
1. `//!` doc comment describing the module
2. `const Self = @This();` (for self-referential types)
3. Imports: `std` → `builtin` → project modules
4. `const log = std.log.scoped(.module_name);`

**Functions:** Order methods as `init` → `deinit` → public API → private helpers

**Memory:** Pass allocators explicitly, use `errdefer` for cleanup on error

**Documentation:** Use `///` for public API, `//` for implementation notes. Always explain *why*, not just *what*.

**Tests:** Inline in the same file, register in src/main.zig test block

## Safety Conventions

Inspired by [TigerStyle](https://github.com/tigerbeetle/tigerbeetle/blob/main/docs/TIGER_STYLE.md).

**Assertions:**
- Add assertions that catch real bugs, not trivially true statements
- Focus on API boundaries and state transitions where invariants matter
- Good: bounds checks, null checks before dereference, state machine transitions
- Avoid: asserting something immediately after setting it, checking internal function arguments

**Function size:**
- Soft limit of 70 lines per function
- Centralize control flow (switch/if) in parent functions
- Push pure computation to helper functions

**Comments:**
- Explain *why* the code exists, not *what* it does
- Document non-obvious thresholds, timing values, protocol details

## UI: no labels that repeat what the reader knows

The user should not have to point out each redundant element one at a time.
`python3 tools/ui_slop.py` encodes the five rules below; `python3 test/test_ui_slop.py`
proves the tool catches the real regressions and does not cry wolf on clean code.

**L1 — a label that repeats the screen name.** `· CHAT` in the chat header: the
screen has exactly one meaning, and the user just tapped to get here.

**L2 — one state painted twice in a composable.** A coloured dot plus the word
`working` plus the send button's state: three renderings of one fact.

**L3 — stacked separators.** `TITLE · · CHAT`, from a separator appended to a
string that already ended in one.

**L4 — an age that is always zero.** `0s ago` in the header of the conversation
you are reading. Dashboard freshness is different: there `JUST NOW` tells you
whether the data is stale, so it stays.

**L5 — a word that adds nothing.** An all-caps one-word label duplicating its own
screen name, or a label whose neighbouring value already says it.

The test is not "is this element useful" — almost everything is useful in
isolation. It is **"can the reader derive this from something already on the
screen?"** If yes, it is noise, and a second copy costs attention every time the
screen is opened.

What stays, and why: tab names (the only thing saying where you are), section
labels (`SectionLabel("USAGE")` names its region), fallback labels
(`ifBlank { "MACHINE" }` covers empty data), enum values and `when` branches
(data, not labels), and anything that differs between the two places it appears.

When a rule fires, read the source line before changing it — the tool reports
context precisely because these distinctions need judgement. When a rule is
wrong, tighten the rule and add a test; do not silence the finding.

## Progress Tracking

**The commit message is the only progress record.** Do not keep a parallel
hand-written log; a second copy drifts from the diff and costs a full repeat of
work that is already done.

- Write the commit body for the person who will read it in six months. Lead with
  *why*: what was wrong, which behaviour or contract broke, what was rejected and
  why. A reader who never saw the session must be able to follow it.
- Keep the subject a scoped imperative (`fix(bubble): …`). The body carries the
  reasoning, the A/B between candidate fixes, and the non-obvious constraints.
- Artifacts that cannot be inferred from the tree belong in the commit that
  produces them: APK path, versionCode, SHA-256, test counts, and whether the
  change was verified on a real device. "Built but not tested on hardware" is a
  fact worth recording while it is still true.
- Split by intent, not by file. A commit that mixes a fix with its own refactor
  hides the fix. When a change needs several steps to be safe, commit each step.
- Never leave work uncommitted across a handoff. If a change is not ready to be
  committed, say so explicitly in the reply instead of parking it in a log.

`.plans/progress.txt` is frozen history: it predates this rule, it is kept for
its dated entries, and nothing new is appended to it.
