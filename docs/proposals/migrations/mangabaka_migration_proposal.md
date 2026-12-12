# Technical Proposal: Migrating Neko's Primary Metadata & Search Provider to MangaBaka

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** August 2026  
**Target Milestone:** Neko 3.0 Architectural Modernization  

---

## 1. Executive Summary & Vision

Neko started as a dedicated client for [MangaDex](https://mangadex.org). Today, MangaDex acts as the **only metadata provider**, the **primary search engine**, the **catalog discovery index**, and the **primary chapter host**. Secondary reading sources ([Komga](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/source/online/merged/komga/Komga.kt), [Suwayomi](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/source/online/merged/suwayomi/Suwayomi.kt), [WeebCentral](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/source/online/merged/weebcentral/WeebCentral.kt), [Atsumaru](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/source/online/merged/atsumaru/Atsumaru.kt), [Comix](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/source/online/merged/comix/Comix.kt), and [Toonily](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/source/online/merged/toonily/Toonily.kt)) work only as merged sources attached to a parent MangaDex manga record.

### The Objective
This proposal migrates Neko's **primary metadata and search provider** to **[MangaBaka](https://mangabaka.org)**. It also converts **MangaDex into a first-class chapter and merge provider**.

### Key Architectural Shifts:
1. **Canonical Series Identity**: Use the **MangaBaka Series ID** (`MangaBakaSeries.id`) as the canonical ID for every series in Neko.
2. **Universal Search & Catalog Discovery**: Query MangaBaka's REST API (`/v1/series/search`) for in-app search, tag filters, genres, and demographics.
3. **MangaDex as Primary Merged Chapter Source**: Add MangaDex as a chapter source in Neko's merge engine. Link it automatically using [`MangaMappings`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/util/manga/MangaMappings.kt) and external cross-references.
4. **Decoupled Architecture**: Separate metadata (titles, descriptions, localized alt-titles, authors, artists, publishers, demographics, content ratings, related series, recommendations) from chapter hosting and page delivery.
5. **Zero Data Loss Migration**: Migrate user libraries, read markers, history, categories, bookmarks, and downloads automatically with Room migrations and offline mapping tables.

---

## 2. Architectural Comparison: Before vs. After

### Current Architecture (MangaDex-Centric)

```mermaid
graph TD
    UI[Compose UI / Browse / Search / Details]
    UI --> BrowseRepo[BrowseRepository / MangaViewModel]
    BrowseRepo --> MDSource["MangaDex Source (eu.kanade.tachiyomi.source.online.MangaDex)"]
    
    subgraph MDSourceScope ["MangaDex Monolith"]
        MDSource -->|Search & Browse| MDSearchAPI["MangaDex API (/manga)"]
        MDSource -->|Metadata & Details| MDMangaAPI["MangaDex API (/manga/{uuid})"]
        MDSource -->|Chapters & Feeds| MDChapterAPI["MangaDex API (/manga/{uuid}/feed)"]
        MDSource -->|Covers & Artwork| MDCoverAPI["MangaDex API (/cover)"]
    end

    subgraph MergedLayer ["Merge Subsystem"]
        BrowseRepo --> MergeRepo[MergeMangaRepository]
        MergeRepo --> MergedSources["Third-Party Merge Sources\n(Komga, Suwayomi, WeebCentral, Atsumaru...)"]
    end

    MDSourceScope --> DB[Room AppDatabase: manga table indexed by Dex UUID]
    MergedSources --> DBChapters[Room chapters table: attached to Dex manga_id]
```

### Proposed Architecture (MangaBaka Metadata Hub + Merged Chapter Providers)

```mermaid
graph TD
    UI[Compose UI / Browse / Search / Details]
    UI --> BrowseRepo[BrowseRepository / SearchHandler]
    UI --> MangaVM[MangaViewModel / MangaUpdateCoordinator]

    subgraph MetadataHub ["Primary Metadata & Discovery Hub (MangaBaka)"]
        BrowseRepo -->|Search & Filters| MBSearch["MangaBaka API (/v1/series/search)"]
        BrowseRepo -->|Discovery & Rankings| MBExplore["MangaBaka API (/v1/series/popular, /recent)"]
        MangaVM -->|Canonical Metadata| MBDetails["MangaBaka API (/v1/series/{id})"]
        MangaVM -->|Relationships & Cross-Links| MBRelations["MangaBaka Series DTO (relations, external links)"]
    end

    subgraph ChapterAggregation ["Chapter & Reading Engine"]
        MangaVM --> AutoMapper["MangaResolver / MangaMappings Engine"]
        AutoMapper -->|Auto-Resolve MangaDex UUID| MDMerge["MangaDex Chapter Source (MergeType.MangaDex)"]
        MangaVM --> MergeRepo[MergeMangaRepository]
        MergeRepo --> MDMerge
        MergeRepo --> ThirdPartyMerge["Third-Party Sources\n(Komga, Suwayomi, WeebCentral, Atsumaru, Toonily...)"]
        
        MDMerge -->|Fetch Chapters| MDCAPI["MangaDex API (/manga/{uuid}/feed)"]
        MDMerge -->|Read Pages| MDAtHome["MangaDex@Home Image CDN"]
    end

    MetadataHub --> DBManga["Room AppDatabase: manga table indexed by MangaBaka ID/URL"]
    ChapterAggregation --> DBChapters["Room AppDatabase: chapters table with source attribution"]
```

---

## 3. Core Domain & Data Layer Changes

### 3.1 Manga Identity & Canonical URL Structure

Currently, [`MangaEntity.url`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/database/entity/MangaEntity.kt#L13) and [`SManga.url`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/source/model/SManga.kt) store MangaDex relative paths (for example, `/manga/32d76d19-8a05-4db0-9fc2-e0b0648fe9d0`).

In the proposed schema:
- **Canonical URL**: Store as `/series/{mangabaka_id}` (for example, `/series/12345`).
- **Source Identifier**: Store `MangaBaka.ID` (for example, `200L`) in [`MangaEntity.source`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/database/entity/MangaEntity.kt#L12).
- **External Identifiers Mapping**:
  - `MangaEntity.mangadex_id`: Store in a dedicated column or map through the `merge_manga` table.
  - `anilist_id`, `my_anime_list_id`, `kitsu_id`, `manga_updates_id`, `anime_planet_id`: Populate directly from [`MangaBakaSourceSpecificData`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaSeriesMetadata.kt#L48).

### 3.2 Metadata Mapping Model

MangaBaka DTOs in [`org.nekomanga.data.network.mangabaka.dto`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto) provide multilingual metadata:

| Manga Domain Field | MangaBaka DTO Field | Transformation / Parsing Logic |
|---|---|---|
| `title` | [`MangaBakaSeries.titles`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaSeries.kt#L41) | Select by user language preference: Official EN title $\rightarrow$ Romanized Native $\rightarrow$ Native $\rightarrow$ Secondary. |
| `altTitles` | `titles`, `secondaryTitles` | Flatten list and join with `Constants.ALT_TITLES_SEPARATOR`. |
| `author` | [`MangaBakaSeries.authors`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaSeries.kt#L25) | Join with `authors.joinToString(", ")`. |
| `artist` | [`MangaBakaSeries.artists`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaSeries.kt#L26) | Join with `artists.joinToString(", ")`. |
| `description` | [`MangaBakaSeries.description`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaSeries.kt#L27) | Map directly. |
| `status` | [`MangaBakaSeries.status`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaSeries.kt#L30) | `RELEASING` $\rightarrow$ `ONGOING`, `COMPLETED` $\rightarrow$ `COMPLETED`, `HIATUS` $\rightarrow$ `ON_HIATUS`, `CANCELLED` $\rightarrow$ `CANCELLED`. |
| `genre` | [`MangaBakaSeries.genresV2`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaSeries.kt#L42) & `tagsV2` | Flatten genres, tags, and content rating tags. |
| `thumbnail_url` | [`MangaBakaCover`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaCommonModels.kt#L19) | Select resolution based on quality preference (`x350.x1`, `x250.x1`, or `raw.url`). |
| `rating` | [`MangaBakaSeries.rating`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaSeries.kt#L36) | Format Bayesian rating to 2 decimal places. |
| `seriesType` | [`MangaBakaSeries.type`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaSeries.kt#L35) | `MANGA`, `MANHWA`, `MANHUA`, `NOVEL`, `OEL`, `OTHER`. |

---

## 4. Universal Search & Catalog Discovery

### 4.1 Search Pipeline Overhaul

Route [`SearchHandler`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/source/online/handlers/SearchHandler.kt) and [`BrowseRepository`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/source/browse/BrowseRepository.kt) to MangaBaka search endpoints.

#### Query Capabilities:
- **Keyword Search**: Match titles, romanized titles, native titles, and synonyms (`/v1/series/search?q={query}`).
- **Taxonomy Filtering (Tags V2)**: Support include and exclude filters with MangaBaka Tag IDs (`included_tag_ids`, `excluded_tag_ids`).
- **Content Rating Filtering**: Filter by `safe`, `suggestive`, `erotica`, and `pornographic` ([`MangaBakaContentRating`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaEnums.kt#L24)).
- **Media Type Filtering**: Filter by Manga, Manhwa, Manhua, OEL, or Novels ([`MangaBakaMediaType`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaEnums.kt#L32)).
- **Publication Status**: Filter by `releasing`, `completed`, `hiatus`, `cancelled`, or `upcoming`.
- **Publication Year Range**: Filter by start year and end year.
- **Sorting Options**:
  - Rating (Highest to Lowest)
  - Popularity / Follower count
  - Last Updated timestamp
  - Alphabetical (A-Z, Z-A)
  - Relevance score

### 4.2 Explore / Browse Feeds

Update the Home tab in [`BrowseViewModel`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/source/browse/BrowseViewModel.kt) to display a composite feed:
1. **Trending / Popular Series** (from MangaBaka API)
2. **Top Rated Series** (from MangaBaka API)
3. **Recently Added Titles** (from MangaBaka API)
4. **Latest Chapters / Follows Feed** (streamed from authenticated MangaDex feeds and mapped to MangaBaka series)

---

## 5. MangaDex as Primary Chapter & Merge Provider

### 5.1 The New Role of MangaDex

MangaDex moves from primary database source to **primary chapter source**. Neko keeps these MangaDex reading features:
- Fast MangaDex@Home chapter page downloads.
- Language filtering (`filtered_language`) and scanlator group filtering (`filtered_scanlators`).
- Blocked scanlator group and blocked uploader filters.
- MangaDex forum comment thread integration ([`thread_id`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/database/entity/MangaEntity.kt#L40)).
- MangaDex user library sync (follows and read chapters).

### 5.2 Auto-Mapping Engine: Linking MangaBaka to MangaDex

When a user opens or adds a MangaBaka series, Neko runs a multi-tier resolver to link the matching MangaDex chapter source:

```mermaid
flowchart TD
    Start["User opens/adds MangaBaka Series (ID: mb_id)"] --> Step1{"Check Local Offline DB\n(MangaMappings.getMangadexUUID)"}
    
    Step1 -->|Found UUID| LinkMD["Auto-attach MangaDex Merge Record\n(MergeType.MangaDex, url: /manga/uuid)"]
    
    Step1 -->|Not Found| Step2{"Check MangaBaka API\nlinks / source data"}
    
    Step2 -->|Contains MD Link| LinkMD
    
    Step2 -->|Not in API| Step3{"Search MangaDex API\n(query = sanitized title)"}
    
    Step3 -->|High-Confidence Match| LinkMD
    Step3 -->|No Exact Match| PromptManual["Display 'Merge Chapter Source' banner\nin Manga Details"]
    
    LinkMD --> FetchChapters["Fetch MangaDex Chapters\n& Combine with other Merged Sources"]
```

#### Mapping Tiers:
1. **Tier 1: Offline Database ([`MangaMappings`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/util/manga/MangaMappings.kt))**:
   Neko bundles a precompiled SQLite database (`neko_mapping.db`). It maps MangaBaka IDs (`mb`), MangaDex UUIDs (`mdex`), AniList (`al`), MyAnimeList (`mal`), and MangaUpdates (`mu`). Lookup takes **< 1ms**.
2. **Tier 2: MangaBaka Series Metadata**:
   MangaBaka returns external links and source mappings in [`MangaBakaSeries.links`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaSeries.kt#L39) and [`MangaBakaSeries.source`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/network/mangabaka/dto/MangaBakaSeries.kt#L48).
3. **Tier 3: Fuzzy Title Resolution via MangaDex API**:
   For new MangaBaka entries missing from the offline database, Neko queries MangaDex `/manga?title={title}` to find the UUID.
4. **Tier 4: Manual Merge Search UI**:
   If automatic matching fails (for example, a distinct localized title), the user can tap "Link MangaDex" in the Merge Sheet to pair the series manually.

### 5.3 Extension of `MergeType`

Extend [`MergeType`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/database/models/MergeMangaImpl.kt#L34) to include MangaDex as an official merge source:

```kotlin
enum class MergeType(
    val id: Int,
    val scanlatorName: String,
    val baseUrl: String = "",
    val multiMerge: Boolean = false,
) {
    Invalid(id = -1, scanlatorName = "Invalid Merge source"),
    MangaDex(
        id = 0,
        scanlatorName = "MangaDex",
        baseUrl = "https://mangadex.org",
        multiMerge = false,
    ),
    Komga(id = 1, scanlatorName = Komga.name, multiMerge = true),
    Toonily(id = 2, scanlatorName = Toonily.name, baseUrl = Toonily.baseUrl),
    WeebCentral(id = 3, scanlatorName = WeebCentral.name, baseUrl = WeebCentral.baseUrl),
    Suwayomi(id = 5, scanlatorName = Suwayomi.name, multiMerge = true),
    MangaBall(id = 7, scanlatorName = MangaBall.name, baseUrl = MangaBall.baseUrl),
    ProjectSuki(id = 9, scanlatorName = ProjectSuki.name, baseUrl = ProjectSuki.baseUrl),
    Comix(id = 10, scanlatorName = Comix.name, baseUrl = Comix.baseUrl),
    Atsumaru(id = 11, scanlatorName = Atsumaru.name, baseUrl = Atsumaru.baseUrl);
}
```

---

## 6. Multi-Source Merging & Chapter Aggregation

A series can combine chapters from **MangaDex** and secondary sources (such as Komga, Suwayomi, aggregator sites, or webtoon providers):

```
┌────────────────────────────────────────────────────────┐
│               Canonical Series (MangaBaka)             │
│               ID: 1042 | "Sousou no Frieren"          │
└───────────────────────────┬────────────────────────────┘
                            │
        ┌───────────────────┼────────────────────┐
        │                   │                    │
┌───────▼────────┐  ┌───────▼────────┐  ┌────────▼────────┐
│  MangaDex (0)  │  │   Komga (1)    │  │  Suwayomi (5)   │
│  (Ch. 1 - 130) │  │  (Vol. 1 - 11) │  │  (Ch. 131-135)  │
└───────┬────────┘  └───────┬────────┘  └────────┬────────┘
        │                   │                    │
        └───────────────────┼────────────────────┘
                            │
┌───────────────────────────▼────────────────────────────┐
│          Unified Chapter List (Smart Sorting)          │
│          - Deduplication by Chapter/Volume Number       │
│          - Source Badging (MangaDex, Komga, etc.)      │
│          - Unified Read State & History Tracking       │
└────────────────────────────────────────────────────────┘
```

[`MangaUpdateCoordinator`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaUpdateCoordinator.kt) refreshes metadata from MangaBaka. At the same time, it fetches and combines chapters from MangaDex and all attached merge sources.

---

## 7. Database Migration & Backward Compatibility

### 7.1 Room Database Migration (Schema 46 $\rightarrow$ Schema 47)

A Room migration upgrades existing libraries without data loss:

```kotlin
val MIGRATION_46_47 = object : Migration(46, 47) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // 1. Add mangabaka_id column if needed or update url scheme
        db.execSQL("ALTER TABLE manga ADD COLUMN mangabaka_id INTEGER DEFAULT NULL")
        
        // 2. Ensure merge_manga table supports MangaDex merge records
        // 3. Populate MangaDex merge records for existing MangaDex library items
        db.execSQL("""
            INSERT INTO merge_manga (manga_id, cover_url, url, title, merge_type)
            SELECT id, thumbnail_url, url, title, 0
            FROM manga
            WHERE source = 24992809278782  -- Legacy MangaDex Source ID
              AND url LIKE '/manga/%'
        """)
    }
}
```

### 7.2 Post-Migration Library Resolution Worker

A background `OneTimeWorkRequest` processes all existing library manga:
1. Extract the MangaDex UUID from `manga.url`.
2. Look up the MangaBaka ID with [`MangaMappings.getMbId(uuid)`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/util/manga/MangaMappings.kt#L56).
3. If a mapping exists:
   - Set `manga.url` to `/series/${mbId}`.
   - Set `manga.source` to `MangaBaka.ID`.
   - Refresh metadata (cover, alt titles, tags) during the next library update.
4. If no mapping exists in the offline database:
   - Schedule a MangaBaka API lookup by title or MangaDex link.

### 7.3 Backup & Restore Backward Compatibility

Update [`BackupRestorer`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/backup/BackupRestorer.kt) and [`RestoreHelper`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/backup/RestoreHelper.kt) to:
- Detect legacy backup items where `source == MangaDex.id` and `url` matches `/manga/{uuid}`.
- Convert each legacy manga record into a MangaBaka entry with a MangaDex merge entry during restore.

---

## 8. Deep Linking & Tracker Integration

### 8.1 Unified Deep Link Routing

Update [`DeepLinkViewModel`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/deepLink/DeepLinkViewModel.kt) to route URLs from all supported platforms:
- **MangaBaka Links**: `https://mangabaka.org/series/{id}` $\rightarrow$ Open Manga Details directly with the MangaBaka ID.
- **MangaDex Links**: `https://mangadex.org/title/{uuid}` $\rightarrow$ Resolve the MangaBaka ID via `MangaMappings.getMbId(uuid)`, attach the MangaDex chapter source, and open Manga Details.
- **Third-Party Tracker Links**: Resolve AniList, MyAnimeList, and MangaUpdates links to the MangaBaka series entry.

### 8.2 MangaBaka Tracker Unification

[`MangaBakaApi`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/data/track/mangabaka/MangaBakaApi.kt) already implements OAuth 2.0 PKCE tracking. This unifies series metadata and user tracking. When a user adds a series to the library, Neko links tracking status by exact ID without fuzzy search.

---

## 9. UI / UX Design Specifications

### 9.1 Browse & Search Screen
- **Filter Sheet**: Use MangaBaka V2 taxonomy:
  - Hierarchical genre and tag tree with parent-child categories.
  - Media Type chips (Manga, Manhwa, Manhua, Novel, OEL).
  - Content Rating filters (`Safe`, `Suggestive`, `Erotica`, `Pornographic`).
  - Publication Status and Year range sliders.
- **Search Header**: Show real-time text search and filter count badges.

### 9.2 Manga Details Screen
- **Rich Metadata Display**: Show MangaBaka ratings, publication dates, localized alt titles, anime adaptation badges, and publishers.
- **Source & Chapter Provider Indicators**: Show active chapter provider chips (for example, `MangaDex`, `Komga`). Provide one-tap access to merge management.
- **Related & Recommended Series**: Show MangaBaka relationships (prequels, sequels, spin-offs, adaptations) and recommendations.

### 9.3 Merge Management Sheet
- Place MangaDex first in the Merge Sheet as the primary chapter source.
- Let users inspect the MangaDex link, toggle automatic or manual mapping, search for MangaDex entries, or attach other merge sources.

---

## 10. Phased Implementation Roadmap

```mermaid
gantt
    title MangaBaka Migration Implementation Phases
    dateFormat  YYYY-MM-DD
    section Phase 1: Core Client & DTOs
    MangaBaka Network Client & Endpoints       :p1_1, 2026-09-01, 7d
    Taxonomy & Tag Engine (Tags V2)           :p1_2, after p1_1, 5d
    section Phase 2: MangaDex Merge Engine
    Add MangaDex to MergeType                 :p2_1, 2026-09-10, 5d
    MangaResolver & Mapping Engine            :p2_2, after p2_1, 7d
    section Phase 3: Browse & Search
    MangaBaka SearchHandler                   :p3_1, 2026-09-20, 7d
    BrowseViewModel & Filter Sheet Rewrite    :p3_2, after p3_1, 7d
    section Phase 4: Database & Migration
    Room DB Migration 46 -> 47                :p4_1, 2026-10-01, 5d
    Background Library Upgrade Worker         :p4_2, after p4_1, 5d
    Backup/Restore Compatibility              :p4_3, after p4_2, 4d
    section Phase 5: UI/UX & Details
    Manga Details & Related Series Polish     :p5_1, 2026-10-15, 7d
    Merge Sheet MangaDex UI                   :p5_2, after p5_1, 5d
    section Phase 6: QA & Release
    End-to-End Integration Testing            :p6_1, 2026-10-25, 10d
    Beta Release & Community Feedback         :p6_2, after p6_1, 14d
```

### Phase Details:
- **Phase 1: Foundation & Networking**
  - Implement the MangaBaka service layer (`/v1/series`, `/v1/series/search`, `/v1/tags`, `/v1/genres`).
  - Cache MangaBaka tag and genre data locally for fast filter rendering.
- **Phase 2: MangaDex Provider Decoupling**
  - Extract MangaDex chapter fetching into a standalone chapter provider.
  - Implement `MergeType.MangaDex` and auto-resolution with `MangaMappings`.
- **Phase 3: Search & Discovery Migration**
  - Migrate `BrowseRepository` and `SearchHandler` to MangaBaka.
  - Update `BrowseScreenState`, `DexFilters`, and `FilterBrowseSheet` to use MangaBaka filters.
- **Phase 4: Persistence & Data Migration**
  - Implement Room migration `MIGRATION_46_47`.
  - Build `LibraryMigrationJob` to convert existing user libraries in the background.
  - Update `BackupCreator` and `BackupRestorer` for cross-version compatibility.
- **Phase 5: UI & Deep Linking Refactor**
  - Update `MangaDetails` UI to show MangaBaka metadata and relationships.
  - Update `DeepLinkViewModel` for universal URI routing.
- **Phase 6: Verification & Release**
  - Run unit and UI tests.
  - Release a beta build with fallback diagnostics.

---

## 11. Risk Analysis & Mitigation Strategies

| Risk / Challenge | Impact | Mitigation Strategy |
|---|---|---|
| **MangaBaka API Rate Limits** | High | Add OkHttp HTTP caching, cache taxonomy in Room, and debounce search input by 400ms. |
| **Series Without MangaDex Mapping** | Medium | Fall back to MangaDex title search, and add a manual "Link Chapter Source" action in Manga Details. |
| **Offline Library Browsing** | Low | Store all MangaBaka metadata in Room so offline browsing and downloaded chapters still work. |
| **MangaDex Specific Features (Comments, MD@Home)** | Low | Store the MangaDex UUID in `merge_manga` and pass it to MangaDex service calls. |
| **MangaBaka Service Downtime** | Medium | Keep cached metadata readable. Chapter fetching and reading from MangaDex and other merge sources still work. |

---

## 12. Conclusion & Next Steps

Migrating to MangaBaka separates metadata and search from chapter delivery. Neko gains richer series metadata while keeping its MangaDex reading experience.

### Recommended Next Actions:
1. Gather feedback on taxonomy filters and filter UI.
2. Finalize the MangaBaka REST API client.
3. Review the Room database migration script (`MIGRATION_46_47`).
