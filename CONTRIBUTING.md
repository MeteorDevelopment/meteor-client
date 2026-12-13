# Contributing to Meteor Client

This document describes what we expect from pull requests. Maintainer review time is the limiting resource, so PRs that
do not meet these requirements may be closed without detailed review.

## Before you start

- **Bugs:** check existing issues first. A PR for a bug should link its issue or include reproduction steps.
- **New features / large changes:** open an issue or ask in the Discord first. Unsolicited large PRs may be declined
  regardless of quality.
- **Small fixes** (typos, obvious bugs) can go straight to a PR.

### Scope

Meteor is a utility client: automation, quality-of-life, and rendering features, plus a stable API that addon developers
build on.
It is designed to work on vanilla-like and anarchy servers, but it is not a bypass client.

**In scope**

- Utility, automation, QoL, and render features.
- Generic implementations of common modules.
- Core API for the basic interactions modules need (placing, interacting, rotating, inventory actions), so addons don't
  have to reimplement them.
- Making an existing interaction behave like vanilla (correct rotations, packet order, timing), including when that
  fixes it under common anticheat setups.

**Out of scope**

- Modules or settings that target a specific server or anticheat.
- Features that depend on exploits, private data, or techniques that break with anticheat updates.
- Specialized PvP modules beyond a generic implementation.

**Anticheat compatibility** Interactions should mimic vanilla as closely as possible.
If an action is indistinguishable from vanilla, it will pass most anticheats as a side effect.
We don't add targeted bypasses as they are brittle and costly to maintain.
When judging a PR, we ask: *does this make an interaction more vanilla-accurate, or does it special-case a specific
anticheat?*
The former is in scope, the latter is not.
Edge cases are decided by maintainers case by case.

**Addons** Out-of-scope features belong in an addon.
If an addon needs a hook or API that doesn't exist, a PR exposing it in core is welcome.

**Unsure?** Open an issue before writing code.
PRs outside this scope may be closed with a pointer to this section.
That reflects project direction, not the quality of the work.

## Building

```
git clone https://github.com/MeteorDevelopment/meteor-client
cd meteor-client
./gradlew build
```

## Code standards

- The license header must be present on all Java source files.
- Never commit IDE or system files. Add them to `.gitignore` locally instead.
- Match the surrounding code. Favor readability over compactness.
- Keep PRs focused: one logical change per PR, no unrelated formatting or refactors.
- Do not add dependencies without prior discussion.

## Pull request requirements

Every PR must:

1. Fill in the PR template. Required sections cannot be removed; sub-blocks that don't apply to your change type (e.g.
   the bug-fix block on a feature PR) may be deleted.
2. Build locally with `./gradlew build`.
3. Be tested in-game by the author, with the results described in the PR (see below).
4. Target the `master` branch.

### Title

PRs are squash-merged, so the title becomes the commit message on `master`. Please use a
short [Conventional Commits](https://www.conventionalcommits.org)-style prefix, e.g. `feat: add X to Y`,
`fix: crash when Z`. Types:

- `feat`: new feature or module
- `fix`: bug fix
- `refactor`: code change with no behavior change
- `docs`: documentation only
- `build`: Gradle, dependencies, CI
- `chore`: other maintenance (cleanup, version bumps)

This is a recommendation, not a requirement; maintainers may retitle on merge.

### Testing

"It compiles" is not testing. State:

- **Bug fix:** how to reproduce, behavior before, behavior after.
- **Feature:** how to exercise it and which edge cases you tried.
- **Refactor:** how you confirmed behavior is unchanged.

Include the Minecraft version and whether you tested in singleplayer or on a server. Screenshots, video, or logs are
welcome. If something cannot be tested, say so explicitly.

## AI / LLM policy

AI tools are allowed. Undisclosed or unaccountable use is not.

### Disclosure

Every PR must declare its AI usage in the template:

| Level                      | Meaning                                                                                                                                          |
|----------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------|
| None                       | Written without AI tools.                                                                                                                        |
| Assisted                   | Author wrote the change; AI provided limited help (explanations, review, boilerplate, small snippets) that the author rewrote or fully verified. |
| Substantially AI-generated | A model produced most of the code.                                                                                                               |

Name the tool/model and what it was used for. Trivial editor autocomplete and spell-checking need no disclosure.

### Requirements for all AI-involved PRs

- **You are the author.** You are accountable for every line. "The model wrote it" is not a justification for a design
  or a bug.
- **You must understand the change.** If you cannot explain why a line exists during review, the PR will be closed.
- **You must test it yourself.** A model's claim that something works is not evidence. Run it in-game.
- **No autonomous submissions.** PRs must not be opened or driven by agents or bot accounts.
- **Review replies are yours.** Do not paste model output as responses to review comments, and do not use a model to
  "address" feedback you have not understood.
- **Licensing.** You certify you may submit the code under GPL-3.0. Do not submit output you suspect reproduces code
  under an incompatible license.

### Enforcement

A PR may be closed without further review if:

- AI use was not disclosed or was misrepresented (maintainers may ask).
- The author cannot explain or justify the change.
- The change is untested, or the described testing does not match the behavior.
- The author does not respond to review for **14 days**. Closed PRs can be reopened once the author is available.

Repeated violations may result in contributors being blocked from the repository.

## Review process

- Respond to review comments in a timely manner. Push fixes as new commits; maintainers may squash on merge.
- Maintainers may request changes, reject a PR, or rewrite parts of it. A merged PR does not guarantee future
  maintenance by the maintainers, so be available for follow-up bug reports about your change.

## Licensing

Contributions are licensed under [GPL-3.0](LICENSE). Do not submit code copied from projects with incompatible licenses.

## Questions

Ask in the [Discord](https://meteorclient.com/discord) or check the [FAQ](https://meteorclient.com/faq).
