# Changelog entries and automatic prereleases

Every pull request that changes what ships adds one file here. After it merges and `CI` passes on
`main`, `auto-prerelease.yml` reads the new entries and publishes a GitHub prerelease if one asks for
it. Nothing goes to Modrinth or CurseForge.

"What ships" is `src/main/`, `build.gradle`, `settings.gradle`, `gradle.properties`, `LICENSE` and
`THIRD_PARTY_NOTICES.md`. Docs, tests, CI and tools need no entry.

## Writing an entry

`changelog.d/<short-name>.md`, with a header, an empty line, then the notes players read:

```text
release: experimental
gameplay: untested

### Softer trailer hitches

- Trailers no longer jolt when the towing car starts moving.
```

| Line | Values |
| --- | --- |
| `release:` | `experimental`: publish a prerelease once this is on `main`. |
| | `with-next`: don't publish for this alone, but include the notes in the next one. |
| | `none`: not worth a note (refactor, comment, build change); the body is the reason. |
| `gameplay:` | `untested`: nobody has tried this change in the game. |
| | `checked`: someone tried this change in the game. |
| `evidence:` | Only with `checked`: what was tried, what wasn't, and an `https://` link to it. |

CI, unit tests and headless probes are never a gameplay check. `release: none` takes no `gameplay:`.

An entry can be edited until it is part of a release. After that, add a new one. To release what is
waiting without changing code, add or switch one entry to `release: experimental`.

## What gets published

A commit on `main` gets a prerelease when CI passed on it, at least one entry added since the last
release says `release: experimental`, and something that ships really changed since then.

- **Version:** `v<div_version_base>-experimental.N`. The base is in `gradle.properties`; `N` is one more
  than the highest existing tag with that base. Raising the base starts again at 1; lowering it fails.
- **Files:** the jar, its `.sha256`, `REQUIRED_DEPENDENCIES.txt`, and `RELEASE_MANIFEST.json` with the
  commit, CI run, SHA-256, required mods with their pins, and each entry's gameplay state.
- **Label:** the title says `gameplay UNTESTED`, or `gameplay PARTLY CHECKED` when some entry was
  checked. It never says more, because nobody has played the exact jar when it is published.

## Reruns, quick merges and failures

- Rerunning CI on a released commit checks that release and changes nothing. An older commit that is
  already part of a later release is skipped.
- When several merges land together, whichever run gets to publish releases the newest commit on `main`
  that passed CI, with all entries, even if an older commit started that run. A commit that is still
  being tested, or that failed, is never released.
- The release is a draft until every file is uploaded and GitHub's own SHA-256 of it matches, so a failed run publishes nothing. Rerunning
  it replaces its own draft; a draft or tag made by hand is never touched, and the run fails instead.
- A published release is never overwritten or deleted.

Try the plan locally, without publishing: `python3 tools/release/prerelease.py plan`.
