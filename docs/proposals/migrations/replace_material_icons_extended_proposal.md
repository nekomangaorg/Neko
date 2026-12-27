# Technical Proposal: Replace `material-icons-extended` with Static Vector Drawables

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Build Speed & APK Optimization  
**Implementation State:** 🟡 Partially Present Baseline (XML Vector Inventory exists in `docs/reference/vector_icons.md`; `material-icons-extended` Inventory and Replacement are New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) includes both `material-icons-core` and `material-icons-extended` in the `compose` bundle. The codebase contains ~199 `Icons.*` references across Compose screens and components. Android XML vector drawables are already inventoried in [`docs/reference/vector_icons.md`](../../reference/vector_icons.md).
>
> **What This Proposal Adds:**
> This proposal replaces `material-icons-extended` (and optionally `material-icons-core`) with a lean, owned icon set. It uses a **two-phase human-in-the-loop workflow**: Phase 1 generates a complete deduplicated checklist of every `Icons.*` symbol in use so the maintainer can manually create or import each vector drawable; Phase 2 maps every call site automatically and deletes the `material-icons-extended` dependency.

---

## 1. Executive Summary & Vision

`androidx.compose.material:material-icons-extended` ships thousands of generated Kotlin `ImageVector` classes. Even with R8 shrinking in release builds, it slows Kotlin compilation, DEXing, IDE autocomplete, and debug APK builds, and Google recommends importing only the specific Material Symbols XML drawables an app actually uses.

### The Objective
Retire `material-icons-extended` without breaking visual design consistency by splitting asset creation (manual maintainer control) from mechanical code migration (automated agent mapping).

### Key Highlights
1. **Phase 1 — Automated Icon Inventory & Checklist**: Scans the codebase and generates `docs/reference/material_icons_migration_checklist.md` listing every unique `Icons.<Style>.<Name>` symbol, usage count, file locations, and target drawable name.
2. **Manual Asset Creation**: Lets the maintainer author or download exact Material Symbols / custom XML vector drawables (`ic_<name>_24dp.xml`) at their own pace and mark items ready in the checklist.
3. **Phase 2 — Automated Agent Mapping**: Maps each checked-off `Icons.*` usage to `ImageVector.vectorResource(R.drawable.ic_...)` (or a central `NekoIcons` facade) and updates `@Preview` / Compose callers.
4. **Phase 3 — Dependency Removal**: Drops `material-icons-extended` from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml) once zero references remain.

---

## 2. Two-Phase Human + Agent Workflow

```mermaid
flowchart TD
    Scan["Phase 1: Static Scan of app/src/main/java"] --> Checklist["Generate docs/reference/material_icons_migration_checklist.md"]
    Checklist --> Human["Maintainer Creates / Imports Vector Drawables\n(res/drawable/ic_*.xml) & Records Mapping"]
    Human --> Agent["Phase 2: Agent Maps Icons.* Call Sites\nto R.drawable.ic_* / NekoIcons"]
    Agent --> Verify["Build, Lint, & Visual Preview Verification"]
    Verify --> Cleanup["Phase 3: Remove material-icons-extended\nfrom compose.versions.toml"]
```

---

## 3. Phase 1: Generated Checklist Specification

Generate `docs/reference/material_icons_migration_checklist.md` via a repeatable script so the checklist stays synchronized with `main`.

### 3.1 Checklist Table Format

Each unique icon gets one row sorted by usage count (highest first), making high-impact icons easy to prioritize:

```markdown
| Status | Current Symbol | Style | Usages | Target Drawable (`res/drawable/`) | Call Sites |
| :---: | :--- | :--- | :---: | :--- | :--- |
| [ ] | `Icons.Outlined.Delete` | Outlined | 9 | `ic_delete_outline_24dp` | `ContinueReadingCard.kt`, `HistoryCard.kt`, ... |
| [ ] | `Icons.Filled.Bookmark` | Filled | 6 | `ic_bookmark_24dp` | `FeedPage.kt`, `ChapterRow.kt`, ... |
| [ ] | `Icons.AutoMirrored.Filled.ArrowBack` | AutoMirrored | 14 | `ic_arrow_back_24dp` (`autoMirrored="true"`) | `MangaScreenTopBar.kt`, ... |
```

### 3.2 Checklist Rules

- **Detect Existing Drawables**: Flag icons that already have an equivalent XML drawable in [`docs/reference/vector_icons.md`](../../reference/vector_icons.md) (for example, `ic_delete_24dp`, `ic_refresh_24dp`, `ic_share_24dp`, `ic_close_24dp`) so the maintainer does not recreate duplicates.
- **RTL Auto-Mirror Metadata**: Mark every `Icons.AutoMirrored.*` symbol explicitly so its replacement XML drawable includes `android:autoMirrored="true"`.
- **Custom Mapping Column**: Allow the maintainer to edit the `Target Drawable` column if they choose a different drawable name or consolidate two similar icons into one.

---

## 4. Phase 2 & Phase 3: Mapping Pattern & Dependency Removal

### 4.1 Mapping Pattern in Compose

To keep call sites clean and easy to refactor:

- Prefer `ImageVector.vectorResource(R.drawable.ic_...)` or `painterResource(R.drawable.ic_...)` inside `Icon(...)` calls.
- Where a data model or state object requires a non-composable icon identifier (for example, navigation tabs, toolbar actions, or settings items), pass `@DrawableRes val iconRes: Int` instead of `ImageVector`. This also helps resolve layer inversions tracked in Phase 5 Step 17 of [docs/proposals/README.md](../README.md).
- Ensure every replacement XML drawable uses `android:tint="?attr/colorControlNormal"` or `#FFFFFFFF` path fills so Material 3 `Icon(tint = ...)` applies theme colors accurately.

### 4.2 Incremental Batching

The maintainer does not have to supply every icon at once:

1. Maintainer adds a batch of drawables (for example, 25 icons) and checks `[x]` in `material_icons_migration_checklist.md`.
2. Agent reads all `[x]` rows, replaces only those `Icons.*` usages across the codebase, and marks them `[migrated]`.
3. Once every row is `[migrated]`, remove `material-icons-extended` from [`gradle/compose.versions.toml`](../../../gradle/compose.versions.toml).
4. Refresh [`docs/reference/vector_icons.md`](../../reference/vector_icons.md) to reflect the updated active drawable inventory.

---

## 5. Verification Plan

- [ ] **Step 1**: Run the Phase 1 audit script and commit `docs/reference/material_icons_migration_checklist.md`.
- [ ] **Step 2**: After each migration batch, run `./gradlew ktfmtFormat`, `./gradlew lintDebug`, and `./gradlew testDebugUnitTest`.
- [ ] **Step 3**: Verify RTL mirroring on `autoMirrored="true"` drawables and light/dark theme tinting on `Icon` components.
- [ ] **Step 4**: Confirm zero imports of `androidx.compose.material.icons.filled.*` / `outlined.*` / `rounded.*` / `sharp.*` / `twotone.*` remain outside `material-icons-core` (or zero overall if `material-icons-core` is also removed), then run `./gradlew assembleDebug`.
