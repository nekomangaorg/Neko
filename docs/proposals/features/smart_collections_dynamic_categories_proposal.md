# Technical Proposal: Smart Collections & Rule-Based Dynamic Library Categories

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** August 2026  
**Target Milestone:** Neko 3.4 Library Power-Tools  
**Implementation State:** 🟡 Partially Present Baseline (Static Manual Categories exist; Rule-Based Dynamic Categories are New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko lets users create manual categories ([`Category.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/database/models/Category.kt), [`AddEditCategoriesScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/AddEditCategoriesScreen.kt)). Users manually select series to assign them to tabs in [`LibraryScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/LibraryScreen.kt).
>
> **What This Proposal Adds:**
> This proposal adds rule-based "Smart Collections". Users define filter rules instead of manual tags (for example, `Status == Ongoing AND Unread > 0`, `Downloaded == True`, `Tags contain 'Psychological'`, `Missing Chapters == True AND Rating >= 8.0`). Smart Collections update membership automatically and appear as dynamic tabs in the library.

---

## 1. Executive Summary & Vision

Large libraries with hundreds or thousands of manga are hard to organize manually. Static categories become outdated quickly. Users need automatic views such as "Ongoing series with unread chapters", "Recent updates with missing chapters", or "Completed downloaded favorites".

### The Objective
This proposal adds a **Smart Collections Engine**. Users create live library tabs driven by saved compound queries and Room database triggers.

### Key Highlights:
1. **Rule Builder UI**: Build conditions using `AND` / `OR` blocks for these fields:
   - Publication status (`Ongoing`, `Completed`, `Hiatus`, `Cancelled`).
   - Read status (`Unread > 0`, `Completed`, `Not Started`).
   - Download status (`Fully Downloaded`, `Partially Downloaded`, `Not Downloaded`).
   - Rating / Score thresholds (MangaDex Bayesian rating, User Tracker score).
   - Content ratings (`Safe`, `Suggestive`, `Erotica`, `Pornographic`).
   - Tags & Genres (Include and exclude matching).
   - Missing chapter status (`Has Missing Gaps == true`).
   - Last updated / Last read date intervals (for example, `Updated within 7 days`).
2. **First-Class Library Tabs**: Smart Collections appear alongside manual category tabs in [`LibraryScreen.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/LibraryScreen.kt) with a sparkle icon ✨.
3. **Reactive Real-Time Updates**: Reactive Room queries evaluate rules automatically without duplicating data.

---

## 2. Architectural Design

```mermaid
graph TD
    UI[Library Screen & Category Tabs] --> LibraryVM[LibraryViewModel]
    LibraryVM --> SmartRepo[SmartCollectionRepository]
    
    subgraph Query Engine
        SmartRepo --> RuleParser[SQLFilterRuleCompiler]
        RuleParser --> DynamicSQL[Dynamic Room SupportSQLiteQuery]
        DynamicSQL --> DB[(Room AppDatabase: manga, chapters, history)]
    end
    
    subgraph UI Configuration
        AddEditScreen[SmartCollectionEditorDialog] --> RuleBuilder[RuleBuilderState]
        RuleBuilder --> PersistRules[(Room smart_collections table)]
    end
```

---

## 3. Core Domain & Data Layer Changes

### 3.1 Domain Models

```kotlin
package org.nekomanga.domain.category

import androidx.compose.runtime.Immutable
import org.nekomanga.domain.manga.MangaStatus

@Immutable
data class SmartCollection(
    val id: Long = 0,
    val name: String,
    val order: Int,
    val rules: List<CollectionRuleGroup>,
    val isDynamic: Boolean = true,
)

@Immutable
data class CollectionRuleGroup(
    val matchAll: Boolean = true, // true = AND, false = OR
    val conditions: List<RuleCondition>,
)

sealed interface RuleCondition {
    data class StatusMatch(val status: Set<MangaStatus>) : RuleCondition
    data class UnreadCount(val operator: ComparisonOp, val count: Int) : RuleCondition
    data class DownloadedStatus(val isDownloaded: Boolean) : RuleCondition
    data class TagMatch(val includedTags: Set<String>, val excludedTags: Set<String>) : RuleCondition
    data class MinRating(val minRating: Double) : RuleCondition
    data class HasMissingChapters(val hasMissing: Boolean) : RuleCondition
    data class UpdatedWithinDays(val days: Int) : RuleCondition
}

enum class ComparisonOp { GREATER_THAN, EQUALS, LESS_THAN }
```

### 3.2 Database Entity

```kotlin
@Entity(tableName = "smart_collections")
data class SmartCollectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "sort_order") val order: Int,
    @ColumnInfo(name = "rule_json") val ruleJson: String,
)
```

---

## 4. UI / UX Design Specifications

### 4.1 Smart Collection Editor Sheet
- Open the sheet from **Library Settings $\rightarrow$ Edit Categories $\rightarrow$ "Add Smart Collection"**.
- Name the collection and add rule chips (for example, `[+ Status: Ongoing]` `[+ Unread > 0]` `[+ Tag: Action]`).
- Use the **"Test Query"** badge to preview the matching manga count.

### 4.2 Library Tab Visual Differentiation
- Show a sparkle badge ✨ next to smart collection names in the library tab row.
- Reorder smart collections and static categories together using drag-and-drop.

---

## 5. Technical Footprint & Integration

1. **Persistence Layer**:
   - Add `SmartCollectionEntity` and `SmartCollectionDao.kt` to `AppDatabase.kt`.
2. **Compiler Module**:
   - Create `SmartCollectionSqlCompiler.kt` to convert `CollectionRuleGroup` into parameterized `SimpleSQLiteQuery` strings.
3. **Library View Model**:
   - Update [LibraryViewModel.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/library/LibraryViewModel.kt) to combine manual category flows with dynamic collection flows.

---

## 6. Implementation Plan & Milestones

- [ ] **Step 1**: Implement `SmartCollectionEntity` and the SQLite rule compiler.
- [ ] **Step 2**: Add Room DAO methods and repository interfaces.
- [ ] **Step 3**: Build the Compose `SmartCollectionEditorSheet` with a visual condition builder.
- [ ] **Step 4**: Connect dynamic collection streams to `LibraryViewModel` and `LibraryScreen`.
