package io.github.gentuser.folio.ui.navigation

import android.net.Uri
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import io.github.gentuser.folio.data.repository.DocumentRepository
import io.github.gentuser.folio.ui.screens.CameraScreen
import io.github.gentuser.folio.ui.screens.CameraViewModel
import io.github.gentuser.folio.ui.screens.CropAndEnhanceScreen
import io.github.gentuser.folio.ui.screens.CropEnhanceViewModel
import io.github.gentuser.folio.ui.screens.DocumentDetailScreen
import io.github.gentuser.folio.ui.screens.DocumentDetailViewModel
import io.github.gentuser.folio.ui.screens.DocumentViewerScreen
import io.github.gentuser.folio.ui.screens.HomeScreen
import io.github.gentuser.folio.ui.screens.HomeViewModel
import io.github.gentuser.folio.ui.screens.ScanSessionViewModel
import io.github.gentuser.folio.ui.screens.SettingsScreen
import io.github.gentuser.folio.ui.screens.SettingsViewModel
import java.io.File

object Routes {
    const val HOME = "home"
    const val CAMERA = "camera?documentId={documentId}&isAddingPage={isAddingPage}&signature={signature}"
    const val CAMERA_NO_DOCUMENT = "camera"

    /** Cattura firma (cornice 3:1): il file va in ScanSessionViewModel. */
    fun cameraSignature() = "camera?documentId=-1&signature=true"
    const val CROP = "crop/{filePath}?documentId={documentId}&pageId={pageId}&signature={signature}"
    const val DETAIL = "detail/{documentId}"
    const val VIEWER = "viewer/{documentId}"
    const val SETTINGS = "settings"
    const val BARCODE_SCAN = "barcode-scan"

    fun camera(documentId: Long?, isAddingPage: Boolean = false) = when {
        // "+ Pagina" dal crop: anche senza documento si passa per CAMERA
        // (con flag) cosi' la fotocamera sa di tornare al crop.
        isAddingPage -> "camera?documentId=${documentId ?: -1L}&isAddingPage=true"
        documentId != null -> "camera?documentId=$documentId"
        else -> CAMERA_NO_DOCUMENT
    }

    fun crop(
        file: File,
        documentId: Long,
        pageId: Long = -1L,
        isSignatureMode: Boolean = false,
        fromCamera: Boolean = false
    ) =
        "crop/${Uri.encode(file.absolutePath)}?documentId=$documentId&pageId=$pageId" +
            if (isSignatureMode) "&signature=true" else "" +
            if (fromCamera) "&fromCamera=true" else ""

    fun detail(documentId: Long) = "detail/$documentId"

    fun viewer(documentId: Long) = "viewer/$documentId"
}

@Composable
fun FolioNavHost(
    navController: NavHostController,
    repository: DocumentRepository
) {
    val context = LocalContext.current
    val application = context.applicationContext as android.app.Application
    // Sessione multi-pagina condivisa tra Camera e Crop: istanziata nel
    // container del NavHost (owner = Activity), quindi sopravvive ai
    // popBackStack tra le destinazioni e non dipende dall'entry HOME,
    // che alla prima composizione non e' ancora nello stack.
    val scanSessionViewModel: ScanSessionViewModel = viewModel(
        factory = ScanSessionViewModel.Factory
    )

    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            val vm: HomeViewModel = viewModel(
                factory = HomeViewModel.factory(repository, application)
            )
            HomeScreen(
                onNewScan = { navController.navigate(Routes.camera(null)) },
                onIdCardScan = {
                    scanSessionViewModel.setIdCardType(
                        io.github.gentuser.folio.data.model.IdDocumentType.CIE_PATENTE_TESSERA
                    )
                    navController.navigate(Routes.camera(null))
                },
                onImport = { file ->
                    navController.navigate(Routes.crop(file, documentId = -1L))
                },
                // Click sulla card: Viewer sola lettura. "Modifica" (menu ⋮)
                // apre l'editor/dettaglio multipagina.
                onDocumentClick = { id -> navController.navigate(Routes.viewer(id)) },
                onDocumentEdit = { id -> navController.navigate(Routes.detail(id)) },
                viewModel = vm,
                onSettings = { navController.navigate(Routes.SETTINGS) },
                onBarcodeScan = { navController.navigate(Routes.BARCODE_SCAN) }
            )
        }

        composable(Routes.BARCODE_SCAN) {
            io.github.gentuser.folio.ui.screens.BarcodeScanScreen(
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.SETTINGS) {
            val vm: SettingsViewModel = viewModel(
                factory = SettingsViewModel.factory(repository, application)
            )
            SettingsScreen(
                onBack = { navController.popBackStack() },
                viewModel = vm,
                scanSessionViewModel = scanSessionViewModel,
                onScanSignature = { navController.navigate(Routes.cameraSignature()) },
                onImportSignature = { file ->
                    navController.navigate(Routes.crop(file, -1L, isSignatureMode = true))
                }
            )
        }

        composable(Routes.CAMERA_NO_DOCUMENT) {
            val vm: CameraViewModel = viewModel(factory = CameraViewModel.Factory)
            CameraScreen(
                documentId = null,
                onCapture = { file, docId ->
                    navController.navigate(Routes.crop(file, docId ?: -1L, fromCamera = true))
                },
                onNext = { navController.popBackStack() },
                onBack = { navController.popBackStack() },
                repository = repository,
                viewModel = vm,
                scanSessionViewModel = scanSessionViewModel
            )
        }

        composable(
            route = Routes.CAMERA,
            arguments = listOf(
                androidx.navigation.navArgument("documentId") {
                    type = androidx.navigation.NavType.LongType
                    defaultValue = -1L
                },
                androidx.navigation.navArgument("isAddingPage") {
                    type = androidx.navigation.NavType.BoolType
                    defaultValue = false
                },
                androidx.navigation.navArgument("signature") {
                    type = androidx.navigation.NavType.BoolType
                    defaultValue = false
                }
            )
        ) { entry ->
            val raw = entry.arguments?.getLong("documentId") ?: -1L
            val docId = raw.takeIf { it != -1L }
            val isAddingPage = entry.arguments?.getBoolean("isAddingPage") ?: false
            val isSignatureCapture = entry.arguments?.getBoolean("signature") ?: false
            val vm: CameraViewModel = viewModel(factory = CameraViewModel.Factory)
            CameraScreen(
                documentId = docId,
                isAddingPage = isAddingPage,
                isSignatureCapture = isSignatureCapture,
                onCapture = { file, id ->
                    if (isSignatureCapture) {
                        // Edit firma: ritaglio sulla cornice 3:1 + filtro,
                        // poi PNG trasparente. CameraScreen ha registrato
                        // il NormalizedRect della cornice in sessione.
                        navController.navigate(
                            Routes.crop(file, id ?: -1L, isSignatureMode = true)
                        )
                    } else {
                        navController.navigate(Routes.crop(file, id ?: -1L, fromCamera = true))
                    }
                },
                onNext = { id ->
                    if (id != null) navController.navigate(Routes.detail(id)) {
                        popUpTo(Routes.HOME) { saveState = false }
                    } else {
                        navController.popBackStack()
                    }
                },
                onBack = { navController.popBackStack() },
                repository = repository,
                viewModel = vm,
                scanSessionViewModel = scanSessionViewModel
            )
        }

        composable(
            route = Routes.CROP,
            arguments = listOf(
                androidx.navigation.navArgument("filePath") { type = androidx.navigation.NavType.StringType },
                androidx.navigation.navArgument("documentId") { type = androidx.navigation.NavType.LongType; defaultValue = -1L },
                androidx.navigation.navArgument("pageId") { type = androidx.navigation.NavType.LongType; defaultValue = -1L },
                androidx.navigation.navArgument("signature") {
                    type = androidx.navigation.NavType.BoolType
                    defaultValue = false
                },
                androidx.navigation.navArgument("fromCamera") {
                    type = androidx.navigation.NavType.BoolType
                    defaultValue = false
                }
            )
        ) { entry ->
            val filePath = Uri.decode(entry.arguments?.getString("filePath") ?: "")
            val documentId = entry.arguments?.getLong("documentId") ?: -1L
            val pageId = entry.arguments?.getLong("pageId") ?: -1L
            val isSignatureMode = entry.arguments?.getBoolean("signature") ?: false
            val fromCamera = entry.arguments?.getBoolean("fromCamera") ?: false
            val vm: CropEnhanceViewModel = viewModel(
                factory = CropEnhanceViewModel.factory(
                    repository = repository,
                    application = application,
                    sourceFile = File(filePath),
                    documentId = documentId,
                    pageId = pageId,
                    scanSession = scanSessionViewModel,
                    isSignatureMode = isSignatureMode
                )
            )
            CropAndEnhanceScreen(
                documentId = documentId,
                pageId = pageId,
                isSignatureMode = isSignatureMode,
                // Firma: Annulla/Salva escono direttamente da
                // Impostazioni (salta anche la fotocamera).
                onSignatureDone = {
                    navController.popBackStack(Routes.SETTINGS, inclusive = false)
                },
                onBack = { navController.popBackStack() },
                onRetake = {
                    // Da fotocamera (o modifica pagina / aggiunta pagina):
                    // la schermata precedente e' gia' nello stack, pop
                    // preserva lo stato della fotocamera. Da galleria non
                    // c'e' fotocamera sotto: scarta il crop e aprila.
                    if (fromCamera || documentId != -1L || pageId != -1L) {
                        navController.popBackStack()
                    } else {
                        navController.popBackStack()
                        navController.navigate(Routes.camera(null))
                    }
                },
                onSaveAndAddAnother = { id ->
                    // documentId == -1 => scansione nuova: camera senza documento,
                    // le pagine in pendingPages sopravvivono grazie all'owner condiviso.
                    // isAddingPage=true: Fine/Indietro tornano a QUESTO crop.
                    navController.navigate(
                        Routes.camera(id.takeIf { it != -1L }, isAddingPage = true)
                    )
                },
                viewModel = vm,
                scanSessionViewModel = scanSessionViewModel,
                // Solo "Finito" esplicito (o Indietro dopo il salvataggio):
                // Salva/Esporta non navigano piu' in automatico.
                onFinished = {
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.HOME) { inclusive = false }
                    }
                }
            )
        }

        composable(
            route = Routes.VIEWER,
            arguments = listOf(
                androidx.navigation.navArgument("documentId") { type = androidx.navigation.NavType.LongType }
            )
        ) { entry ->
            val documentId = entry.arguments?.getLong("documentId") ?: return@composable
            val vm: DocumentDetailViewModel = viewModel(
                factory = DocumentDetailViewModel.factory(repository, application, documentId)
            )
            DocumentViewerScreen(
                documentId = documentId,
                onBack = { navController.popBackStack() },
                onEdit = { id -> navController.navigate(Routes.detail(id)) },
                // "Modifica pagina": editor sulla pagina GIA' appiattita
                // (processedPath: firma/testo gia' fusi), ritaglio a tutto
                // foglio; pageId esistente -> save() aggiorna la pagina.
                onEditPage = { page ->
                    navController.navigate(
                        Routes.crop(repository.resolveStoredPath(page.processedPath), documentId, page.id)
                    )
                },
                repository = repository,
                viewModel = vm,
                onFinished = {
                    navController.navigate(Routes.HOME) {
                        popUpTo(Routes.HOME) { inclusive = false }
                    }
                }
            )
        }

        composable(
            route = Routes.DETAIL,
            arguments = listOf(
                androidx.navigation.navArgument("documentId") { type = androidx.navigation.NavType.LongType }
            )
        ) { entry ->
            val documentId = entry.arguments?.getLong("documentId") ?: return@composable
            val vm: DocumentDetailViewModel = viewModel(
                factory = DocumentDetailViewModel.factory(repository, application, documentId)
            )
            DocumentDetailScreen(
                documentId = documentId,
                onBack = { navController.popBackStack() },
                onAddPage = { id -> navController.navigate(Routes.camera(id)) },
                viewModel = vm
            )
        }
    }
}
