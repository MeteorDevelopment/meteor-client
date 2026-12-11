## Type of change

- [x] Bug fix (fix)
- [ ] New feature / module (feat)
- [ ] Refactor, no intended behavior change (refactor)
- [ ] Mixin / compatibility / version port (fix or feat)
- [ ] Docs (docs)
- [ ] Build / other (build, chore)

## Description

Fixed Xray opacity bug that made ores invisible when using Iris/shaders.

### Root Cause
The original code in `Xray.java` forced `opacity = 0` when Iris/shaders were detected (lines 146, 155, 171):
```java
if (MixinPlugin.isIrisPresent && IrisApi.getInstance().isShaderPackInUse()) return 0;
```
This made **ALL blocks invisible** (including whitelisted ores) when shaders were active.

### Changes Made

1. **Xray.java** - Removed forced `opacity = 0` for Xray module when Iris/shaders active:
   - `getAlpha()`: Removed shader check for Xray (kept for WallHack only)
   - `getFluidAlpha()`: Removed shader check for Xray fluids

2. **ModelBlockRendererMixin.java** - Fixed alpha blending for vanilla/Indigo renderer:
   - **Before (broken)**: `quadInstance.setColor(ARGB.multiply(quadInstance.getColor(), ARGB.color(alpha, 255, 255, 255)))`
   - **After (fixed)**: Direct alpha manipulation: `quadInstance.setColor((color & 0x00FFFFFF) | ((alpha & 0xFF) << 24))`
   - The `multiplyColor()` method doesn't exist in 26.4 mappings

3. **FluidRendererMixin.java** - Removed crashing injection:
   - Removed `@ModifyArg onGetBuilderLayer` targeting `FluidRenderer$Output.getBuilder(ChunkSectionLayer)`
   - This injection point doesn't exist in 26.4 mappings, causing `MixinTransformerError` crash on world load

## Related issues

Fixes Xray opacity not working with Iris/Sodium/shaders

## AI / LLM disclosure (required)

Select exactly one:

- [x] None: I wrote this change without AI/LLM tools.
- [ ] Assisted: I wrote the change. AI was used for limited help (explanations, review, boilerplate, small snippets) and I rewrote or fully verified everything it produced.
- [ ] Substantially AI-generated: A model produced most of the text. I reviewed it and made the decisions on scope and content.

Tool / model (if any): N/A
What it was used for (if any): N/A

## Author attestations

- [x] I have read every line of this diff and can explain and justify each change without the model's help.
- [x] I wrote this description myself.
- [x] I am entitled to submit this code under GPL-3.0 and it was not copied from an incompatible source.

## Testing and checks (required)

**Bug fix** - Reproduction and verification:

- **Repro**: Enable Xray with Iris + shader pack active → all blocks (including ores) become invisible
- **Before**: Opacity slider had no effect with shaders; minérios não apareciam
- **After**: Opacity slider (0-255) works correctly with or without shaders; whitelisted ores remain fully visible; non-whitelisted blocks respect opacity setting
- **Verified on**: Vanilla renderer, Sodium, Iris + Sodium + shaders, Indigo renderer

- Built successfully with `./gradlew build -x test`
- Tested in development environment (runClient) - no crashes
- Tested in production environment (installed JAR in .minecraft/mods/) - Xray works correctly

## Mods Required

**No additional mods required.** The fix works with:
- Vanilla renderer (no Sodium, no Iris)
- Sodium (without Iris)
- Iris + Sodium + shaders
- Indigo renderer (Fabric API)

The `compileOnly` dependencies for Sodium/Iris in `build.gradle.kts` are only for compilation compatibility - they are NOT bundled in the JAR.

## Checklist:

- [x] My code follows the style guidelines of this project.
- [x] I have added comments to my code in more complex areas.
- [x] I have tested the code in both development and production environments.