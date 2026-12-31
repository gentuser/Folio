package io.github.gentuser.folio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.gentuser.folio.R
import io.github.gentuser.folio.data.model.IdDocumentType
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat
import io.github.gentuser.folio.ocr.extractor.ExtractedFieldType

/**
 * Risorsa plurale localizzata, via [android.content.res.Resources.getQuantityString]
 * esplicita.
 *
 * NON usare `stringResource(R.plurals.*, quantity)`: con un solo
 * argomento numerico la chiamata risolve sull'overload `@StringRes`
 * + vararg e `Resources.getString` su un ID plurals lancia
 * `Resources$NotFoundException` all'avvio (crash riprodotto su
 * dispositivo). Qui [quantity] seleziona la forma singolare/plurale
 * e va ripetuta tra gli [formatArgs] quando il testo contiene `%1$d`.
 */
@Composable
fun pluralStringResource(@androidx.annotation.PluralsRes id: Int, quantity: Int, vararg formatArgs: Any?): String {
    val resources = LocalContext.current.resources
    return remember(id, quantity, *formatArgs) {
        resources.getQuantityString(id, quantity, *formatArgs)
    }
}

/** Etichetta localizzata del tipo di campo estratto dall'OCR. */
fun ExtractedFieldType.labelRes(): Int = when (this) {
    ExtractedFieldType.AMOUNT -> R.string.ocr_extracted_amount
    ExtractedFieldType.DATE -> R.string.ocr_extracted_date
    ExtractedFieldType.IBAN -> R.string.ocr_extracted_iban
    ExtractedFieldType.BIC -> R.string.ocr_extracted_bic
    ExtractedFieldType.EMAIL -> R.string.ocr_extracted_email
    ExtractedFieldType.PHONE -> R.string.ocr_extracted_phone
    ExtractedFieldType.INVOICE_NUMBER -> R.string.ocr_extracted_invoice_number
    ExtractedFieldType.IT_TAX_CODE -> R.string.ocr_extracted_it_tax_code
    ExtractedFieldType.IT_VAT -> R.string.ocr_extracted_it_vat
    ExtractedFieldType.IT_HEALTH_CARD -> R.string.ocr_extracted_it_health_card
    ExtractedFieldType.FR_NIR -> R.string.ocr_extracted_fr_nir
    ExtractedFieldType.FR_SIREN -> R.string.ocr_extracted_fr_siren
    ExtractedFieldType.FR_SIRET -> R.string.ocr_extracted_fr_siret
    ExtractedFieldType.FR_SPI -> R.string.ocr_extracted_fr_spi
    ExtractedFieldType.ES_DNI -> R.string.ocr_extracted_es_dni
    ExtractedFieldType.ES_NIE -> R.string.ocr_extracted_es_nie
    ExtractedFieldType.ES_NIF_CIF -> R.string.ocr_extracted_es_nif_cif
    ExtractedFieldType.ES_NUSS -> R.string.ocr_extracted_es_nuss
    ExtractedFieldType.PT_NIF -> R.string.ocr_extracted_pt_nif
    ExtractedFieldType.PT_NISS -> R.string.ocr_extracted_pt_niss
    ExtractedFieldType.PT_CC -> R.string.ocr_extracted_pt_cc
    ExtractedFieldType.UK_NINO -> R.string.ocr_extracted_uk_nino
    ExtractedFieldType.UK_UTR -> R.string.ocr_extracted_uk_utr
    ExtractedFieldType.US_SSN -> R.string.ocr_extracted_us_ssn
    ExtractedFieldType.US_EIN -> R.string.ocr_extracted_us_ein
    ExtractedFieldType.DE_STEUER_ID -> R.string.ocr_extracted_de_steuer_id
    ExtractedFieldType.DE_RV_NUMBER -> R.string.ocr_extracted_de_rv_number
}

/** Etichetta localizzata del filtro (fallback italiano in [PageFilter.label]). */
fun PageFilter.labelRes(): Int = when (this) {
    PageFilter.ORIGINAL -> R.string.filter_original
    PageFilter.MAGIC -> R.string.filter_magic
    PageFilter.BLACK_AND_WHITE -> R.string.filter_bw
    PageFilter.GRAYSCALE -> R.string.filter_grayscale
    PageFilter.SHARPEN -> R.string.filter_sharpen
}

/** Etichetta localizzata del formato (fallback italiano in [PageFormat.label]). */
fun PageFormat.labelRes(): Int = when (this) {
    PageFormat.AUTO -> R.string.format_auto
    PageFormat.A4_PORTRAIT -> R.string.format_a4_portrait
    PageFormat.A4_LANDSCAPE -> R.string.format_a4_landscape
    PageFormat.LETTER -> R.string.format_letter
    PageFormat.FREE -> R.string.format_free
    PageFormat.RECEIPT -> R.string.format_receipt
}

fun IdDocumentType.labelRes(): Int = when (this) {
    IdDocumentType.CIE_PATENTE_TESSERA -> R.string.id_cie_patente
    IdDocumentType.CI_CARTACEA -> R.string.id_cie_cartacea
    IdDocumentType.PASSPORT -> R.string.id_passport
    IdDocumentType.LIBRETTO_GENERICO -> R.string.id_libretto
    IdDocumentType.GENERALE -> R.string.id_general
}

fun IdDocumentType.dimensionsRes(): Int = when (this) {
    IdDocumentType.CIE_PATENTE_TESSERA -> R.string.id_dimensions_id1
    IdDocumentType.CI_CARTACEA -> R.string.id_dimensions_ci
    IdDocumentType.PASSPORT -> R.string.id_dimensions_passport
    IdDocumentType.LIBRETTO_GENERICO -> R.string.id_dimensions_libretto
    IdDocumentType.GENERALE -> R.string.id_general
}

/** Etichetta del primo lato (FRONTE/ESTERNO/...) localizzata. */
fun IdDocumentType.firstLabelRes(): Int = when (this) {
    IdDocumentType.CI_CARTACEA -> R.string.id_outside
    IdDocumentType.PASSPORT -> R.string.id_photo_page
    else -> R.string.id_front
}

/** Etichetta del secondo lato; null per tipi a singolo scatto. */
fun IdDocumentType.secondLabelRes(): Int? = when (this) {
    IdDocumentType.CI_CARTACEA -> R.string.id_inside
    IdDocumentType.PASSPORT -> null
    IdDocumentType.GENERALE -> null
    else -> R.string.id_back
}

/**
 * Risorsa localizzata per i nomi canonici delle aree predefinite.
 * I nomi sono conservati in Room come stringhe italiane ("Generale",
 * "Ricevute", ...) per non invalidare i riferimenti esistenti: solo
 * la visualizzazione va tradotta. Null per aree create dall'utente.
 */
fun workspaceDisplayRes(name: String): Int? = when (name.lowercase()) {
    "generale" -> R.string.workspace_general
    "ricevute" -> R.string.workspace_receipts
    "contratti" -> R.string.workspace_contracts
    "note" -> R.string.workspace_notes
    else -> null
}

/** Nome mostrato per un'area: predefinite localizzate, altre invariati. */
@Composable
fun workspaceDisplayName(name: String): String =
    workspaceDisplayRes(name)?.let { stringResource(it) } ?: name

/** Tag suggeriti nel dialog di salvataggio, localizzati. */
val suggestedTagRes: List<Int> = listOf(
    R.string.tag_tax,
    R.string.tag_warranty,
    R.string.tag_work,
    R.string.tag_personal
)
