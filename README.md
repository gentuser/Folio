# Folio

Folio is an offline-first document scanner for Android. It captures paper
documents with the camera, straightens and enhances them, organizes them in
workspaces, and exports searchable, password-protected PDFs — all on-device,
with no account and no cloud.

**100% FOSS and fully offline.** OCR uses Tesseract and barcode detection uses
ZXing Core — no ML Kit, no Play Services, no Firebase, no analytics.

## Features

### Scanning and capture

- **CameraX capture** with a shared `ViewPort` for `Preview` and
  `ImageCapture`, `FIT_CENTER` preview, and EXIF orientation applied
  automatically to every captured or imported image.
- **Document mode** with a live guide frame in real page formats:
  **A4 portrait** (default), **A4 landscape**, **Letter**, and **Free**
  (full-screen with a safety margin). The guide is always centered inside
  the actual preview rectangle and respects the chosen aspect ratio.
- **Front / Back mode** for identity documents, with a guided two-step
  flow (`Step 1/2 — FRONT`, `Step 2/2 — BACK`), per-slot thumbnails, and a
  **Generate sheet** action that composes front and back onto a single
  white A4 page at true 1:1 physical scale (85.6 mm cards, 18 mm gap,
  1654×2339 px at 200 dpi).
- **ID document types**: CIE / driving licence / ID card (ID-1
  85.6 × 53.98 mm), paper ID card (148 × 105 mm, open), passport
  (176 × 125 mm, single shot), and generic booklet.
- **Tight card cropping**: a straight crop on the guide corners, then
  perspective straightening only when a strict card-corner detection
  succeeds; otherwise the safe straight crop is kept.
- **Add a page** to an existing document from the document grid: the
  camera opens directly, and **Save** appends the page to the document
  immediately — no PDF name, workspace, or tag prompt.
- **Auto-capture** (document mode, toggleable): `ImageAnalysis` detects
  the sheet with the same corner detection as the editor and captures
  only after ~700 ms of stability (corners within 1.2 %, sufficient
  area and sharpness), with a status banner and progress indicator.
  Falls back to the manual shutter at any time.
- **Gallery import** of photos into the crop editor.

### Crop and enhance

- **Crop mode toggle — Ritaglio / Prospettiva** (present in every page
  modification / acquisition view: import, camera, add page, edit existing
  page). **Ritaglio** is preselected: corner handles move proportionally
  (both adjacent sides), edge-center handles move only along their axis.
  **Prospettiva** frees only the four polygon corners, for sheets shot not
  parallel to the camera plane; returning to Ritaglio snaps the quad back
  to its bounding rectangle. Perspective moves reject any position that
  would make the quad non-convex, so `Matrix.setPolyToPoly` can never fail.
- **Rectified inset preview** in Prospettiva mode: a small preview of the
  already-warped page (with filter, adjustments and watermark applied),
  refreshed only when the drag is released — never during the drag.
- **Automatic sheet detection** ("Detect sheet") with heavy blur,
  gradient and sheet-mask segmentation, morphological closing, and
  validation of convexity and internal angles (65°–115°). On failure the
  current corners are kept and a hint suggests manual adjustment.
- **Filters** (always visible, applied in real time over the preview
  while the handles stay draggable): Original (default), Magic, Black &
  White (adaptive), Grayscale, Sharpen — plus brightness, contrast and
  exposure adjustments (neutral defaults: `0`, `1.0`, `0`).
- **Page format is export-only**: A4 portrait (595×842 pt), A4 landscape
  (842×595 pt), Letter (612×792 pt) and Auto (the real cropped-image
  proportions). Changing the format never moves or resizes the crop
  corners, and the PDF writer centers/fits the image on a white page
  without stretching it.
- **OCR text copy** from the current page preview.
- **Watermark**: optional diagonal semi-transparent text, visible live in
  the preview and fused at save time (default: *"Valid copy only on
  `<date>`"*), with editable text.
- **Unsaved-changes guard**: **Finito** (always visible, immediately after
  import) and Back (arrow or system button) ask *"Save changes?"* whenever
  there are unsaved changes — or, for a brand-new import, until the first
  successful save. The dialog offers three actions: **Cancel exit**
  (stay in the editor), **Discard**, and **Save** (saves, then exits).

### Document library (Home)

- **Card grid** with thumbnail, date, page count, workspace and formatted
  size (exported PDF size when available, otherwise the sum of the
  processed page images only).
- **Search** across titles, tags **and OCR text**; **sorting** by most
  recent (default), alphabetical, or size.
- **Workspaces** as filter chips; drag a card onto a chip to move it,
  with hover highlighting, auto-scrolling chips, and a drop banner.
- **Long-press action sheet**: rename, move to workspace, export/share
  PDF, save to phone via the system document picker, and delete
  (always confirmed).
- **Multi-select**: long-press or the checklist icon to select several
  documents, then delete them in bulk (with confirmation) or
  **merge them into one PDF** (current list order, pages by index).
- **Quick delete** from the card's ⋮ menu, always behind a confirmation
  dialog. Orphan documents with zero pages are cleaned up on start.
- Bottom bar: **Gallery**, **Scan**, **ID documents**, **QR / barcode**.

### Viewer

- Read-only vertical scroll with **pinch-to-zoom** and pan; at 1× the
  list scrolls freely between pages, panning is locked until zoomed.
  Double-tap toggles 1× ↔ 2.5×. The page indicator selects the first
  page at least 50% visible.
- **Share** and **Edit** (opens the multipage editor).
- **Add signature** and **Add text**: one of each per page, freely
  dragged, resized and rotated (pinch / two-finger gestures), with a
  confirm step. Confirmed overlays are baked into the page image on
  **Finish**, and the PDF is regenerated only if one was already
  exported. Back with un-flattened overlays asks to save, discard, or
  cancel the exit.
- **Edit page**: a single button that re-opens the editor on the already
  flattened page (`processedPath`, signatures/text already baked in),
  restoring its stored format, filter and adjustments. Save updates
  that page in place — no PDF dialog — and Back returns to the viewer.

### Editing a saved document

- **Page grid** with long-press drag-and-drop **reordering** (persisted).
- **Rotate a single page** by 90° (orientation and A4/Letter format
  swapped); rotation always works on a per-page file, never affecting
  other pages.
- **Delete a single page** behind a confirmation dialog whose wording
  distinguishes the last page (deletes the whole document) from other
  pages. Deleting the last page removes the document and returns Home.
- **Bulk actions** (⋮ menu): rotate **all** pages clockwise or
  counterclockwise, and **aggregate 2 pages per sheet** or **4 pages per
  sheet**. The sheet orientation follows the majority of the group's
  pages (portrait majority → vertical sheet, stacked 1×2; landscape
  majority → horizontal sheet, side by side 2×1; 4-up is always 2×2).
- **Undo**: every rotation or aggregation takes a snapshot first; the
  **Undo changes** button restores the previous state exactly (rows,
  files, dimensions). **Finish** ("Done") commits the changes, discarding
  the snapshot, and exits. Back with pending changes asks to save,
  discard, or cancel the exit.

### Signatures and text

- A reusable personal signature, added from Settings by **scanning**
  (3:1 guide) or **importing** an image. It is edited in a dedicated
  crop mode (crop frame, Original / Black & White / Grayscale,
  brightness, contrast, transparency threshold and stroke smoothing),
  then converted to a transparent-background PNG with adaptive
  background-relative alpha, feathered edges and auto-trim.
- In Settings the signature can be **exported** as a transparent PNG
  (system document picker) or **shared** via FileProvider.
- **One text block per page** (e.g. a place/date line) with black or
  dark-blue color, with the same drag / resize / rotate / confirm
  interactions as the signature. Both are flattened into the final page
  image at save time.

### PDF export

- **Raw PDF writer** embedding compressed JPEG bytes directly as
  `/Filter /DCTDecode` XObjects — no recompression through a canvas.
  All saved images are JPEG.
- **Five quality levels** (Low → High: 1100–2800 px long side, JPEG
  quality 50–92) with a slider showing the current level and an
  estimated final size (per page in Settings, total in the save dialog).
- **Password protection**: optional toggle in the save dialog and in the
  document export menu (RC4-128, PDF Standard Security Handler R=3,
  blank password = unencrypted), implemented from scratch and verified
  against `pypdf`.
- **Save dialog** for new scans: PDF name (pre-filled
  `folio-YYYY-MM-DD.pdf`, sanitized so a blank or extension-only name
  falls back to the default), quality, destination (app archive or a
  user-chosen folder via SAF `CreateDocument`), workspace chips plus
  "New workspace", multi-select tags, and optional password.
- **Smart OCR file names**: opening the save dialog runs OCR on the
  page and suggests `<Category>_<date>.pdf` from the recognised
  document type (e.g. `Ricevute_2026-12-31.pdf`, localised in six
  languages), only until the user edits the field.
- **Invisible OCR text layer**: recognized text is embedded as
  non-printing text aligned with the embedded JPEG, making the PDF
  searchable while visually identical.

### OCR and search

- **100% on-device OCR** with Tesseract via `tesseract4android` 4.8.0
  (JitPack, Apache-2.0), guarded by a `Mutex` around `TessBaseAPI`.
  Pages are indexed in the background after saving; Home search matches
  the recognized text. Language follows the app language
  (it/en/fr/es/pt/de, `eng` fallback). `tessdata_fast` models for all
  six languages are bundled in `assets/tessdata/` (Apache-2.0) and
  extracted to `filesDir/tessdata/` on first use; a document is only
  marked as OCR-indexed once models are actually available, so a
  missing-model run never poisons later indexing.
- **Automatic tags** from an IT/EN keyword table (pay slip, invoice,
  contract, licence, passport, receipt, bill, warranty, travel, …),
  applied only when the document has no user-chosen tags.

### QR and barcodes

- Live scanning with CameraX `ImageAnalysis` + ZXing Core
  (QR, EAN, Code 128, Data Matrix, PDF417, Aztec, …), plus detection
  from a gallery image. URLs, `mailto:` and `tel:` values open the
  appropriate app; everything else is copied to the clipboard.

### Folder import

- Pick a folder with the system document-tree picker (no
  `MANAGE_EXTERNAL_STORAGE`). The root and first-level subfolders are
  scanned for PDFs and JPEG/PNG images; duplicates are skipped.
  PDFs are rendered to page images, images are grouped by common
  prefix into multipage documents, compressed and given a PDF, with a
  progress dialog and a summary ("Imported N documents, M skipped").

### Workspaces

- A dedicated Room table (`WorkspaceEntity`, Room v5, non-destructive
  migrations only). Create from Home or Settings, rename from a chip's
  long-press or Settings, and delete from Settings — the **General**
  workspace cannot be deleted; non-empty areas ask whether to move
  everything to General or delete all their documents (second
  confirmation required).
- Validation: trimmed names, case-insensitive duplicate detection, only
  letters (accented allowed), digits, spaces, `-` and `_`; the on-disk
  `folderName` is derived by lower-casing, removing diacritics and
  mapping spaces to `_`. Renaming moves the directory on disk first
  (copy-and-verify fallback), then rewrites all document and page
  paths in a Room transaction; disk failure restores the previous
  state.
- Settings shows, per workspace, the display name, exact disk path,
  document count, total size, and a **Copy path** action.
- **Per-workspace lock**: a workspace can require fingerprint or
  device PIN (BiometricPrompt) before its documents are listed or
  opened. The whole app can also be locked on start and after
  30 s in background.

### Settings

- Language selector: System (default), Italiano, English, Français,
  Español, Português, Deutsch — applied live.
- Default PDF quality slider with per-page size estimate.
- Storage overview: base path (`filesDir/workspaces/`), per-workspace
  paths, counts and sizes.
- Signature management and folder import.

### Localization

- Fully localized in **six languages**: English (fallback), Italian,
  French, Spanish, Portuguese and German — 311 string keys, identical
  across all locales, with proper plurals.

## Privacy and storage

- **Everything stays on the device.** OCR runs on-device with Tesseract
  and barcode detection with ZXing Core; there is no account, analytics,
  or network upload.
- Saved images and PDFs live only in app-internal `filesDir`
  (`workspaces/<folder>/<documentId>/`); `cacheDir` holds only unsaved
  session temporary files. Paths are stored relative to `filesDir`.
- Room database `docuflow.db` (version 6) with explicit,
  non-destructive migrations only — no `fallbackToDestructiveMigration`.
  `android:allowBackup="false"` (le scansioni, anche documenti
  d'identità, non devono finire nel backup cloud del telefono).
- **Encrypted local backup** (`.folio`): workspaces, documents,
  pages and files are exported as JSON + files in a ZIP, then
  encrypted with AES-256-GCM (PBKDF2-HMAC-SHA256, 310 000
  iterations) under a user password via SAF. Restore reassigns
  document/page ids and rewrites file paths, so importing into a
  non-empty archive never overwrites existing rows. The password is
  never stored.

## Tech stack

| Area | Technology |
| --- | --- |
| Language / UI | Kotlin 2.2.10, Jetpack Compose (Material 3), Compose BOM 2026.02.01 |
| Camera | CameraX 1.4.1 (core, Camera2, lifecycle, View), ExifInterface 1.3.2 |
| On-device OCR | Tesseract via tesseract4android 4.8.0 (Apache-2.0, JitPack) |
| Barcode scanning | ZXing Core 3.5.3 (pure Java, no ML Kit) |
| Persistence | Room 2.7.0 (KSP 2.2.10-2.0.2), Navigation Compose 2.8.5 |
| Concurrency | Kotlin Coroutines 1.9.0 |
| Storage picker | DocumentFile 1.0.0 (SAF) |
| PDF | Hand-written raw PDF writer (JPEG XObjects, RC4-128 encryption, OCR text layer) |
| Build | Android Gradle Plugin 9.5.3, Gradle, JDK 11 |

## Libraries

### Production dependencies

| Library | Coordinate | Purpose |
| --- | --- | --- |
| Compose BOM | `androidx.compose:compose-bom:2026.02.01` | Version catalog for all Compose artifacts |
| Compose UI / Foundation / Material 3 | `androidx.compose.*` | UI framework |
| Compose Material Icons Extended | `androidx.compose.material:material-icons-extended` | Icons |
| Activity Compose | `androidx.activity:activity-compose:1.13.1` | Activity integration, result launchers |
| Core KTX | `androidx.core:core-ktx:1.20.0` | Kotlin extensions for core Android |
| Lifecycle Runtime KTX / Compose / ViewModel Compose | `androidx.lifecycle:*:2.11.1` | Lifecycle, `collectAsState`, ViewModels |
| CameraX Core / Camera2 / Lifecycle / View | `androidx.camera:*:1.4.1` | Camera capture, analysis, PreviewView |
| ExifInterface | `androidx.exifinterface:exifinterface:1.3.2` | EXIF orientation handling |
| DocumentFile | `androidx.documentfile:documentfile:1.0.0` | SAF folder/file access |
| Tesseract4Android | `com.github.adaptech-cz.Tesseract4Android:tesseract4android:4.8.0` | On-device OCR (JitPack only) |
| ZXing Core | `com.google.zxing:core:3.5.3` | Barcode / QR decoding |
| Room Runtime / KTX | `androidx.room:*:2.7.0` | Local database (compiler via KSP) |
| Navigation Compose | `androidx.navigation:navigation-compose:2.8.5` | In-app navigation |
| Kotlinx Coroutines Android | `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0` | Async work, Flow |

Repositories: Google Maven, Maven Central, and **JitPack** (only for
`tesseract4android`, which is not published on Maven Central). No
Google Play Services, ML Kit, or Firebase dependencies anywhere.

### Test dependencies

| Library | Coordinate | Scope |
| --- | --- | --- |
| JUnit 4 | `junit:junit:4.13.2` | Unit tests (197 tests) |
| Kotlinx Coroutines Test | `org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0` | Unit tests |
| AndroidX Test JUnit / Espresso | `androidx.test.ext:junit:1.3.0`, `androidx.test.espresso:espresso-core:3.7.0` | Instrumented tests |
| Compose UI Test JUnit4 | `androidx.compose.ui:ui-test-junit4` | Instrumented UI tests |
| Compose UI Test Manifest / Tooling | `androidx.compose.ui:ui-test-manifest`, `ui-tooling` | Debug builds |

### Build plugins

| Plugin | Version |
| --- | --- |
| Android Application (`com.android.application`) | 9.5.3 |
| Kotlin Compose (`org.jetbrains.kotlin.plugin.compose`) | 2.2.10 |
| KSP (`com.google.devtools.ksp`) | 2.2.10-2.0.2 |

## Requirements

- Android **API 28+** (minSdk 28; compile/target SDK 37).
- A recent stable release of Android Studio (AGP 9.5.3), JDK 11+.
- A first build downloads the Tesseract4Android (JitPack) and ZXing
  (Maven Central) dependencies, so an internet connection is needed
  once; afterwards the app runs fully offline.

## Build and test

```bash
./gradlew assembleDebug          # debug APK
./gradlew installDebug           # build and install on a connected device
./gradlew testDebugUnitTest      # JVM unit tests (197 tests)
./gradlew connectedDebugAndroidTest   # on-device tests (OCR / barcode)
```

## Project structure

```text
app/src/main/java/io/github/gentuser/folio/
├── FolioApplication.kt     App entry point (OCR init, workspaces)
├── MainActivity.kt         Single-activity Compose host
├── data/
│   ├── local/        Room entities, DAOs, AppDatabase (migrations v1–v5)
│   ├── model/        PageFilter, PageFormat, PdfQuality, IdDocumentType,
│   │                 ScanGeometry, Overlays, WorkspaceNameValidator
│   └── repository/   DocumentRepository (storage, stats, workspace/document operations)
├── domain/
│   ├── ImageProcessor      perspective warp, sheet/card detection, filters, EXIF
│   ├── DocumentComposer    A4 composition (front/back, 2-up / 4-up)
│   ├── PdfExporter         raw JPEG-XObject PDF writer, merge, share
│   ├── PdfEncryption       RC4-128 / R=3 Standard Security Handler
│   ├── PdfTextLayer        invisible OCR text layer (WinAnsi)
│   ├── OcrManager          Tesseract OCR (Mutex-guarded) + OcrIndexer, OcrModels
│   ├── AutoTags            automatic tags from OCR text
│   ├── BarcodeManager      ZXing barcode detection (live frames + gallery images)
│   ├── SignatureProcessor  transparent signature PNG
│   ├── OverlayRenderer     flattening signature/text into pages
│   ├── WatermarkRenderer   diagonal watermark
│   └── ImportManager       Folder import (PDFs and images)
└── ui/
    ├── navigation/   FolioNavHost (routes)
    ├── screens/      Home, Camera, CropAndEnhance, DocumentDetail,
    │                 DocumentViewer, Settings, BarcodeScan (+ ViewModels)
    ├── components/   DocumentThumbnail, PdfQualitySlider, WorkspaceDialogs,
    │                 UnsavedChangesDialog, LocalizedLabels
    └── theme/        Material 3 theme (Color, Theme, Type)
```

The launcher icon is Folio-branded (anthracite background, white sheet
with indigo folded corner), with adaptive, monochrome and legacy
`mipmap` variants.

## License

Folio is licensed under the GNU General Public License v3.0 — see
[LICENSE](LICENSE). Third-party libraries are used under their own
licenses (Apache-2.0 for Tesseract4Android and the AndroidX/Compose
stack, BSD-3-Clause for ZXing Core).
