# frmtr

When changing build structure, package layout, public API, formatter pipeline, CLI behavior, or testing strategy, update [ARCHITECTURE.md](ARCHITECTURE.md) in the same change.

## Tests

- Use AssertJ for assertions and test behavior beyond assigning or copying properties.
- Before pushing Java source, Gradle build logic, or formatter fixtures, run `./gradlew test` once for the current change.
  Cached and up-to-date results count.
  Use targeted checks for other changes.
- Cover formatter output regressions with [realistic golden fixtures](docs/testing-strategy.md#golden-fixtures) using [adopt-fixture](skills/adopt-fixture/SKILL.md).
  Reserve inline tests for API, debug, errors, or helper contracts a full-file fixture cannot cover.
- Follow the [rewrite fixture convention](docs/testing-strategy.md#rewrite-fixtures) for Gradle tests of Java rewrites.

## Comments and docs

- Describe current behavior and constraints in the present tense.
  State next steps in docs and keep history only when it prevents a mistake or guides the next decision.
- Keep class and method comments to three lines at most and explain purpose or constraints the code cannot show.
  Simplify unclear code.
- Give extracted formatter helpers Javadocs like `RawSource`, `CommentedTokenText`, and `FormatterPragmas`.
  State what the helper owns, why, and what callers handle.
  Document subtle source preservation on the method.

## Pull requests

Follow the [PR title schema](docs/release-automation.md#pull-request-title-schema) for every PR.
Use the [changelog detail markers](docs/release-automation.md#changelog-detail-markers) for formatting changes and optional release notes.
