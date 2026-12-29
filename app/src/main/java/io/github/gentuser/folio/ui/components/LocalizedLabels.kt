package io.github.gentuser.folio.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.gentuser.folio.R
import io.github.gentuser.folio.data.model.IdDocumentType
import io.github.gentuser.folio.data.model.PageFilter
import io.github.gentuser.folio.data.model.PageFormat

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
