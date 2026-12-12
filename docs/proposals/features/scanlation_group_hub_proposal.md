# Technical Proposal: Scanlation Group Hub, Profiles & Follow Feeds

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** August 2026  
**Target Milestone:** Neko 3.3 Community & Discovery  
**Implementation State:** 🟡 Partially Present Baseline (Scanlator Filtering & Blocking exist; Group Profiles & Follow Feeds are New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko links scanlator names to chapters and lets users block or filter groups ([`BlockScanlator.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/usecases/manga/BlockScanlator.kt) and [`ScanlatorGroupRepository.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/data/database/repository/ScanlatorGroupRepository.kt)).
>
> **What This Proposal Adds:**
> This proposal adds group discovery and follow feeds. Users cannot view group details, browse translated series, open social links (Discord, Patreon, or Website), or follow groups. This feature adds group profile sheets, MangaDex group API integration, and a feed for followed groups.

---

## 1. Executive Summary & Vision

Scanlation groups translate manga on MangaDex. Neko supports blocking and filtering groups. However, users cannot discover a group's other works, view group profiles, or track group releases in one feed.

### The Objective
This proposal adds a **Scanlation Group Hub & Profile Subsystem** to Neko. Users tap any scanlator name to open a Group Profile screen or sheet. They can browse translated series, open social links (Discord, Patreon, Website), and follow groups for updates.

### Key Highlights:
1. **Interactive Group Profile Screen**: The screen displays the group bio, leader and members, release statistics, active languages, and social links (Discord, Website, Donation links).
2. **Group Translated Series Catalogue**: Users browse and search all manga translated by the group via MangaDex `/group/{id}` endpoints.
3. **Follow Scanlation Groups**: One-tap follow syncs with the user's MangaDex account and the local database.
4. **Dedicated Scanlator Release Feed**: A filterable tab in [FeedScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/FeedScreen.kt) displays recent chapters from followed scanlation groups.

---

## 2. Architectural Design

```mermaid
graph TD
    TapGroup[Tap Scanlator Name in ChapterRow / Manga Details] --> Nav[Navigate to GroupScreen / GroupSheet]
    
    subgraph Data Flow
        Nav --> GroupVM[ScanlatorGroupViewModel]
        GroupVM --> GroupRepo[ScanlatorGroupRepository]
        GroupRepo --> MDGroupAPI[MangaDex API: /group/{uuid}]
        GroupRepo --> MDSeriesAPI[MangaDex API: /manga?includedGroups[]={uuid}]
    end
    
    subgraph Presentation Layer [Jetpack Compose]
        GroupVM --> GroupProfileScreen[GroupProfileScreen]
        GroupProfileScreen --> GroupHeader[GroupHeader & Social Chips]
        GroupProfileScreen --> GroupMangaGrid[TranslatedMangaGrid]
        GroupProfileScreen --> FollowButton[Follow / Unfollow Action]
    end
    
    subgraph Feed Integration
        FollowButton --> DBFollows[(Room followed_groups table)]
        DBFollows --> FeedVM[FeedViewModel]
        FeedVM --> FeedScreen[Followed Groups Feed Tab in FeedScreen]
    end
```

---

## 3. Core Domain & Data Layer Changes

### 3.1 Domain Models

```kotlin
package org.nekomanga.domain.scanlator

import androidx.compose.runtime.Immutable
import org.nekomanga.domain.manga.DisplayManga

@Immutable
data class ScanlatorGroupDetails(
    val id: String, // UUID
    val name: String,
    val description: String?,
    val websiteUrl: String?,
    val discordUrl: String?,
    val ircChannel: String?,
    val twitterUrl: String?,
    val contactEmail: String?,
    val focusedLanguages: List<String>,
    val leaderUsername: String?,
    val members: List<String>,
    val isFollowed: Boolean,
    val isBlocked: Boolean,
    val totalMangaCount: Int = 0,
)

@Immutable
data class ScanlatorGroupScreenState(
    val isLoading: Boolean = true,
    val groupDetails: ScanlatorGroupDetails? = null,
    val translatedManga: List<DisplayManga> = emptyList(),
    val error: String? = null,
)
```

### 3.2 Database Entity for Followed Groups

```kotlin
@Entity(tableName = "followed_scanlator_groups")
data class FollowedScanlatorGroupEntity(
    @PrimaryKey val uuid: String,
    val name: String,
    val followedAt: Long = System.currentTimeMillis(),
)
```

---

## 4. UI / UX Design Specifications

### 4.1 Group Profile Screen (`GroupProfileScreen.kt`)
- **Header**: Show the group name, banner or avatar, active status badge, and follower count.
- **Social Action Row**: Show quick-action icon chips for **Discord**, **Website**, **Donation/Patreon**, and **Email**.
- **Actions Bar**: Show **Follow Group** (primary button), **Block Group** (secondary button), and **Share Link**.
- **Catalogue Grid**: Display all manga translated by the group with language badges and release counts.

### 4.2 Group Chapter Quick Navigation
- In [ChapterRow.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/components/ChapterRow.kt), open the Group Profile bottom sheet when the user taps the scanlator tag chip.

---

## 5. Technical Footprint & Integration

1. **MangaDex Network Layer**:
   - Add `fetchGroupDetails(uuid: String)` and `fetchGroupManga(uuid: String)` to `MangaHandler.kt` / `GroupHandler.kt`.
2. **Repository Layer**:
   - Update `ScanlatorGroupRepository.kt` to manage followed group state and caching.
3. **Presentation Layer**:
   - Create `org.nekomanga.presentation.screens.scanlator` with these files:
     - `ScanlatorGroupScreen.kt`
     - `ScanlatorGroupViewModel.kt`
     - `ScanlatorSocialLinksRow.kt`
4. **Feed Layer**:
   - Add a "Groups" sub-tab in [FeedScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/FeedScreen.kt) to show recent uploads from followed groups.

---

## 6. Implementation Plan & Milestones

- [ ] **Step 1**: Implement MangaDex API endpoints for group metadata and series queries.
- [ ] **Step 2**: Add the Room table for `followed_scanlator_groups` and repository methods.
- [ ] **Step 3**: Build `ScanlatorGroupScreen` with Material 3 tabs, social links, and a manga grid.
- [ ] **Step 4**: Connect chapter row scanlator chips to open group profile sheets.
