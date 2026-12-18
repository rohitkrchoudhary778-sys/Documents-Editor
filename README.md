# DocuPix — All-in-One Offline PDF & Image Toolkit

DocuPix is a privacy-first, 100% offline Android utility application built with **Kotlin**, **Jetpack Compose (Material Design 3)**, **Room**, **DataStore**, **WorkManager**, **Apache PDFBox Android**, and **native Android graphics & PDF APIs**.

## Core Modules

- **Image Compression Engine**: Binary-search quality optimization targeting exact KB/MB goals (`10 KB` to `2 MB` or custom), adaptive dimension scaling, EXIF orientation & metadata preservation, lossless PNG optimization, and Before/After preview comparison.
- **Image Resizer & Format Converter**: Resize by pixels, percentage, aspect ratio, or print size (`mm @ DPI`) using Bilinear or Catmull-Rom Bicubic interpolation; convert across JPEG, PNG, WEBP, and 24-bit BMP with transparency fill controls.
- **Passport Photo Studio**: Configurable official presets (`35×45 mm`, `2×2 in`, `35×35 mm`, custom presets stored in Room), DPI selection, pan/zoom/rotate, edge-aware background replacement, and multi-copy printable A4/Letter/4×6/5×7 PDF & JPEG sheets.
- **Image Editor & Image Merger**: Non-destructive edit stack with Undo/Redo, crop, rotate, straighten, perspective keystone warp, 9 color/tone adjustments, 10 filters, freehand draw, text, shapes, borders, watermarks, and grid/strip collage merger.
- **PDF Suite & Full PDF Editor**: Merge (2–50+ PDFs), Split (every page, custom ranges, extract selected, every N pages), Compress (embedded image recompression + metadata cleanup), PDF ↔ Image, Page Manager (rotate, reorder, duplicate, delete, insert blank, append), Password Protection & Authorized Decryption, plus full overlay/AcroForm PDF Editor with interactive Signature Pad.
- **Document Converter**: Pure offline OOXML/PDF conversion (`DOCX ↔ PDF`, `XLSX ↔ PDF`, `PPTX ↔ PDF`, `TXT → PDF`, `HTML → PDF`) with automatic scanned-PDF detection and on-device offline OCR fallback (`ML Kit Text Recognition`).
- **Batch Studio & File Vault**: WorkManager background queue with progress, pause/resume, cancel, retry, and organized local workspace with search, sort, filter, folders, rename, SAF export, and FileProvider sharing.

## Privacy & Architecture

- **Zero AI / Zero Cloud**: No generative AI APIs, no cloud uploads, no login, no analytics, and zero broad storage permissions (uses Android Photo Picker and Storage Access Framework).
- **Clean Architecture + MVVM**: Modular separation across `core/model`, `data/local` (Room 7-table schema + DataStore), `data/repository`, `domain/engine`, `worker`, and `ui/screens`.

## Build & Test Instructions

### 1. Run Unit & Robolectric Tests
```bash
./gradlew :app:testDebugUnitTest
```

### 2. Build Debug APK
```bash
./gradlew :app:assembleDebug
```
Output APK: `app/build/outputs/apk/debug/app-debug.apk`

### 3. Build Release APK / Signed Release AAB
Configure your signing keystore credentials via environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) or Android Studio's **Build > Generate Signed Bundle / APK** wizard:
```bash
./gradlew :app:assembleRelease
./gradlew :app:bundleRelease
```
Output AAB: `app/build/outputs/bundle/release/app-release.aab`
