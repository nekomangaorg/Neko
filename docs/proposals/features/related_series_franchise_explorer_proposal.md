# Technical Proposal: Related Series & Franchise Reading Order Explorer

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** December 2026  
**Target Milestone:** Neko 3.x Discovery & Metadata  
**Implementation State:** 🟡 Partially Present Baseline (Similar/Related Data Fetched by `SimilarHandler.kt` & `MangaSimilarEntity`; Structured Relationship Explorer is New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko already fetches related and similar titles in [`SimilarHandler.kt`](../../../app/src/main/java/eu/kanade/tachiyomi/source/online/handlers/SimilarHandler.kt) and caches them in `MangaSimilarEntity` (`manga_similar`), displayed in `org.nekomanga.presentation.screens.similar.*`. Both MangaDex (`/manga/{id}` `relationships` where `type == "manga"` and `related` is populated) and MangaBaka (`relations`) expose typed franchise relationships (`prequel`, `sequel`, `spin_off`, `side_story`, `main_story`, `alternate_story`, `adaptation`).
>
> **What This Proposal Adds:**
> Currently, direct franchise links (Prequels, Sequels, Spin-Offs) are mixed into the separate Similar screen rather than surfaced directly on Manga Details in reading order. This proposal adds a structured **Related & Franchise Explorer** section on Manga Details with relationship grouping and local library/read-progress badges.

---

## 1. Executive Summary & Vision

Readers finishing a manga often do not realize a direct sequel, epilogue one-shot, or prequel exists—or accidentally start a spin-off before the main story. Surfacing typed relationships directly on Manga Details with each entry's local library and reading status turns franchise navigation into a one-tap experience.

### The Objective
Present typed franchise relationships directly on Manga Details grouped cleanly by relationship type (Prequel, Sequel, Main Story, Spin-Off, Side Story, Alternate Version), enriched with local Room library status and unread counts.

### Key Highlights
1. **Inline Franchise Rail on Manga Details**: Compact horizontal section below Description / Artwork showing direct franchise links without requiring a separate Similar lookup.
2. **Reading-Order Grouping**: Orders relationship chips logically: *Prequel -> Main Story -> Sequel -> Side Story -> Spin-Off -> Alternate / Adaptation*.
3. **Local Progress Overlay**: Cross-references linked IDs against local Room `MangaEntity` / `ChapterEntity` so each card displays **In Library**, **Completed**, or **Unread (N)** badges automatically.
4. **MangaBaka Forward-Compatible**: Maps both MangaDex `related` strings and MangaBaka `relations` DTOs into a single provider-agnostic `RelatedMangaItem` domain model (aligning with [Migrating Primary Metadata & Search to MangaBaka](../migrations/mangabaka_migration_proposal.md)).

---

## 2. Architectural Design

```mermaid
graph TD
    MD["MangaDex Manga DTO\n(relationships[type=manga])"] --> Mapper[MapRelatedMangaUseCase]
    MB["MangaBaka Series DTO\n(relations)"] --> Mapper
    LocalDB[(Room: manga & chapters)] --> Enrich[EnrichRelatedWithLibraryStatusUseCase]

    Mapper --> Enrich
    Enrich -->|"ImmutableList<RelatedSeriesGroup>"| MangaVM[MangaViewModel]
    MangaVM --> Rail[RelatedSeriesSection]
    Rail -->|"Tap Entry"| Nav3["Navigation 3 -> Manga Details"]
```

---

## 3. Domain Specifications

Create immutable domain models in `org.nekomanga.domain.details`:

```kotlin
package org.nekomanga.domain.details

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList

enum class MangaRelationType(val displayOrder: Int) {
    Prequel(1),
    MainStory(2),
    Sequel(3),
    SideStory(4),
    SpinOff(5),
    AlternateStory(6),
    AlternateVersion(7),
    Doujinshi(8),
    SharedUniverse(9),
    Other(10),
}

@Immutable
data class RelatedMangaItem(
    val url: String,
    val title: String,
    val coverUrl: String?,
    val relationType: MangaRelationType,
    val inLibrary: Boolean = false,
    val localMangaId: Long? = null,
    val unreadCount: Int = 0,
    val isCompletedLocally: Boolean = false,
)

@Immutable
data class RelatedSeriesGroup(
    val relationType: MangaRelationType,
    val items: ImmutableList<RelatedMangaItem>,
)
```

- **Caching**: Reuse `MangaSimilarEntity` (or store typed relation rows cleanly alongside existing manga metadata refresh) so opening Manga Details offline still renders known franchise links without extra API requests.
- **Library Enrichment**: Batch-query local `MangaDao` by `url IN (:urls)` in one query (`EnrichRelatedWithLibraryStatusUseCase`) to avoid N+1 database lookups.

---

## 4. UI / UX Design Specifications

- **Manga Details Placement**: Render `RelatedSeriesSection` between the Description/Tags block and Chapter Header (or as a collapsible section when `> 0` direct franchise links exist).
- **Compact Cards**: Show vertical cover thumbnail (`MangaCover`), relationship badge pill (`Prequel`, `Sequel`, `Spin-Off`), 2-line title, and subtle library/progress pill (`In Library`, `Read`, `5 unread`).
- **Full Franchise Sheet**: When a franchise has `> 6` related works, show a **View All (N)** action that opens a grouped vertical list/sheet sorted by `MangaRelationType.displayOrder`.
- **Accessibility & Tokens**: Use `Size`, `Gap`, `MaterialTheme.colorScheme`, and `strings.xml` labels for every `MangaRelationType`.

---

## 5. Implementation Plan & Milestones

- [ ] **Step 1**: Define `MangaRelationType`, `RelatedMangaItem`, `RelatedSeriesGroup`, `MapRelatedMangaUseCase`, and `EnrichRelatedWithLibraryStatusUseCase`.
- [ ] **Step 2**: Ensure MangaDex relationship types are preserved during metadata fetch/cache (with clean adapter hook for MangaBaka `relations`).
- [ ] **Step 3**: Expose `relatedSeriesGroups` in Manga Details UI state via a focused controller (per [ViewModel Domain Controller Decomposition](../../adr/2026-12-24-viewmodel-domain-controller-decomposition.md)).
- [ ] **Step 4**: Build stateless `RelatedSeriesSection` and `RelatedSeriesFullSheet` composables with `@Preview` annotations.
- [ ] **Step 5**: Add unit tests for relation-type parsing, reading-order sorting, batch local-library enrichment, and deduplication.
