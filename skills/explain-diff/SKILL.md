---
name: explain-diff
description: Explain frmtr wrapping and formatting decisions for one Java file with the CLI.
argument-hint: <path/to/File.java> [line-width]
allowed-tools: Bash, Read
---

# explain-diff

Run from the repo root with the Java file and optional width supplied by the user.
Use the named file from the conversation if the invocation omits it.

```bash
./gradlew -q :frmtr-cli:run --args='--explain path/to/File.java --color=never' --console=plain
```

- Pass exactly one existing file or use `--stdin` without selectors or `--exclude`.
- Use `--line-width N` to reproduce the reported layout and confirm the effective width in the **Formatted** header.
- Add `--verbose` for raw rule labels and groups that stayed flat.
- Run `--explain` separately from `--write`, `--check`, `--diff`, `--render-indentation`, and `--render-line-width`.
  For a before-and-after diff, use a separate invocation with `--check --diff`.

## Interpret the report

Match the requested construct in **Formatted** to its entry in **Why it wrapped**, using the **Decision tree** for surrounding rules.
Report the evidence for that decision in plain language.

- For a width-driven break, cite the measured flat width and the space available.
  When the report gives a start column, the available width is the space left from that column.
- A rule-driven break has no width measurement in the report.
  Describe the structural layout or source feature when the evidence shows it.
- A fill packs items until a separator must break.
  Use the numbers for the broken separator or the hard-break note when the content forces it.
- A conditional group in break mode fell back after none of its flat alternatives fit.
  Use the alternatives' widths or hard-break notes to explain the fallback.
- For ranked layouts, identify the chosen alternative and use the reported overflow, first-line fit, priority, and line counts to explain it.
  If it publishes a group verdict, follow it to the dependent layout when relevant.

Use the built-in **Legend** for tree markers.
If the cause is unclear, rerun with `--verbose` and trace the nearest enclosing decision.
Keep CLI errors visible and resolve them before interpreting the output.
