# Repository Guardrails - Meteor- Soft Fork

## 1. Core Architecture & Merge-Conflict Prevention
- **Isolation Rule:** Never modify existing classes inside `meteordevelopment.meteorclient` unless adding a single setting or hook.
- **Inline Edits:** Whenever modifying an existing Meteor class (e.g., adding a setting to `KillAura` or `NoRender`), wrap the addition strictly between `// [Meteor-] start` and `// [Meteor-] end` comments.
- **New Features:** Place all brand-new modules, commands, and HUD elements in dedicated sub-packages (e.g., `meteordevelopment.meteorclient.systems.modules.extra` or `com.j1mal.meteorminus.*`) and register them cleanly in `Modules.java` / `Commands.java`.
- **Mixin Discipline:** Never write Mixins targeting `meteordevelopment.meteorclient.*` classes - edit the client class directly instead. All Mixins targeting vanilla Minecraft (`net.minecraft.*`) must be registered in a separate `meteorminus.mixins.json` file, never inside `meteor-client.mixins.json`.

## 2. Addon Compatibility & Licensing
- Keep `"id": "meteor-client"` unchanged in `fabric.mod.json` so third-party Meteor addons remain 100% compatible.
- Retain GPLv3 license headers on all modified and newly created `.java` files.
- Never break public method signatures on `Module`, `Setting`, `MeteorAddon`, or Orbit events.

## 3. Verification Gate (Mandatory)
- Before finishing any task or PR, run `./gradlew build` and verify exit code `0` with zero Mixin target warnings or mapping resolution errors.
- Follow Google Java Style and Meteor's existing `SettingGroup` / `@EventHandler` conventions. Do not leave commented-out code blocks.

## 4. Workflow Discipline
- **Branch Isolation:** Always work on a dedicated `feat/<name>` or `fix/<name>` branch. Never commit directly to `master`.
- **Dependency Lock:** Do not change any versions in `build.gradle.kts` (or `build.gradle`) or `gradle.properties`.
- **3-Strike Stop:** After 3 consecutive build failures on the same error, stop and report the error instead of trying again.
- **Zero Stubs:** Never ship stub, placeholder, or TODO implementations. Everything merged must be fully working.

## 5. Git & PR Automation
- **Repository Target:** Always pass `--repo j1mal/meteor-minus` when running any `gh` command. Never target upstream `MeteorDevelopment/meteor-client`.
- **Open & Auto-Merge:** After `.\gradlew build` passes locally and the feature branch is pushed, run `gh pr create --repo j1mal/meteor-minus --base master --head <branch> --fill`, followed immediately by `gh pr merge <branch> --repo j1mal/meteor-minus --auto --squash --delete-branch`.
- **Wait & Sync:** Wait for the PR check to complete (`gh pr checks <branch> --repo j1mal/meteor-minus --watch`), then switch back to `master` and run `git pull origin master`.
