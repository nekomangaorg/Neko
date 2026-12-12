# Technical Proposal: Native MangaDex Discussion Threads & Inline Chapter Comments

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** August 2026  
**Target Milestone:** Neko 3.2 Community & Engagement  
**Implementation State:** 🟡 Partially Present Baseline (WebView Forum Wrapper exists; Native Compose Discussion Engine is New)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko fetches MangaDex forum thread IDs using [`fetchChapterCommentId()`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/source/online/handlers/MangaHandler.kt#L235). It shows comment buttons in chapter rows, details headers, and the reader toolbar. Clicking a button opens the external forum thread in an in-app WebView wrapper ([`context.openInWebView`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/manga/MangaViewModel.kt#L1960)).
>
> **What This Proposal Adds:**
> This proposal replaces the WebView wrapper with a native Jetpack Compose comment feed. The feed reads MangaDex Discourse REST endpoints directly. It adds native Markdown and BBCode parsing, tap-to-reveal spoiler tags, end-of-chapter discussion sheets, and authenticated reply and upvote actions.

---

## 1. Executive Summary & Vision

MangaDex community discussions allow readers to discuss plot twists, review releases, share theories, and react to chapters.

Currently, Neko opens the desktop MangaDex forum thread inside an in-app WebView wrapper. This creates a slow experience with web layout scaling issues and separate login sessions.

### The Objective
This proposal defines a **Native MangaDex Discussion & Comments Engine** built in Jetpack Compose. It calls MangaDex's Discourse/Forum REST API directly to show fast comment feeds inside the reader and manga details screens.

### Key Highlights:
1. **Native Compose Discussion Feed**: Renders smooth scrolling lists with nested replies, Coil-cached avatars, and author badges.
2. **BBCode and Markdown Parser with Spoiler Tags**: Parses MangaDex forum BBCode and Markdown, including links, user mentions, quotes, emojis, and `[spoiler]` tags with tap-to-reveal animations.
3. **End-of-Chapter Discussion Sheet**: Shows top comments at the end of a chapter inside the reader without leaving the reading flow.
4. **Authenticated Actions**: Signed-in MangaDex users can upvote posts, reply to comments, and submit new chapter comments inside Neko.

---

## 2. Architectural Design

```mermaid
graph TD
    UI[Reader Activity / Manga Details / Bottom Sheet] --> CommentVM[CommentViewModel]
    CommentVM --> CommentRepo[MangaDexCommentRepository]
    CommentRepo --> MDForumAPI[MangaDex Forum / Discourse API Client]
    
    subgraph Parsing & Rendering
        CommentRepo --> Formatter[BBCodeAndMarkdownParser]
        Formatter --> AnnotatedText[AnnotatedString with Inline Spoilers]
        AnnotatedText --> ComposeRow[NativeCommentRow]
    end
    
    subgraph Interactions
        ComposeRow -->|Tap Spoiler| RevealState[Toggle Spoiler State]
        ComposeRow -->|Like / Reply| AuthAPI[Authenticated Forum Action Request]
    end
```

---

## 3. Core Domain & Data Layer Changes

### 3.1 Domain Models

```kotlin
package org.nekomanga.domain.comment

import androidx.compose.runtime.Immutable
import java.time.Instant

@Immutable
data class DexCommentItem(
    val id: Long,
    val threadId: Long,
    val authorUsername: String,
    val authorAvatarUrl: String?,
    val rawContent: String,
    val parsedContent: List<CommentContentBlock>, // Text, Quote, Spoiler, Image
    val createdAt: Instant,
    val replyToCommentId: Long?,
    val voteCount: Int,
    val userVoted: Boolean,
    val isOp: Boolean,
)

sealed interface CommentContentBlock {
    data class Text(val content: String) : CommentContentBlock
    data class Spoiler(val hiddenContent: String, val isRevealed: Boolean = false) : CommentContentBlock
    data class Quote(val author: String?, val content: String) : CommentContentBlock
    data class Image(val url: String) : CommentContentBlock
}

@Immutable
data class CommentThreadState(
    val isLoading: Boolean = true,
    val threadId: Long? = null,
    val comments: List<DexCommentItem> = emptyList(),
    val totalCount: Int = 0,
    val error: String? = null,
    val isPosting: Boolean = false,
)
```

### 3.2 MangaDex Forum Client

```kotlin
package org.nekomanga.data.network.mangadex

interface MangaDexForumService {
    suspend fun getThreadComments(threadId: Long, page: Int = 1): Result<List<DexCommentDto>, NetworkError>
    suspend fun postComment(threadId: Long, message: String): Result<DexCommentDto, NetworkError>
    suspend fun voteComment(commentId: Long, isUpvote: Boolean): Result<Unit, NetworkError>
}
```

---

## 4. UI / UX Design Specifications

### 4.1 Reader End-of-Chapter Comments Sheet ([ReaderActivity.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt))
- When the user reaches the end of a chapter in Webtoon or Pager mode, show a "Chapter Discussion" preview card with the top 3 comments.
- Tapping the card opens an expandable modal bottom sheet with the full discussion thread.
- Show a floating input bar so users can write a reply without blocking the chapter viewer.

### 4.2 Spoiler Tag Interaction
- Render spoilers as blurred or shaded pills with a lock icon 🔒.
- Tapping a spoiler pill reveals the hidden text with a fade animation to prevent accidental spoilers.

---

## 5. Technical Footprint & Integration

1. **Network Layer**:
   - Create `MangaDexForumService.kt` and `MangaDexForumServiceImpl.kt` using Neko's OkHttp client.
2. **Parser Module**:
   - Create `MangaDexBBCodeParser.kt` to convert forum markup into Compose `AnnotatedString` and `CommentContentBlock` items.
3. **Presentation Layer**:
   - Create `org.nekomanga.presentation.screens.comment`:
     - `CommentBottomSheet.kt`
     - `CommentThreadItem.kt`
     - `CommentInputField.kt`
   - Connect the comments sheet to [MangaScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/MangaScreen.kt) and [ReaderActivity.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt).

---

## 6. Implementation Plan & Milestones

- [ ] **Step 1**: Implement the `MangaDexForumService` network client and pagination parser.
- [ ] **Step 2**: Implement the BBCode and Markdown AST parser with spoiler block extraction.
- [ ] **Step 3**: Build the native Compose `CommentBottomSheet` and `CommentThreadItem`.
- [ ] **Step 4**: Implement authenticated comment submission and upvote actions.
