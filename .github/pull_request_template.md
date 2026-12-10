<!--
Read CONTRIBUTING.md before opening a PR.
Title: prefer a type prefix, e.g. `feat: ...` or `fix: ...`, see CONTRIBUTING.md (recommended, not enforced).
PRs that remove or leave required sections empty may be closed without review.
-->

## Description

<!-- What does this change and why? -->

## Related issues

<!--
Bug fixes and features from an open issue: list each issue with a closing keyword.
  Closes #1234, Closes #5678
Partial fix or only related: use "Refs #1234" (does not auto-close).
No related issue: write "None" and explain why one is not needed.
-->

## Type of change

- [ ] Bug fix (`fix`)
- [ ] New feature / module (`feat`)
- [ ] Refactor, no intended behavior change (`refactor`)
- [ ] Mixin / compatibility / version port (`fix` or `feat`)
- [ ] Docs (`docs`)
- [ ] Build / other (`build`, `chore`)

## AI / LLM disclosure (required)

Select exactly one:

- [ ] **None**: I wrote this change without AI/LLM tools.
- [ ] **Assisted**: I wrote the change. AI was used for limited help (explanations, review, boilerplate, small snippets)
  and I rewrote or fully verified everything it produced.
- [ ] **Substantially AI-generated**: A model produced most of the code. I reviewed and tested it as described below.

Tool / model (if any):

What it was used for (if any):

- [ ] I have read every line of this diff and can explain and justify each change without the model's help.
- [ ] I wrote this description myself.
- [ ] I am entitled to submit this code under GPL-3.0 and it was not copied from an incompatible source.

## Testing and checks (required)

Minecraft version / branch:
Environment: [ ] singleplayer  [ ] multiplayer (server software/version: )
Other mods loaded, if relevant (Sodium, Iris, Baritone, ...):

<!--
Delete the sub-blocks below that don't apply to your change; keep the section headings.
Docs/build-only PRs: write "N/A, docs only" under this section and skip the rest.
-->

**Bug fix**

- Steps to reproduce:
- Behavior before this PR:
- Behavior after this PR:

**New feature**

- How to exercise it:
- Edge cases tried (disable while active, disconnect / world change, extreme setting values, ...):

**Refactor**

- How you confirmed behavior is unchanged:

Evidence (screenshots, video, log excerpts):

- [ ] `./gradlew build` passes locally
- [ ] I ran the changed code in-game from a development environment (`runClient`) and it behaves as described
- [ ] I also verified it with the built jar in a regular Fabric install
- [ ] Style matches surrounding code, and the PR contains no unrelated changes (formatting churn, drive-by refactors)

If something could not be tested, state what and why:
