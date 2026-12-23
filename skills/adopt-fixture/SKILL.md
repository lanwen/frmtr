---
name: adopt-fixture
description: Adopt Java examples as frmtr golden fixtures for formatting regressions, width boundaries, or option variants.
---

# adopt-fixture

When fixing formatter output, add the fixture in the same change.

## Workflow

1. Locate the behavior owner before creating files.
   - Search existing fixtures with `rg -n "<construct or identifier>" frmtr-core/src/test/resources/format`.
   - Search nearby formatter code with `rg -n "<printer/helper/rule>" frmtr-core/src/main/java`.
   - For line-limit failures, include search terms from the over-wide construct and the helper/printer branch being changed.
   - Prefer extending an existing fixture folder when it already covers the same printer branch, option, or decision-tree area.
   - Create a new folder only when the case is genuinely new.

2. Name new folders for the formatter decision, such as `lambda-binary-body-opener` or `commented-continuation`.

3. Obfuscate the adopted code before committing it.
   - Replace identifying details such as product names, private domains, user data, strings, comments, and distinctive type or member names.
   - Preserve formatter-relevant syntax and source shape, including nesting, operators, argument counts, lambda and block forms, comment placement, line breaks, parentheses, annotations, modifiers, and trailing punctuation.
   - Preserve element lengths when practical because line width is often the regression. Use realistic names with similar length instead of repeated letters.
   - Bad: `void m(A aaaaaaaaa, B bbbbbbbb)`.
   - Good: `void choose(Planner routePlanner, Catalog deliveryCatalog)`.
   - Keep the obfuscated snippet plausible Java, even if helper types are undefined; fixtures do not need to compile.

4. Add files following the [Golden Fixtures schema](../../docs/testing-strategy.md#golden-fixtures).
   Cover the configurations that exercise the decision, such as START and END binary operator positions.

## Regeneration

To regenerate a default output:

```bash
cp frmtr-core/src/test/resources/format/<fixture>/input.java \
  frmtr-core/src/test/resources/format/<fixture>/frmtr-default.output.java
./gradlew :frmtr-cli:run --args='--write --color=never frmtr-core/src/test/resources/format/<fixture>/frmtr-default.output.java'
```

For variants expressible through CLI flags, copy `input.java` to the variant output and run the CLI
with those flags. For test-only options that the CLI does not expose, use a temporary test helper
that reads `input.java`, calls `Frmtr.format(source, FixtureOptionsProperties.forVariant(...))`,
writes `frmtr-<variant>.output.java`, runs the focused helper test, then deletes the helper before
finishing.

## Verification

Run focused fixture verification after adoption:

```bash
./gradlew :frmtr-core:test --tests dev.lanwen.frmtr.FixtureStructureTest --tests dev.lanwen.frmtr.FrmtrTest
```
