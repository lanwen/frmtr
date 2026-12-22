# Release Automation

frmtr releases are driven from pull requests and the final `gradle.properties` version on `main`.

## Pull Request Title Schema

PR titles use a Conventional Commits-style schema:

```text
<type>(optional-scope)!: subject
```

Allowed types:

- `feat`: user-visible feature; raises the release target at least to the next minor version.
- `feature`: temporary alias for `feat`; prefer `feat` in new PRs because external Conventional Commits tooling expects
  it.
- `fix`, `perf`, `refactor`, `docs`, `test`, `build`, `ci`, `chore`, `style`, `revert`: included in the changelog and raise the release target at least to the next patch version.
- `deps`: dependency bump. Dependency PRs are omitted from generated release notes unless they mention JavaParser.

Append `!` after the type or scope for a breaking change, or include `BREAKING CHANGE:` in the PR body. While frmtr is
pre-1.0, breaking changes raise the release target to the next minor version; from 1.0 onward they raise it to the next
major version.

Examples:

```text
fix(cli): preserve quoted glob selectors
feat(core): format compact record constructors
refactor(java)!: remove legacy comment ownership path
deps: bump JavaParser to 3.28.3
chore(release): prepare 0.2.0
chore(snapshot): start 0.2.1-SNAPSHOT
```

## Changelog Detail Markers

The generated changelog always includes the PR title. Add optional long-form release-note text between these markers in
the PR body:

```markdown
<!-- frmtr-changelog-details:start -->
Explain the user-visible behavior or migration note here.
<!-- frmtr-changelog-details:end -->
```

The release generator copies the text between the markers into `CHANGELOG.md`.
Omit the markers when the title is enough.

For changes to formatted output, put `<!-- frmtr-formatting: local -->` on the first line inside the details block.
Use `<!-- frmtr-formatting: broad -->` instead when the change is expected to reformat most files in a typical project.
Marked entries appear under **Formatting changes** in the changelog and on GitHub, and any broad entry adds a warning at the top of the release notes.

Describe the visible effect in one or two sentences and include a minimal fenced before/after example for each distinct formatting change.
The following example covers empty enum bodies.

````markdown
<!-- frmtr-changelog-details:start -->
<!-- frmtr-formatting: local -->
Keep empty enum bodies on a single line.

```diff
-enum State {
-}
+enum State {}
```
<!-- frmtr-changelog-details:end -->
````

The PR-title workflow rejects duplicate, unclosed, or out-of-order marker pairs and Markdown headings inside the details.
Keep implementation details in the rest of the PR description.

## Release Version Selection

The release PR and snapshot target generators inspect merged PRs since the latest `v*` release tag and skip generated
`release`/`snapshot` PRs. They also skip dependency bumps except JavaParser.

Version selection:

1. Breaking change: next minor while the release line is `0.x`, otherwise next major.
2. `feat` or `feature`: next minor.
3. Everything else: next patch.

The computed version is compared with the current `*-SNAPSHOT` version in `gradle.properties`; the release PR uses
whichever is higher, then removes `-SNAPSHOT`.

After a release, the next-snapshot PR starts the next patch version by default.
For example, releasing `0.2.0` starts `0.2.1-SNAPSHOT`.

On every `main` push, `snapshot-target-pr.yml` also checks whether merged feature or breaking-change PRs require a
higher snapshot target. If `gradle.properties` is still on a lower `*-SNAPSHOT`, it opens or updates a signed `snapshot`
PR that bumps the snapshot version and documented snapshot consumption versions. Manual dispatch may also pass an
explicit `snapshot_version` such as `0.3.0-SNAPSHOT` to set the target directly. Automatic snapshot target bumps are
calculated from the latest release tag, so multiple feature PRs before the next release still require only one minor
snapshot bump.

## Workflow Overview

- `pr-title.yml`: enforces the PR title schema.
- `release-pr.yml`: on every `main` push, regenerates `automation/release`, updates `CHANGELOG.md` and
  `README.md`, updates `gradle.properties`, updates the JBake site version in `site/src/jbake/jbake.properties`, and
  opens or updates a `release` PR.
- `snapshot-target-pr.yml`: on every `main` push, raises the snapshot target when merged feature or breaking-change PRs
  require a higher release line and updates snapshot consumption snippets; manual dispatch can set a specific snapshot
  target. `release.yml` also calls it as a reusable workflow to open the post-release next-snapshot PR.
- `snapshot-version-guard.yml`: fails PRs whose merged result has a non-`-SNAPSHOT` version unless the PR is labeled
  `release`.
- `snapshots.yml`: on every `main` push that touches build sources (Gradle files, Java sources, wrapper, or
  `gradle.properties`) and by manual dispatch, publishes Maven Central snapshot artifacts when the current
  `gradle.properties` version ends with `-SNAPSHOT`.
- `corpus.yml`: runs on generated `release` PRs and by manual dispatch, so the release PR carries the corpus check
  before merge without rerunning after publication.
- `release.yml`: runs when `gradle.properties` changes on `main`; if the version is final, it builds native archives,
  publishes GitHub/Maven Central, publishes the Gradle plugin, delegates Homebrew tap publication to the reusable
  `publish-homebrew.yml` workflow, and calls the reusable snapshot PR workflow.
  JReleaser uses the matching version's section of `CHANGELOG.md` for the GitHub release body.
  Review the generated notes in the release PR before merging.
- `publish-homebrew.yml`: reusable workflow (also manually dispatchable) that takes a released `version` input and
  publishes it to the Homebrew tap. `release.yml` calls it after the GitHub/Maven Central and Gradle plugin publishes.

Automation-created PRs use `peter-evans/create-pull-request` with `sign-commits: true` and a GitHub App token so
regular PR workflows run without the approval prompt that applies to PRs created with the repository `GITHUB_TOKEN`.
