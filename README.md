# Folio

Folio is an offline-first document scanner for Android. It captures paper
documents with the camera, straightens and enhances them, organizes them in
workspaces, and exports searchable, password-protected PDFs — all on-device,
with no account and no cloud.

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
- **Gallery import** of photos into the crop editor.

### Crop and enhance

- **Perspective warp** with four corner handles plus edge handles:
  vertical edges move only in `x`, horizontal edges only in `y`, corners
  only move the dragged vertex; coordinates are clamped to `[0, 1]` with
  a minimum 15% separation from the opposite side. The preview updates
  only on drag end; during the drag only the overlay moves.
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
- **Watermark**: optional diagonal semi-transparent text fused at save
  time (default: *"Valid copy only on `<date>`"*), editable text, never a
  live overlay.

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
  exported.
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
  files, dimensions). **Finish** commits the changes, discarding the
  snapshot, and exits.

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
  `folio-YYYY-MM-DD.pdf`), quality, destination (app archive or a
  user-chosen folder via SAF `CreateDocument`), workspace chips plus
  "New workspace", multi-select tags, and optional password.
- **Invisible OCR text layer**: recognized text is embedded as
  non-printing text aligned with the embedded JPEG, making the PDF
  searchable while visually identical.

### OCR and search

- **100% on-device OCR** (ML Kit Text Recognition). Pages are indexed in
  the background after saving; Home search matches the recognized text.
- **Automatic tags** from an IT/EN keyword table (pay slip, invoice,
  contract, licence, passport, receipt, bill, warranty, travel, …),
  applied only when the document has no user-chosen tags.

### QR and barcodes

- Live scanning with CameraX `ImageAnalysis` + ML Kit Barcode Scanning
  (QR, EAN, Code 128, Data Matrix, PDF417, Aztec, …), plus detection
  from a gallery image. URLs, `mailto:` and `tel:` values open the
  appropriate app; everything else is copied to the clipboard.

### Import from CamScanner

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

### Settings

- Language selector: System (default), Italiano, English, Français,
  Español, Português, Deutsch — applied live.
- Default PDF quality slider with per-page size estimate.
- Storage overview: base path (`filesDir/workspaces/`), per-workspace
  paths, counts and sizes.
- Signature management and CamScanner import.

### Localization

- Fully localized in **six languages**: English (fallback), Italian,
  French, Spanish, Portuguese and German — 304 string keys, identical
  across all locales, with proper plurals.

## Privacy and storage

- **Everything stays on the device.** OCR and barcode detection run
  on-device with ML Kit; there is no account, analytics, or network
  upload.
- Saved images and PDFs live only in app-internal `filesDir`
  (`workspaces/<folder>/<documentId>/`); `cacheDir` holds only unsaved
  session temporary files. Paths are stored relative to `filesDir`.
- Room database `docuflow.db` (version 5) with explicit,
  non-destructive migrations only — no `fallbackToDestructiveMigration`.
  `android:allowBackup="true"`.

## Tech stack

| Area | Technology |
| --- | --- |
| Language / UI | Kotlin 2.2.10, Jetpack Compose (Material 3) |
| Camera | CameraX 1.4.1, ExifInterface |
| On-device ML | ML Kit Text Recognition 16.0.1, Barcode Scanning 17.3.0 |
| Persistence | Room 2.7.0 (KSP), Navigation Compose 2.8.5 |
| Concurrency | Kotlin Coroutines 1.9.0 |
| PDF | Hand-written raw PDF writer (JPEG XObjects, RC4-128 encryption, OCR text layer) |
| Build | Android Gradle Plugin 9.5.3, Compose BOM 2026.02.01 |

## Requirements

- Android **API 28+** (minSdk 28; compile/target SDK 37).
- A recent stable release of Android Studio (AGP 9.5.3), JDK 11+.
- A first build downloads the ML Kit dependencies from Google's Maven
  repository, so an internet connection is needed once; afterwards the
  app runs fully offline.

## Build and test

```bash
./gradlew assembleDebug          # debug APK
./gradlew installDebug           # build and install on a connected device
./gradlew testDebugUnitTest      # JVM unit tests (144 tests)
```

## Project structure

```text
app/src/main/java/io/github/gentuser/folio/
├── data/
│   ├── local/        Room entities, DAO, AppDatabase (migrations)
│   ├── model/        PageFilter, PageFormat, PdfQuality, IdDocumentType, ScanGeometry, Overlays
│   └── repository/   DocumentRepository (storage, stats, workspace/document operations)
├── domain/
│   ├── ImageProcessor      perspective warp, sheet/card detection, filters, EXIF
│   ├── DocumentComposer    A4 composition (front/back, 2-up / 4-up)
│   ├── PdfExporter         raw JPEG-XObject PDF writer, merge, share
│   ├── PdfEncryption       RC4-128 / R=3 Standard Security Handler
│   ├── PdfTextLayer        invisible OCR text layer (WinAnsi)
│   ├── OcrManager / OcrIndexer / AutoTags
│   ├── BarcodeManager      ML Kit barcode detection
│   ├── SignatureProcessor  transparent signature PNG
│   ├── OverlayRenderer     flattening signature/text into pages
│   ├── WatermarkRenderer   diagonal watermark
│   └── ImportManager       CamScanner folder import
└── ui/
    ├── navigation/   FolioNavHost (routes)
    ├── screens/      Home, Camera, CropAndEnhance, DocumentDetail,
    │                 DocumentViewer, Settings, BarcodeScan
    ├── components/   DocumentThumbnail, PdfQualitySlider, WorkspaceDialogs
    └── theme/        Material 3 theme
```

The launcher icon is Folio-branded (anthracite background, white sheet
with indigo folded corner), with adaptive, monochrome and legacy
`mipmap` variants.
