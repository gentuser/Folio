# Folio

Folio is an offline-first document scanner for Android. It captures paper
documents with the camera, straightens and enhances them, organizes them in
workspaces, and exports searchable, password-protected PDFs — all on-device,
with no account and no cloud.

**100% FOSS and fully offline.** OCR uses Tesseract and barcode detection uses
ZXing Core — no ML Kit, no Play Services, no Firebase, no analytics.

Current release: **1.1.1** (`versionCode` 3).

## Features

### Scanning and capture

- **CameraX capture** with a shared `ViewPort` for `Preview` and
  `ImageCapture`, `FIT_CENTER` preview, and EXIF orientation applied
  automatically to every captured or imported image.
- **Document mode** with a live guide frame in real page formats:
  **A4 portrait** (default), **A4 landscape**, **Letter**, and **Free**
  (full-screen with a safety margin). The guide is always centered inside
  the actual preview rectangle and respects the chosen aspect ratio.
  The selected guide format and the auto-capture toggle are preserved
  when returning from the editor, so the camera reopens exactly as it
  was left.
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
- **Auto-capture** (document mode, **off by default** — enable it
  explicitly with the camera toggle): `ImageAnalysis` detects the
  sheet with the same corner detection as the editor and captures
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
- **Watermark**: optional diagonal semi-transparent text, visible live in
  the preview and fused at save time (default: *"Valid copy only on
  `<date>`"*), with editable text. In the editor it is a prominent
  large toggle button (primary with a check when active) sitting above
  the OCR actions, so enabling it never pushes them out of view.
- **OCR actions in the editor**: **Copy text (OCR)** copies the current
  page's recognized text, **Extract OCR data** opens the structured-field
  sheet (see *OCR data extraction* below), and **Retake capture** discards
  the current page (behind the unsaved-changes guard) and reopens the
  camera, preserving any already-captured pending pages.
- **Unsaved-changes guard**: **Finito** (always visible, immediately after
  import) and Back (arrow or system button) ask *"Save changes?"* whenever
  there are unsaved changes — or, for a brand-new import, until the first
  successful save. The dialog offers three actions: **Cancel exit**
  (stay in the editor), **Discard**, and **Save** (saves, then exits).
  The requested destination is remembered across the save, and exit
  behaviour depends on how the editor was entered: Back returns to the
  previous screen (camera with preserved state, viewer, or detail
  grid), while **Finito** keeps its Home behaviour for new documents
  only. **Add another page** reaches the camera immediately after
  processing, without waiting for a confirmation snackbar.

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
- Selecting a locked workspace re-gates it whenever the unlock has
  expired (e.g. after leaving the app), falling back to **All** until
  biometrics/PIN succeeds again.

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
- **OCR quick fields**: a horizontal strip of field chips above the
  action bar shows the structured data extracted from the page's OCR
  text (amounts, IBAN, tax codes, dates, …; see *OCR data extraction*).
  Tapping a chip copies its value; the sparkle / "view all" chip opens
  the full grouped sheet with per-field copy buttons and the raw OCR
  text with extracted values highlighted. The strip appears only when
  fields are found. The OCR action copies the indexed text, or runs
  OCR on-demand on the current page when it is not indexed yet.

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
- **Automatic tags** from a keyword table, localised in the six app
  languages (pay slip, invoice, contract, licence, passport, receipt,
  bill, warranty, travel, …), applied only when the document has no
  user-chosen tags.

### OCR data extraction

Structured data is extracted from OCR text on-device by the pure,
dependency-free `ocr/extractor` module (`OcrFieldExtractor`), and
surfaced both in the **viewer** (quick-field strip + full sheet) and in
the **crop editor** ("Extract OCR data", which runs OCR on the current
page first). One shared component (`OcrExtractedFields`) renders the
grouped, near-full-height sheet with per-field copy buttons and a raw
OCR dialog that highlights extracted values in light yellow.

- **27 field types**: universal (amount, date, IBAN, BIC, e-mail,
  phone, invoice number) plus national identifiers for Italy
  (fiscal code, VAT, health card), France (NIR, SIREN, SIRET, SPI),
  Spain (DNI, NIE, NIF/CIF, NUSS), Portugal (NIF, NISS, citizen card),
  the UK (NINO, UTR) and the US (SSN, EIN), and Germany (Steuer-ID,
  RV number).
- **Checksum validation** wherever a standard exists: IBAN MOD-97,
  Luhn (SIREN/SIRET, credit cards), Italian VAT modified Luhn, French
  NIR (`97 - n % 97`), Spanish DNI/NIE (mod 23) and CIF, Spanish NUSS
  (mod 97), Portuguese NIF (mod 11) and NISS (fixed weights), German
  Steuer-ID (ISO 7064 MOD 11,10), UK NINO and US SSN patterns.
- **Italian fiscal code tolerance**: codes are found as Tesseract
  actually reads them — spaced/hyphenated, lowercase, with omocodia
  letter substitutions and common OCR confusions (O/0, I/1, S/5,
  G/6) — and accepted on a two-tier rule: checksum-valid, or
  structurally valid when the full *codice fiscale* label precedes it.
  A bare `CF` abbreviation is not enough, so wrong-check-digit codes
  are still rejected.
- **Guardrails**: purely numeric types require a nearby keyword
  (suppressing false positives), dates must be real calendar dates,
  percentages are excluded from amounts, and results are
  de-duplicated and ordered by priority (amount → IBAN → identifiers →
  date → invoice → contacts). Amounts on a "total" line are flagged as
  likely totals.
- **Privacy-friendly display**: sensitive identifiers (SSN, NIR, …)
  are masked in the UI (`•••` + last digits) while the copied value is
  the full normalised one; each field carries a confidence score and
  source offsets into the original OCR text, used for highlighting.

### QR and barcodes

- Live scanning with CameraX `ImageAnalysis` + ZXing Core
  (QR, EAN, Code 128, Data Matrix, PDF417, Aztec, …), plus detection
  from a gallery image. URLs, `mailto:` and `tel:` values open the
  appropriate app; everything else is copied to the clipboard.
- **Flashlight (torch)** toggle in the live scanner, shown only when
  the camera has a flash unit and highlighted while on; it is switched
  off automatically when leaving the screen.

### Folder import

- Pick a folder with the system document-tree picker (no
  `MANAGE_EXTERNAL_STORAGE`). The root and first-level subfolders are
  scanned for PDFs and JPEG/PNG images; duplicates are skipped.
  PDFs are rendered to page images, images are grouped by common
  prefix into multipage documents, compressed and given a PDF, with a
  progress dialog and a summary ("Imported N documents, M skipped").

### Workspaces

- A dedicated Room table (`WorkspaceEntity`, Room v6, non-destructive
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
  opened. Unlocks last only while the app is in the foreground — going
  to background re-locks every locked workspace, and the Home
  selection re-gates itself on return. The whole app can also be
  locked on start and after 30 s in background.

### Settings

- Language selector: System (default), Italiano, English, Français,
  Español, Português, Deutsch — applied live.
- Default PDF quality slider with per-page size estimate.
- Storage overview: base path (`filesDir/workspaces/`), per-workspace
  paths, counts and sizes.
- Signature management and folder import.
- **Lock management**: app lock and per-workspace lock toggles with
  high-contrast, bordered rows (lock / lock-open icon). Enabling a
  lock takes effect immediately; **disabling** one first requires
  biometric/PIN authentication — cancelling the prompt keeps the
  lock on. Refreshing Settings preserves the scroll position.

## Workflows

- **Scan a new document**: Scan → take pages with the camera (manual
  shutter or auto-capture when enabled) → crop / perspective-correct
  and enhance each page in the editor → **Add another page** to keep
  scanning (camera reopens immediately, guide and toggles preserved)
  → **Finito** / Save → save dialog (smart OCR file name, quality,
  workspace, tags, optional password) → document appears in Home and
  is indexed by OCR in the background.
- **Fix a page before saving**: in the editor, use Ritaglio /
  Prospettiva, sheet detection, filters, watermark, OCR copy /
  extraction, or **Retake capture** to re-shoot the page; pending
  pages already captured are kept.
- **Add a page to a saved document**: long-press / ⋮ on the card →
  Add page → camera → editor → Save appends the page in place, with
  no save dialog.
- **Re-edit a saved page**: Viewer → Edit page → crop / filters /
  adjustments on the flattened page → Save updates the page in place;
  Back returns to the viewer.
- **Sign and annotate**: Viewer → Add signature / Add text → drag,
  pinch-resize and rotate → Confirm → **Finish** flattens the overlays
  into the page images (re-signing later sessions keeps earlier ones).
- **Multi-page document surgery**: Detail grid → drag pages to
  reorder, rotate a single page, rotate all, or aggregate 2/4 pages
  per sheet; use Undo to roll back, Finish to commit.
- **Identity documents**: ID documents → choose type → Front, then
  Back → Generate sheet composes both sides onto one A4 sheet at
  1:1 scale.
- **Import existing material**: Gallery (single photos into the
  editor) or Settings → Import from folder (PDFs and image groups,
  deduplicated) — both end up as searchable, PDF-backed documents.
- **Move the whole archive**: Settings → encrypted `.folio` backup
  (export / restore with a user password, never stored). See
  *Privacy and storage*.
- **Lock down sensitive workspaces**: Settings → lock a workspace
  (or the whole app); it requires fingerprint/PIN on every
  foreground return, and turning a lock off requires authentication.

## Privacy and storage

- **Everything stays on the device.** OCR runs on-device with Tesseract
  and barcode detection with ZXing Core; there is no account, analytics,
  or network upload.
- Saved images and PDFs live only in app-internal `filesDir`
  (`workspaces/<folder>/<documentId>/`); `cacheDir` holds only unsaved
  session temporary files. Paths are stored relative to `filesDir`.
- Room database `docuflow.db` (version 6) with explicit,
  non-destructive migrations only — no `fallbackToDestructiveMigration`.
  `android:allowBackup="false"`, so scans — including identity
  documents — never end up in the phone's cloud backup.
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
| Biometrics | AndroidX Biometric 1.4.0 (BiometricPrompt, fingerprint / device PIN) |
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
| Biometric | `androidx.biometric:biometric:1.4.0` | App / workspace lock (fingerprint or device PIN) |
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
| JUnit 4 | `junit:junit:4.13.2` | Unit tests (226 tests) |
| Kotlinx Coroutines Test | `org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0` | Unit tests |
| AndroidX Test JUnit / Espresso | `androidx.test.ext:junit:1.3.0`, `androidx.test.espresso:espresso-core:3.7.0` | Instrumented tests (16 tests) |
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
./gradlew testDebugUnitTest      # JVM unit tests (226 tests)
./gradlew connectedDebugAndroidTest   # on-device tests (OCR / barcode)
```

## Release

The release build is unsigned by Gradle; sign a copy externally with
`apksigner` (Android SDK build-tools), e.g. with the dedicated release
keystore:

```bash
./gradlew assembleRelease
APKSIGNER=$(find ~/Android/Sdk/build-tools -name apksigner | sort -V | tail -n 1)
"$APKSIGNER" sign --ks ~/.android-keystores/folio-release.jks \
  --ks-pass pass:<store-password> --key-pass pass:<key-password> \
  --out Folio-v1.1.1-release-signed.apk \
  app/build/outputs/apk/release/app-release-unsigned.apk
"$APKSIGNER" verify --print-certs Folio-v1.1.1-release-signed.apk
```

Then tag the release commit and publish it on GitHub with the signed
APK attached:

```bash
git tag -a v1.1.1 -m "Folio v1.1.1 — OCR data extraction, hardened locks, scan→editor workflow"
git push origin main --follow-tags
gh release create v1.1.1 Folio-v1.1.1-release-signed.apk --title "v1.1.1" --notes-file RELEASE_NOTES_v1.1.1.md
```

## Project structure

```text
app/src/main/java/io/github/gentuser/folio/
├── FolioApplication.kt     App entry point (OCR init, workspaces)
├── MainActivity.kt         Single-activity Compose host
├── data/
│   ├── local/        Room entities, DAOs, AppDatabase (migrations v1–v6)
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
│   ├── SmartFileName       OCR-suggested PDF file names
│   ├── AutoTags            automatic (localised) tags from OCR text
│   ├── AutoCaptureDetector sheet stability detection for auto-capture
│   ├── AppLock             app / workspace lock preferences and session state
│   ├── BarcodeManager      ZXing barcode detection (live frames + gallery images)
│   ├── SignatureProcessor  transparent signature PNG
│   ├── OverlayRenderer     flattening signature/text into pages
│   ├── WatermarkRenderer   diagonal watermark
│   ├── BackupManager       encrypted .folio export / restore + BackupCrypto, Json
│   └── ImportManager       Folder import (PDFs and images)
├── ocr/extractor/      OcrFieldExtractor (27 field types), FieldValidators
│                       (IBAN MOD-97, Luhn, national checksums),
│                       ExtractedField / ExtractedFieldType
└── ui/
    ├── navigation/   FolioNavHost (routes)
    ├── screens/      Home, Camera, CropAndEnhance, DocumentDetail,
    │                 DocumentViewer, Settings, BarcodeScan (+ ViewModels,
    │                 ScanSessionViewModel for pending pages)
    ├── components/   DocumentThumbnail, PdfQualitySlider, WorkspaceDialogs,
    │                 UnsavedChangesDialog, LocalizedLabels,
    │                 OcrExtractedFields (shared viewer/editor sheet),
    │                 BiometricUnlock
    └── theme/        Material 3 theme (Color, Theme, Type)
```

The launcher icon is Folio-branded (anthracite background, white sheet
with indigo folded corner), with adaptive, monochrome and legacy
`mipmap` variants.

## Localization

- Fully localized in **six languages**: English (fallback), Italian,
  French, Spanish, Portuguese and German — **398 string keys and 8
  plurals, identical across all locales**. All user-visible text goes
  through string resources (including automatic tags, the default
  watermark text and share chooser titles); no hardcoded user-visible
  strings remain.

## License

Folio is licensed under the GNU General Public License v3.0 — see
[LICENSE](LICENSE). Third-party libraries are used under their own
licenses (Apache-2.0 for Tesseract4Android and the AndroidX/Compose
stack, BSD-3-Clause for ZXing Core).
