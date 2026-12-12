# Technical Proposal: Neko Lens (On-Device Manga OCR & Dictionary Assistant)

**Status:** Proposed / Under Review  
**Author:** Neko Development Team  
**Date:** August 2026  
**Target Milestone:** Neko 3.4 Reader Power-Tools  
**Implementation State:** 🔴 Completely New Feature (Not Present in Codebase)  

---

## 📌 Codebase Audit & Baseline Notes

> [!NOTE]
> **Current Codebase Baseline:**
> Neko's reader ([`ReaderActivity.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/ReaderActivity.kt), [`PagerViewer.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/pager/PagerViewer.kt), [`WebtoonViewer.kt`](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/webtoon/WebtoonViewer.kt)) draws raster bitmap images (JPEG/PNG/WebP) directly on canvas surfaces. It has no optical character recognition (OCR) or text interaction layer.
>
> **What This Proposal Adds:**
> This proposal adds an on-device OCR and text-selection overlay ("Neko Lens"). It uses Google ML Kit on-device Text Recognition for Japanese (vertical and horizontal), Korean, Chinese, and Latin scripts. Users can long-press dialogue bubbles to copy text, look up words in dictionaries (Yomitan, Aedict, Pleco), or translate text without screenshots or app switching.

---

## 1. Executive Summary & Vision

Many users read manga in Japanese, Korean, or Chinese to study languages or follow untranslated releases. Other users read translated scans but want to look up or copy stylized fonts, kanji names, or untranslated sound effects (SFX).

### The Objective
This proposal defines **Neko Lens**, an on-device OCR and text selection overlay for the reader viewer. When triggered by a tap or selection gesture, Neko detects speech bubbles and draws selectable text boxes over the manga page.

### Key Highlights:
1. **On-Device ML Kit Integration**: Uses Google ML Kit bundled modules for Japanese, Devanagari, Korean, and Latin text recognition. Processing runs offline on the device with no cloud calls.
2. **Interactive Text Bounding Boxes**: Tapping a dialogue bubble highlights the recognized text with Android selection handles (Copy, Share, Select All).
3. **Dictionary Deep-Linking**: Sends selected text directly to installed dictionary apps (Yomitan, Aedict, Akebi, Pleco, Google Translate, DeepL).
4. **On-Demand Execution**: Runs OCR only when the user triggers it via long-press or the lens button. Standard reading uses no extra CPU or battery.

---

## 2. Architectural Design

```mermaid
graph TD
    UserTrigger[User Long-Press or Taps Lens Button] --> ReaderUI[ReaderActivity / Compose Overlay]
    ReaderUI --> CaptureBitmap[Extract Visible Page Bitmap]
    
    subgraph On-Device OCR Pipeline
        CaptureBitmap --> MLKitInput[InputImage.fromBitmap]
        MLKitInput --> OCRRecognizers[ML Kit TextRecognizer\n(Japanese / Korean / Latin)]
        OCRRecognizers --> TextBlocks[Extracted TextBlocks & BoundingBoxes]
    end
    
    subgraph Interactive Layer
        TextBlocks --> LensOverlay[NekoLensCanvasOverlay]
        LensOverlay --> TapBubble[User Taps Dialogue Box]
        TapBubble --> ActionSheet[Text Action Modal Bottom Sheet]
        
        ActionSheet --> CopyClip[Copy to Clipboard]
        ActionSheet --> DictIntent[Send Intent to Yomitan / Aedict / Pleco]
        ActionSheet --> Translate[Quick On-Device Translation]
    end
```

---

## 3. Core Domain & Data Layer Changes

### 3.1 Domain Models

```kotlin
package org.nekomanga.domain.reader.lens

import android.graphics.Rect
import androidx.compose.runtime.Immutable

@Immutable
data class RecognizedTextBlock(
    val id: String,
    val rawText: String,
    val boundingBox: Rect,
    val lines: List<RecognizedTextLine>,
    val detectedLanguage: String?,
)

@Immutable
data class RecognizedTextLine(
    val text: String,
    val boundingBox: Rect,
)

@Immutable
data class NekoLensState(
    val isActive: Boolean = false,
    val isProcessing: Boolean = false,
    val detectedBlocks: List<RecognizedTextBlock> = emptyList(),
    val selectedBlock: RecognizedTextBlock? = null,
    val selectedText: String = "",
    val error: String? = null,
)
```

### 3.2 ML Kit OCR Engine Wrapper

```kotlin
package org.nekomanga.data.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.TextRecognition

class OnDeviceOcrEngine {
    private val japaneseRecognizer = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())

    suspend fun recognizeTextOnPage(bitmap: Bitmap): Result<List<RecognizedTextBlock>> {
        // Process bitmap asynchronously and map Vision TextBlocks to domain models
    }
}
```

---

## 4. UI / UX Design Specifications

### 4.1 Lens Reader Overlay
- When Neko Lens turns on:
  - Dim the reader page by 15% and show a subtle grid overlay.
  - Highlight recognized speech bubbles with semi-transparent rounded rectangles.
  - Show the recognized text in a readable popup when the user taps a bubble.

### 4.2 Text Action Bar
- Display quick action pills for selected text:
  - 📋 **Copy**: Copy clean text to the Android clipboard.
  - 📖 **Dictionary**: Send `ACTION_PROCESS_TEXT` or a direct `Intent` to installed dictionary apps.
  - 🌐 **Translate**: Show an offline translation using ML Kit On-Device Translate.

---

## 5. Technical Footprint & Integration

1. **Gradle Dependencies**:
   - `com.google.mlkit:text-recognition-japanese:16.0.1`
   - `com.google.mlkit:text-recognition-korean:16.0.1`
   - `com.google.mlkit:text-recognition:16.0.1` (Latin)
2. **Reader Integration**:
   - Add `ReaderBottomButton.Lens` to [ReaderBottomButton.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/eu/kanade/tachiyomi/ui/reader/settings/ReaderBottomButton.kt).
   - Add `NekoLensOverlay.kt` to the reader Compose viewport.
3. **Preferences**:
   - Add OCR language settings to [ReaderSettingsScreen.kt](file:///run/media/nonproto/WD4T/programming/workspace-android/Neko/app/src/main/java/org/nekomanga/presentation/screens/settings/screens/ReaderSettingsScreen.kt).

---

## 6. Implementation Plan & Milestones

- [ ] **Step 1**: Add ML Kit OCR dependencies and build `OnDeviceOcrEngine`.
- [ ] **Step 2**: Build the Compose overlay to map image coordinates to the screen viewport.
- [ ] **Step 3**: Implement text selection, clipboard copy, and dictionary intent forwarding.
- [ ] **Step 4**: Add the OCR trigger button to the Reader toolbar and configure long-press gestures.
