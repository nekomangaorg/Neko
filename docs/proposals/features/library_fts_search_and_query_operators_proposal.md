# Technical Proposal: Room Full-Text Search (FTS4) & Query Operators for Library

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Library Power-Tools  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Library filtering and search currently run in memory inside [`LibraryViewModel.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibraryViewModel.kt) using string containment checks over loaded `LibraryMangaItem` lists, while the top bar lives in [`LibraryScreenTopBar.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibraryScreenTopBar.kt) and SQL queries live in [`LibraryDao.kt`](../../../app/src/main/java/org/nekomanga/data/database/dao/LibraryDao.kt).
>
> **What This Proposal Adds:**
> This proposal adds (1) a Room `@Fts4` full-text search index over library metadata (titles, alt titles, custom titles, authors, artists, descriptions, and genres) for instant tokenized search on large libraries, and (2) an inline structured query parser supporting power-user operators (`author:`, `tag:`, `-tag:`, `status:`, `unread:`, `merged:`) with tap-to-insert suggestion chips.

---

## 1. Executive Summary & Vision

Users with 500–3,000+ library titles often remember only an author name, an alternate romaji title, a plot keyword from the synopsis, or a tag combination (for example, *"completed psychological manga with unread chapters"*). Clicking through nested filter sheets for one-off queries is slow, and plain substring scans miss multi-word tokenized matches or descriptions.

### The Objective
Upgrade Library Search with a **Room FTS4 full-text index** and a **structured query operator parser**, delivering instant sub-millisecond search and expressive inline filtering without slowing down normal title typing.

### Key Highlights
1. **Instant Full-Text Matching**: Indexes `title`, `user_title`, `alt_titles`, `author`, `artist`, `genre`, and `description` via SQLite FTS4 with `unicode61` tokenizer (diacritic-insensitive matching, so `pokemon` matches `Pokémon`).
2. **Structured Inline Operators**: Supports `author:`, `artist:`, `tag:`, `status:`, `unread:`, `downloaded:`, `merged:`, `missing:`, and `-` negation prefixes (for example, `tag:mystery -tag:harem status:completed`).
3. **Quick-Insert Operator Chips**: Displays a scrollable row of optional helper chips below the active search bar so non-technical users can tap operators without memorizing syntax.
4. **Zero Impact on Empty Search**: Falls back directly to the existing library query when the search box is blank.

---

## 2. Architectural Design

```mermaid
graph TD
    SearchBar[LibraryScreenTopBar] -->|"Raw Query String"| Parser[ParseLibrarySearchQueryUseCase]

    Parser -->|"Free-Text FTS Terms"| FtsDao["MangaFtsDao (SQLite FTS4 MATCH)"]
    Parser -->|"Structured Predicates\n(tag:, -tag:, status:, unread:)"| FilterEngine[ApplyLibrarySearchPredicatesUseCase]

    MangaTable[(manga)] -->|"Room contentEntity Triggers"| FtsTable[(manga_fts)]
    FtsDao --> FtsTable

    FtsDao -->|"Matched Manga IDs"| LibraryVM[LibraryViewModel]
    FilterEngine --> LibraryVM
```

---

## 3. Database & Query Parser Specifications

### 3.1 Room `@Fts4` Virtual Table (`MangaFtsEntity`)

Create `org.nekomanga.data.database.entity.MangaFtsEntity` backed by [`MangaEntity.kt`](../../../app/src/main/java/org/nekomanga/data/database/entity/MangaEntity.kt) (`contentEntity`) so SQLite triggers keep the index synchronized automatically on every insert, update, or delete:

```kotlin
package org.nekomanga.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions

@Fts4(
    contentEntity = MangaEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61,
)
@Entity(tableName = "manga_fts")
data class MangaFtsEntity(
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "user_title") val userTitle: String?,
    @ColumnInfo(name = "alt_titles") val altTitles: String?,
    @ColumnInfo(name = "author") val author: String?,
    @ColumnInfo(name = "artist") val artist: String?,
    @ColumnInfo(name = "genre") val genre: String?,
    @ColumnInfo(name = "description") val description: String?,
)
```

### 3.2 Room Migration & Exported Schema

Per [Local Persistence with AndroidX Room and Exported Schemas](../../adr/2026-04-21-room-database-persistence.md):

1. Increment `AppDatabase` version and register `MangaFtsEntity::class`.
2. Add a Room `Migration` in [`DatabaseMigrations.kt`](../../../app/src/main/java/org/nekomanga/data/database/migration/DatabaseMigrations.kt) that creates the `manga_fts` virtual table, installs Room's standard content sync triggers, and executes `INSERT INTO manga_fts(manga_fts) VALUES('rebuild')` to index existing rows immediately.
3. Commit the exported schema JSON under `app/schemas/org.nekomanga.data.database.AppDatabase/`.

### 3.3 FTS Query Sanitization & Prefix Matching

Raw user input can contain characters that break SQLite FTS `MATCH` syntax (`"`, `*`, `-`, `:`, parentheses).

Create a pure `SanitizeFtsQueryUseCase`:

1. Split free-text terms on whitespace (preserving quoted phrases like `"slice of life"`).
2. Escape FTS special operators inside each token.
3. Append prefix wildcard `*` to each term (`"bera*"`) so typing partial words matches incrementally as the user types.
4. Combine tokens with implicit `AND` (`"title1"* "title2"*`).

### 3.4 Supported Query Operators (`ParseLibrarySearchQueryUseCase`)

| Operator | Example | Behavior |
| :--- | :--- | :--- |
| `author:` / `artist:` | `author:"naoki urasawa"` | Matches author or artist field (case-insensitive) |
| `tag:` / `-tag:` | `tag:seinen -tag:isekai` | Includes or excludes exact/partial genre tags |
| `status:` | `status:ongoing`, `status:completed`, `status:hiatus` | Filters by `Manga.status` |
| `unread:` | `unread:>5`, `unread:0`, `unread:>=1` | Numeric comparison on unread count |
| `downloaded:` | `downloaded:true`, `downloaded:>0` | Filters by downloaded chapter count |
| `merged:` / `missing:` | `merged:true`, `missing:true` | Filters merged series or series with chapter gaps |
| `scanlator:` | `scanlator:neko` | Matches manga containing chapters from scanlator |

- Quoted values (`author:"tsutomu nihei"`) support spaces cleanly.
- Unknown prefixes (for example, searching for a title containing a colon such as `Re:Zero`) fall back automatically to standard FTS free-text search instead of failing.

---

## 4. UI / UX Design Specifications

- **Operator Helper Bar**: When the Library search bar in [`LibraryScreenTopBar.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibraryScreenTopBar.kt) is focused, show a compact horizontal `LazyRow` of `AssistChip` shortcuts (`author:`, `tag:`, `-tag:`, `status:`, `unread:>0`, `missing:true`) using `Size` and `Gap` tokens.
- **Debounced Execution**: Debounce FTS queries by `150ms` inside `LibraryViewModel` on `Dispatchers.IO` and cancel superseded queries automatically via `flatMapLatest`.
- **Match Highlighting (Optional)**: When a title matches only via `alt_titles`, `author`, or `description`, display a subtle one-line match badge (for example, `Matched in author`) so the user understands why the title appeared.
- **No Conflict With Filter Sheet**: Inline query operators narrow the active view further without overwriting the user's persisted `LibraryPreferences` filter sheet switches.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Add `MangaFtsEntity`, `MangaFtsDao`, Room migration with `rebuild`, and exported schema JSON.
- [ ] **Step 2**: Implement `SanitizeFtsQueryUseCase`, `ParseLibrarySearchQueryUseCase`, and `ApplyLibrarySearchPredicatesUseCase` as pure Kotlin UseCases.
- [ ] **Step 3**: Integrate debounced FTS + operator filtering into [`LibraryViewModel.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibraryViewModel.kt).
- [ ] **Step 4**: Add quick-insert operator chips below [`LibraryScreenTopBar.kt`](../../../app/src/main/java/org/nekomanga/presentation/screens/library/LibraryScreenTopBar.kt) with localized `strings.xml` labels.
- [ ] **Step 5**: Add Robolectric migration + FTS query tests (diacritics, quotes, colons like `Re:Zero`, special characters) and unit tests for every operator and negation rule.
