package ir.zamansaz.pro.ui.screens

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ir.zamansaz.pro.office.*
import ir.zamansaz.pro.ui.theme.AmberWarm
import ir.zamansaz.pro.ui.theme.EmeraldOk
import ir.zamansaz.pro.ui.theme.RoseAlert
import ir.zamansaz.pro.ui.theme.TealDeep
import ir.zamansaz.pro.ui.theme.TealNeon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZurvanOfficeFullScreen(
    officeVm: OfficeViewModel,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val recentDocs by officeVm.recentDocs.collectAsState()
    val activeDoc by officeVm.activeDoc.collectAsState()
    val isLoading by officeVm.isLoading.collectAsState()
    val toastMsg by officeVm.toastMsg.collectAsState()
    val pdfStrokes by officeVm.pdfStrokes.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    var pendingMergeInputUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var pendingSplitRange by remember { mutableStateOf<Pair<String, Int>?>(null) }

    BackHandler {
        if (activeDoc != null) officeVm.closeDocument() else onClose()
    }

    LaunchedEffect(toastMsg) {
        toastMsg?.let {
            snackbarHostState.showSnackbar(it, duration = SnackbarDuration.Short)
            officeVm.clearToast()
        }
    }

    val openDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) officeVm.openUri(uri) }

    val mergePickLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.size >= 2) {
            pendingMergeInputUris = uris
        }
    }

    val mergeSaveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { dest ->
        if (dest != null && pendingMergeInputUris.size >= 2) {
            officeVm.mergePdfsToUri(pendingMergeInputUris, dest)
        }
        pendingMergeInputUris = emptyList()
    }

    LaunchedEffect(pendingMergeInputUris) {
        if (pendingMergeInputUris.size >= 2) {
            mergeSaveLauncher.launch("zurvan_merged.pdf")
        }
    }

    val saveSplitPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { dest ->
        val spec = pendingSplitRange
        if (dest != null && spec != null) {
            officeVm.exportSplitPdfToUri(spec.first, spec.second, dest)
        }
        pendingSplitRange = null
    }

    val saveDocxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(OfficeFileType.WORD.mimeType)
    ) { uri -> if (uri != null) officeVm.saveActiveDocumentToUri(uri, exportAsPdf = false) }

    val saveXlsxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(OfficeFileType.EXCEL.mimeType)
    ) { uri -> if (uri != null) officeVm.saveActiveDocumentToUri(uri, exportAsPdf = false) }

    val savePptxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(OfficeFileType.POWERPOINT.mimeType)
    ) { uri -> if (uri != null) officeVm.saveActiveDocumentToUri(uri, exportAsPdf = false) }

    val saveCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(OfficeFileType.CSV.mimeType)
    ) { uri -> if (uri != null) officeVm.saveActiveDocumentToUri(uri, exportAsPdf = false) }

    val saveTxtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> if (uri != null) officeVm.saveActiveDocumentToUri(uri, exportAsPdf = false) }

    val exportPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri -> if (uri != null) officeVm.saveActiveDocumentToUri(uri, exportAsPdf = true) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color(0xFF070C14),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = activeDoc?.title ?: "آفیس پرو زوروان",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = activeDoc?.type?.persianLabel ?: "Word • Excel • PowerPoint • PDF Pro",
                            fontSize = 10.sp,
                            color = TealNeon.copy(alpha = 0.85f)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { if (activeDoc != null) officeVm.closeDocument() else onClose() }) {
                        Icon(Icons.Rounded.ArrowForward, contentDescription = "بازگشت", tint = Color.White)
                    }
                },
                actions = {
                    val doc = activeDoc
                    if (doc != null) {
                        IconButton(onClick = {
                            officeVm.buildShareIntent { chooser ->
                                runCatching { context.startActivity(chooser) }
                            }
                        }) {
                            Icon(Icons.Rounded.Share, contentDescription = "اشتراک‌گذاری", tint = Color(0xFFB8C7DC))
                        }
                        when (doc) {
                            is ActiveOfficeDocument.TextOrWordDoc -> {
                                IconButton(onClick = { exportPdfLauncher.launch(doc.title.substringBeforeLast('.') + ".pdf") }) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = "خروجی PDF", tint = AmberWarm)
                                }
                                IconButton(onClick = {
                                    val base = doc.title.substringBeforeLast('.')
                                    if (doc.type == OfficeFileType.WORD) saveDocxLauncher.launch("$base.docx")
                                    else saveTxtLauncher.launch("$base.txt")
                                }) {
                                    Icon(Icons.Rounded.Save, contentDescription = "ذخیره", tint = EmeraldOk)
                                }
                            }
                            is ActiveOfficeDocument.SpreadsheetDoc -> {
                                IconButton(onClick = { exportPdfLauncher.launch(doc.title.substringBeforeLast('.') + ".pdf") }) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = "خروجی PDF", tint = AmberWarm)
                                }
                                IconButton(onClick = {
                                    val base = doc.title.substringBeforeLast('.')
                                    if (doc.type == OfficeFileType.CSV) saveCsvLauncher.launch("$base.csv")
                                    else saveXlsxLauncher.launch("$base.xlsx")
                                }) {
                                    Icon(Icons.Rounded.Save, contentDescription = "ذخیره", tint = EmeraldOk)
                                }
                            }
                            is ActiveOfficeDocument.PresentationDoc -> {
                                IconButton(onClick = { exportPdfLauncher.launch(doc.title.substringBeforeLast('.') + ".pdf") }) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = "خروجی PDF", tint = AmberWarm)
                                }
                                IconButton(onClick = { savePptxLauncher.launch(doc.title.substringBeforeLast('.') + ".pptx") }) {
                                    Icon(Icons.Rounded.Save, contentDescription = "ذخیره PPTX", tint = EmeraldOk)
                                }
                            }
                            is ActiveOfficeDocument.PdfDoc -> {
                                IconButton(onClick = { exportPdfLauncher.launch(doc.title.substringBeforeLast('.') + "_signed.pdf") }) {
                                    Icon(Icons.Rounded.Save, contentDescription = "ذخیره PDF با امضا/یادداشت", tint = EmeraldOk)
                                }
                            }
                        }
                    } else {
                        IconButton(onClick = {
                            openDocLauncher.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                    "text/csv",
                                    "text/plain",
                                    "*/*"
                                )
                            )
                        }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = "باز کردن فایل", tint = TealNeon)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0A111D))
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (val doc = activeDoc) {
                null -> OfficeHubView(
                    recentDocs = recentDocs,
                    onOpenFilePicker = {
                        openDocLauncher.launch(
                            arrayOf(
                                "application/pdf",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                                "text/csv",
                                "text/plain",
                                "*/*"
                            )
                        )
                    },
                    onNewWord = { officeVm.createNewWordDoc() },
                    onNewSheet = { officeVm.createNewSpreadsheet() },
                    onNewPresentation = { officeVm.createNewPresentation() },
                    onMergePdfs = { mergePickLauncher.launch(arrayOf("application/pdf")) },
                    onOpenRecent = { officeVm.openUri(Uri.parse(it.uriString)) },
                    onRemoveRecent = { officeVm.removeRecent(it.uriString) }
                )
                is ActiveOfficeDocument.PdfDoc -> OfficePdfViewer(
                    uriString = doc.uriString,
                    strokes = pdfStrokes,
                    onAddStroke = { officeVm.addPdfStroke(it) },
                    onUndoStroke = { officeVm.undoPdfStroke(it) },
                    onClearStrokes = { officeVm.clearPdfStrokes(it) },
                    onRequestSplit = { range, total ->
                        pendingSplitRange = range to total
                        saveSplitPdfLauncher.launch(doc.title.substringBeforeLast('.') + "_split.pdf")
                    }
                )
                is ActiveOfficeDocument.TextOrWordDoc -> OfficeWordEditor(
                    doc = doc,
                    onContentChange = { officeVm.updateTextContent(it) },
                    onToggleRtl = { officeVm.toggleTextDirection() },
                    onReplaceAll = { f, r -> officeVm.replaceAllInText(f, r) }
                )
                is ActiveOfficeDocument.SpreadsheetDoc -> OfficeSpreadsheetEditor(
                    doc = doc,
                    onSelectSheet = { officeVm.selectSheet(it) },
                    onAddSheet = { officeVm.addSheet(it) },
                    onDeleteSheet = { officeVm.deleteActiveSheet() },
                    onUpdateCell = { r, c, v -> officeVm.updateCell(r, c, v) },
                    onAddRow = { officeVm.addRowToActiveSheet() },
                    onDeleteRow = { officeVm.deleteLastRowFromActiveSheet() },
                    onAddCol = { officeVm.addColumnToActiveSheet() },
                    onToggleFreeze = { officeVm.toggleFreezeHeader() },
                    onCycleFormat = { officeVm.cycleNumberFormat() },
                    onSortColumn = { col, asc -> officeVm.sortActiveSheetByColumn(col, asc) }
                )
                is ActiveOfficeDocument.PresentationDoc -> OfficePresentationStudio(
                    doc = doc,
                    onUpdateSlide = { idx, t, b -> officeVm.updateSlide(idx, t, b) },
                    onAddSlide = { officeVm.addSlide() },
                    onDeleteSlide = { officeVm.deleteSlide(it) }
                )
            }

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = TealNeon)
                }
            }
        }
    }
}

@Composable
private fun OfficeHubView(
    recentDocs: List<RecentOfficeDoc>,
    onOpenFilePicker: () -> Unit,
    onNewWord: () -> Unit,
    onNewSheet: () -> Unit,
    onNewPresentation: () -> Unit,
    onMergePdfs: () -> Unit,
    onOpenRecent: (RecentOfficeDoc) -> Unit,
    onRemoveRecent: (RecentOfficeDoc) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredRecents = remember(recentDocs, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) recentDocs else recentDocs.filter {
            it.name.contains(q, true) || it.type.persianLabel.contains(q, true)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF0F1827),
                border = BorderStroke(1.dp, TealNeon.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("مجموعه آفیس کامل و آفلاین زوروان", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(
                        "ویرایشگر Word با جدول و قالب‌بندی، Excel با فرمول و مرتب‌سازی، استودیو PowerPoint با اسلایدشو، و PDF با امضا، ادغام و جداسازی.",
                        color = Color(0xFFA0B3C9),
                        fontSize = 11.5.sp
                    )
                    Button(
                        onClick = onOpenFilePicker,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = TealDeep)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("باز کردن سند از حافظه گوشی", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuickCreateTile("سند Word", Icons.Rounded.EditNote, Color(0xFF42A5F5), onNewWord, Modifier.weight(1f))
                        QuickCreateTile("جدول Excel", Icons.Rounded.TableChart, EmeraldOk, onNewSheet, Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuickCreateTile("ارائه PPTX", Icons.Rounded.Slideshow, AmberWarm, onNewPresentation, Modifier.weight(1f))
                        QuickCreateTile("ادغام PDF", Icons.Rounded.PictureAsPdf, RoseAlert, onMergePdfs, Modifier.weight(1f))
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("جستجو در اسناد اخیر...", fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
        }

        item {
            Text("اسناد اخیر (${filteredRecents.size})", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
        }

        if (filteredRecents.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF0E1624),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Description, null, tint = TealNeon.copy(alpha = 0.55f), modifier = Modifier.size(34.dp))
                        Text("سند اخیری پیدا نشد", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("می‌توانید فایل‌های PDF/Word/Excel/PowerPoint را مستقیم از فایل‌منیجر یا تلگرام با Zurvan باز کنید.", color = Color(0xFF94A7BE), fontSize = 11.sp)
                    }
                }
            }
        } else {
            items(filteredRecents, key = { it.uriString }) { doc ->
                val typeColor = when (doc.type) {
                    OfficeFileType.PDF -> RoseAlert
                    OfficeFileType.WORD -> Color(0xFF42A5F5)
                    OfficeFileType.EXCEL, OfficeFileType.CSV -> EmeraldOk
                    OfficeFileType.POWERPOINT -> AmberWarm
                    OfficeFileType.TEXT -> TealNeon
                }
                Surface(
                    shape = RoundedCornerShape(13.dp),
                    color = Color(0xFF0F1827),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenRecent(doc) }
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(typeColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(doc.type.ext.uppercase(), color = typeColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(doc.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(doc.type.persianLabel, color = Color(0xFF91A4BC), fontSize = 10.5.sp)
                        }
                        IconButton(onClick = { onRemoveRecent(doc) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Close, "حذف", tint = Color(0xFF8C9EB5), modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickCreateTile(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.4f)),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// PRO PDF VIEWER (Zoom, Rotate, Dark Invert, Freehand Signature/Highlight, Split)
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun OfficePdfViewer(
    uriString: String,
    strokes: List<PdfAnnotationStroke>,
    onAddStroke: (PdfAnnotationStroke) -> Unit,
    onUndoStroke: (Int) -> Unit,
    onClearStrokes: (Int) -> Unit,
    onRequestSplit: (String, Int) -> Unit
) {
    val context = LocalContext.current
    var pageCount by remember(uriString) { mutableIntStateOf(0) }
    var currentPage by remember(uriString) { mutableIntStateOf(0) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var rotationDeg by remember { mutableFloatStateOf(0f) }
    var darkInvert by remember { mutableStateOf(false) }
    var drawMode by remember { mutableStateOf(false) }
    var selectedInk by remember { mutableStateOf(Color(0xFF1565C0)) } // Signature blue
    var strokeThickness by remember { mutableFloatStateOf(4.5f) }
    var currentDraftPoints by remember { mutableStateOf<List<PdfStrokePoint>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }
    var showSplitDialog by remember { mutableStateOf(false) }
    var pageBitmap by remember(uriString) { mutableStateOf<Bitmap?>(null) }
    var errorText by remember(uriString) { mutableStateOf<String?>(null) }

    val rendererHolder = remember(uriString) { mutableStateOf<Pair<ParcelFileDescriptor, PdfRenderer>?>(null) }

    DisposableEffect(uriString) {
        val pair = runCatching {
            val pfd = context.contentResolver.openFileDescriptor(Uri.parse(uriString), "r")
                ?: throw IllegalStateException("دسترسی به فایل PDF ممکن نیست.")
            val renderer = PdfRenderer(pfd)
            pfd to renderer
        }.onFailure { err ->
            errorText = err.message ?: "خطا در باز کردن PDF"
        }.getOrNull()

        rendererHolder.value = pair
        pageCount = pair?.second?.pageCount ?: 0

        onDispose {
            runCatching { pair?.second?.close() }
            runCatching { pair?.first?.close() }
            rendererHolder.value = null
        }
    }

    LaunchedEffect(rendererHolder.value, currentPage, zoom) {
        val renderer = rendererHolder.value?.second ?: return@LaunchedEffect
        if (currentPage !in 0 until renderer.pageCount) return@LaunchedEffect
        val rendered = withContext(Dispatchers.IO) {
            runCatching {
                val page = renderer.openPage(currentPage)
                val scale = (2.0f * zoom).coerceIn(1.2f, 3.5f)
                val w = (page.width * scale).toInt().coerceIn(300, 2400)
                val h = (page.height * scale).toInt().coerceIn(300, 3200)
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(android.graphics.Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()
                bmp
            }.getOrNull()
        }
        pageBitmap = rendered
    }

    val invertFilter = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    Column(Modifier.fillMaxSize()) {
        // Primary Controls Bar
        Surface(color = Color(0xFF0E1726), modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (currentPage > 0) currentPage-- }, enabled = currentPage > 0) {
                        Icon(Icons.Rounded.ChevronRight, "قبلی", tint = Color.White)
                    }
                    Text(
                        if (pageCount > 0) "${currentPage + 1} / $pageCount" else "0 / 0",
                        color = TealNeon,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    IconButton(onClick = { if (currentPage < pageCount - 1) currentPage++ }, enabled = currentPage < pageCount - 1) {
                        Icon(Icons.Rounded.ChevronLeft, "بعدی", tint = Color.White)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { drawMode = !drawMode }) {
                        Icon(Icons.Rounded.Draw, "امضا و هایلایت", tint = if (drawMode) EmeraldOk else Color.White)
                    }
                    IconButton(onClick = { showSplitDialog = true }, enabled = pageCount > 1) {
                        Icon(Icons.Rounded.ContentCut, "جداسازی صفحات", tint = AmberWarm)
                    }
                    IconButton(onClick = { rotationDeg = (rotationDeg + 90f) % 360f }) {
                        Icon(Icons.Rounded.RotateRight, "چرخش", tint = Color.White)
                    }
                    IconButton(onClick = { zoom = (zoom - 0.25f).coerceAtLeast(0.75f) }) {
                        Icon(Icons.Rounded.ZoomOut, "کوچک‌نمایی", tint = Color.White)
                    }
                    IconButton(onClick = { zoom = (zoom + 0.25f).coerceAtMost(2.5f) }) {
                        Icon(Icons.Rounded.ZoomIn, "بزرگ‌نمایی", tint = Color.White)
                    }
                    IconButton(onClick = { darkInvert = !darkInvert }) {
                        Icon(Icons.Rounded.DarkMode, "حالت شب", tint = if (darkInvert) AmberWarm else Color.White)
                    }
                }
            }
        }

        // Annotation / Signature Toolbar (visible when drawMode = true)
        if (drawMode) {
            Surface(color = Color(0xFF132035), modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("قلم:", color = Color.White, fontSize = 11.sp)
                        val inks = listOf(
                            Color(0xFF1565C0) to 4.5f,          // Blue signature
                            Color(0xFF111111) to 4.5f,          // Black ink
                            Color(0xFFD32F2F) to 4.5f,          // Red mark
                            Color(0x88FFEB3B) to 16f            // Yellow highlighter
                        )
                        inks.forEach { (col, width) ->
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(col)
                                    .border(
                                        width = if (selectedInk == col) 2.5.dp else 1.dp,
                                        color = if (selectedInk == col) TealNeon else Color.White.copy(alpha = 0.4f),
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        selectedInk = col
                                        strokeThickness = width
                                    }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { onUndoStroke(currentPage) }) { Text("برگشت", fontSize = 11.sp, color = AmberWarm) }
                        TextButton(onClick = { onClearStrokes(currentPage) }) { Text("پاک", fontSize = 11.sp, color = RoseAlert) }
                    }
                }
            }
        }

        // Page Slider for fast jump on long PDFs
        if (pageCount > 2) {
            Slider(
                value = currentPage.toFloat(),
                onValueChange = { currentPage = it.toInt().coerceIn(0, pageCount - 1) },
                valueRange = 0f..(pageCount - 1).toFloat(),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(26.dp)
            )
        }

        if (errorText != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(errorText!!, color = RoseAlert, fontSize = 13.sp)
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0A0F18))
                    .let { base ->
                        if (drawMode) base else base.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())
                    }
                    .padding(10.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                pageBitmap?.let { bmp ->
                    val pageStrokes = strokes.filter { it.pageIndex == currentPage }
                    Box(
                        modifier = Modifier
                            .rotate(rotationDeg)
                            .fillMaxWidth()
                            .onSizeChanged { canvasSize = it }
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "صفحه PDF",
                            contentScale = ContentScale.FillWidth,
                            colorFilter = if (darkInvert) invertFilter else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                        )
                        // Interactive Annotation & Signature Canvas
                        Canvas(
                            modifier = Modifier
                                .matchParentSize()
                                .pointerInput(drawMode, currentPage, selectedInk, strokeThickness, canvasSize) {
                                    if (!drawMode) return@pointerInput
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            val w = canvasSize.width.coerceAtLeast(1).toFloat()
                                            val h = canvasSize.height.coerceAtLeast(1).toFloat()
                                            currentDraftPoints = listOf(PdfStrokePoint(offset.x / w, offset.y / h))
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            val w = canvasSize.width.coerceAtLeast(1).toFloat()
                                            val h = canvasSize.height.coerceAtLeast(1).toFloat()
                                            val pt = PdfStrokePoint(
                                                (change.position.x / w).coerceIn(0f, 1f),
                                                (change.position.y / h).coerceIn(0f, 1f)
                                            )
                                            currentDraftPoints = currentDraftPoints + pt
                                        },
                                        onDragEnd = {
                                            if (currentDraftPoints.size >= 2) {
                                                onAddStroke(
                                                    PdfAnnotationStroke(
                                                        pageIndex = currentPage,
                                                        colorArgb = selectedInk.toArgb(),
                                                        strokeWidth = strokeThickness,
                                                        points = currentDraftPoints
                                                    )
                                                )
                                            }
                                            currentDraftPoints = emptyList()
                                        },
                                        onDragCancel = { currentDraftPoints = emptyList() }
                                    )
                                }
                        ) {
                            fun drawPts(pts: List<PdfStrokePoint>, color: Color, width: Float) {
                                if (pts.size < 2) return
                                val path = Path()
                                pts.forEachIndexed { idx, p ->
                                    val x = p.nx * size.width
                                    val y = p.ny * size.height
                                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                                }
                                drawPath(
                                    path = path,
                                    color = color,
                                    style = Stroke(width = width * 2.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                            pageStrokes.forEach { st -> drawPts(st.points, Color(st.colorArgb), st.strokeWidth) }
                            if (currentDraftPoints.size >= 2) drawPts(currentDraftPoints, selectedInk, strokeThickness)
                        }
                    }
                }
            }
        }
    }

    if (showSplitDialog) {
        var rangeText by remember { mutableStateOf("1-${minOf(3, pageCount)}") }
        AlertDialog(
            onDismissRequest = { showSplitDialog = false },
            title = { Text("جداسازی صفحات PDF (Split)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("شماره یا بازه صفحات مورد نظر را وارد کنید (تعداد کل: $pageCount صفحه):", fontSize = 12.sp)
                    OutlinedTextField(
                        value = rangeText,
                        onValueChange = { rangeText = it },
                        placeholder = { Text("مثال: 1-3, 5", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    showSplitDialog = false
                    onRequestSplit(rangeText, pageCount)
                }) { Text("استخراج به PDF جدید") }
            },
            dismissButton = {
                TextButton(onClick = { showSplitDialog = false }) { Text("انصراف") }
            }
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// RICH WORD / TEXT EDITOR (Formatting Toolbar, Tables, Find & Replace, Preview)
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun OfficeWordEditor(
    doc: ActiveOfficeDocument.TextOrWordDoc,
    onContentChange: (String) -> Unit,
    onToggleRtl: () -> Unit,
    onReplaceAll: (String, String) -> Unit
) {
    var previewMode by remember { mutableStateOf(false) }
    var showFindDialog by remember { mutableStateOf(false) }
    val words = remember(doc.content) { doc.content.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }.size }
    val chars = doc.content.length

    Column(Modifier.fillMaxSize()) {
        // Formatting & Mode Toolbar
        Surface(color = Color(0xFF0E1726), modifier = Modifier.fillMaxWidth()) {
            LazyRow(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    FilterChip(
                        selected = previewMode,
                        onClick = { previewMode = !previewMode },
                        label = { Text(if (previewMode) "ویرایش" else "پیش‌نمایش", fontSize = 11.sp) }
                    )
                }
                item {
                    AssistChip(onClick = { onContentChange(doc.content + "\n# تیتر اصلی\n") }, label = { Text("H1", fontSize = 11.sp, fontWeight = FontWeight.Bold) })
                }
                item {
                    AssistChip(onClick = { onContentChange(doc.content + "\n## زیرتیتر\n") }, label = { Text("H2", fontSize = 11.sp, fontWeight = FontWeight.Bold) })
                }
                item {
                    AssistChip(onClick = { onContentChange(doc.content + " **متن پررنگ** ") }, label = { Text("B", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold) })
                }
                item {
                    AssistChip(onClick = { onContentChange(doc.content + "\n- مورد لیست") }, label = { Text("• لیست", fontSize = 11.sp) })
                }
                item {
                    AssistChip(
                        onClick = { onContentChange(doc.content + "\n| ستون ۱ | ستون ۲ |\n| --- | --- |\n| مقدار ۱ | مقدار ۲ |\n") },
                        label = { Text("جدول", fontSize = 11.sp) }
                    )
                }
                item {
                    AssistChip(onClick = onToggleRtl, label = { Text(if (doc.isRtl) "RTL" else "LTR", fontSize = 11.sp) })
                }
                item {
                    AssistChip(onClick = { showFindDialog = true }, label = { Text("جستجو/جایگزینی", fontSize = 11.sp) })
                }
            }
        }

        // Stats Strip
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF0A111D)).padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("$words کلمه • $chars کاراکتر", color = Color(0xFF8EA3BC), fontSize = 10.5.sp)
            Text(if (doc.isRtl) "راست‌چین فارسی" else "چپ‌چین انگلیسی", color = TealNeon, fontSize = 10.5.sp)
        }

        CompositionLocalProvider(LocalLayoutDirection provides if (doc.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            if (previewMode) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val lines = doc.content.split("\n")
                    var i = 0
                    while (i < lines.size) {
                        val line = lines[i]
                        if (line.trim().startsWith("|") && line.trim().endsWith("|")) {
                            val rows = mutableListOf<List<String>>()
                            while (i < lines.size && lines[i].trim().startsWith("|") && lines[i].trim().endsWith("|")) {
                                val cells = lines[i].trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }
                                val isSep = cells.all { it.isNotEmpty() && it.all { ch -> ch == '-' || ch == ':' } }
                                if (!isSep) rows.add(cells)
                                i++
                            }
                            if (rows.isNotEmpty()) {
                                Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFF0F1827), border = BorderStroke(1.dp, TealNeon.copy(alpha = 0.3f))) {
                                    Column {
                                        rows.forEachIndexed { rIdx, r ->
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .background(if (rIdx == 0) TealDeep.copy(alpha = 0.4f) else Color.Transparent)
                                                    .padding(8.dp)
                                            ) {
                                                r.forEach { cell ->
                                                    Text(
                                                        cell,
                                                        color = Color.White,
                                                        fontWeight = if (rIdx == 0) FontWeight.Bold else FontWeight.Normal,
                                                        fontSize = 12.sp,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                            }
                                            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                                        }
                                    }
                                }
                            }
                            continue
                        }
                        when {
                            line.startsWith("# ") -> Text(line.removePrefix("# "), color = TealNeon, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            line.startsWith("## ") -> Text(line.removePrefix("## "), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            line.startsWith("- ") -> Text("• ${line.removePrefix("- ").replace("**", "")}", color = Color(0xFFD6E2F0), fontSize = 13.5.sp)
                            else -> Text(line.replace("**", "").replace("*", ""), color = Color(0xFFD6E2F0), fontSize = 13.5.sp)
                        }
                        i++
                    }
                }
            } else {
                OutlinedTextField(
                    value = doc.content,
                    onValueChange = onContentChange,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp),
                    textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 14.sp, lineHeight = 22.sp),
                    placeholder = { Text("متن سند خود را اینجا بنویسید...", color = Color(0xFF7B90A8)) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = TealNeon.copy(alpha = 0.6f),
                        unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
                        focusedContainerColor = Color(0xFF0E1624),
                        unfocusedContainerColor = Color(0xFF0E1624)
                    )
                )
            }
        }
    }

    if (showFindDialog) {
        var findTxt by remember { mutableStateOf("") }
        var replaceTxt by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showFindDialog = false },
            title = { Text("جستجو و جایگزینی") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = findTxt, onValueChange = { findTxt = it }, label = { Text("عبارت جستجو") }, singleLine = true)
                    OutlinedTextField(value = replaceTxt, onValueChange = { replaceTxt = it }, label = { Text("جایگزین با") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onReplaceAll(findTxt, replaceTxt)
                    showFindDialog = false
                }) { Text("جایگزینی همه") }
            },
            dismissButton = {
                TextButton(onClick = { showFindDialog = false }) { Text("انصراف") }
            }
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// PRO EXCEL / CSV SPREADSHEET EDITOR (Multi-Sheet, Full Formulas, Sort, Freeze, Formats)
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun OfficeSpreadsheetEditor(
    doc: ActiveOfficeDocument.SpreadsheetDoc,
    onSelectSheet: (Int) -> Unit,
    onAddSheet: (String) -> Unit,
    onDeleteSheet: () -> Unit,
    onUpdateCell: (Int, Int, String) -> Unit,
    onAddRow: () -> Unit,
    onDeleteRow: () -> Unit,
    onAddCol: () -> Unit,
    onToggleFreeze: () -> Unit,
    onCycleFormat: () -> Unit,
    onSortColumn: (Int, Boolean) -> Unit
) {
    val activeSheet = doc.sheets.getOrNull(doc.activeSheetIndex) ?: return
    var selectedRow by remember(doc.activeSheetIndex) { mutableIntStateOf(0) }
    var selectedCol by remember(doc.activeSheetIndex) { mutableIntStateOf(0) }
    var sortAsc by remember { mutableStateOf(true) }
    var showAddSheetDialog by remember { mutableStateOf(false) }

    val rawCellVal = activeSheet.rows.getOrNull(selectedRow)?.getOrNull(selectedCol).orEmpty()
    val cellRefLabel = "${OfficeDocumentEngine.colIndexToLetter(selectedCol)}${selectedRow + 1}"

    Column(Modifier.fillMaxSize()) {
        // Formula Bar
        Surface(color = Color(0xFF0E1726), modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(shape = RoundedCornerShape(8.dp), color = TealDeep.copy(alpha = 0.45f)) {
                    Text(
                        cellRefLabel,
                        color = TealNeon,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
                OutlinedTextField(
                    value = rawCellVal,
                    onValueChange = { onUpdateCell(selectedRow, selectedCol, it) },
                    singleLine = true,
                    placeholder = { Text("مقدار یا فرمول (=SUM(A1:A5) ، =B2*C2 ، =IF(A1>10,\"بله\",\"خیر\"))", fontSize = 11.sp) },
                    modifier = Modifier.weight(1f),
                    textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 12.5.sp)
                )
            }
        }

        // Pro Tools Strip (Add/Del Row, Add Col, Sort, Freeze, Number Format, Add/Del Sheet)
        LazyRow(
            Modifier.fillMaxWidth().background(Color(0xFF0A111D)).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item { AssistChip(onClick = onAddRow, label = { Text("+ سطر", fontSize = 11.sp) }) }
            item { AssistChip(onClick = onDeleteRow, label = { Text("- سطر", fontSize = 11.sp) }) }
            item { AssistChip(onClick = onAddCol, label = { Text("+ ستون", fontSize = 11.sp) }) }
            item {
                AssistChip(
                    onClick = {
                        onSortColumn(selectedCol, sortAsc)
                        sortAsc = !sortAsc
                    },
                    label = { Text("مرتب‌سازی ${OfficeDocumentEngine.colIndexToLetter(selectedCol)}", fontSize = 11.sp) }
                )
            }
            item {
                FilterChip(
                    selected = doc.freezeHeaderRow,
                    onClick = onToggleFreeze,
                    label = { Text("قفل هدر", fontSize = 11.sp) }
                )
            }
            item {
                AssistChip(
                    onClick = onCycleFormat,
                    label = { Text("قالب: ${doc.numberFormat.persianLabel}", fontSize = 11.sp) }
                )
            }
            item { AssistChip(onClick = { showAddSheetDialog = true }, label = { Text("+ شیت", fontSize = 11.sp) }) }
            if (doc.sheets.size > 1) {
                item { AssistChip(onClick = onDeleteSheet, label = { Text("حذف شیت", fontSize = 11.sp, color = RoseAlert) }) }
            }
        }

        // Sheet Tabs
        if (doc.sheets.size > 1) {
            LazyRow(
                Modifier.fillMaxWidth().background(Color(0xFF0C1422)).padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(doc.sheets.size) { idx ->
                    val sh = doc.sheets[idx]
                    FilterChip(
                        selected = idx == doc.activeSheetIndex,
                        onClick = { onSelectSheet(idx) },
                        label = { Text(sh.name, fontSize = 11.sp) }
                    )
                }
            }
        }

        // Spreadsheet Grid (LTR for A, B, C coordinates)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            val hScroll = rememberScrollState()
            val colCount = (activeSheet.rows.maxOfOrNull { it.size } ?: 5).coerceAtLeast(1)

            Column(Modifier.fillMaxSize()) {
                // Column Header Row (A, B, C...)
                Row(Modifier.horizontalScroll(hScroll).background(Color(0xFF132035))) {
                    Box(Modifier.width(42.dp).height(30.dp).border(0.5.dp, Color.White.copy(alpha = 0.14f)))
                    for (c in 0 until colCount) {
                        Box(
                            modifier = Modifier
                                .width(110.dp)
                                .height(30.dp)
                                .background(if (c == selectedCol) TealDeep.copy(alpha = 0.45f) else Color.Transparent)
                                .border(0.5.dp, Color.White.copy(alpha = 0.14f))
                                .clickable { selectedCol = c },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(OfficeDocumentEngine.colIndexToLetter(c), color = TealNeon, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Frozen Header Row (Row 1) when freezeHeaderRow = true
                if (doc.freezeHeaderRow && activeSheet.rows.isNotEmpty()) {
                    SpreadsheetRowView(
                        rIdx = 0,
                        row = activeSheet.rows[0],
                        allRows = activeSheet.rows,
                        colCount = colCount,
                        selectedRow = selectedRow,
                        selectedCol = selectedCol,
                        format = doc.numberFormat,
                        isHeaderRow = true,
                        hScroll = hScroll,
                        onSelectCell = { r, c -> selectedRow = r; selectedCol = c }
                    )
                }

                // Scrollable Body Rows
                val startRow = if (doc.freezeHeaderRow && activeSheet.rows.isNotEmpty()) 1 else 0
                LazyColumn(Modifier.weight(1f)) {
                    items(activeSheet.rows.size - startRow) { offset ->
                        val rIdx = startRow + offset
                        SpreadsheetRowView(
                            rIdx = rIdx,
                            row = activeSheet.rows[rIdx],
                            allRows = activeSheet.rows,
                            colCount = colCount,
                            selectedRow = selectedRow,
                            selectedCol = selectedCol,
                            format = doc.numberFormat,
                            isHeaderRow = false,
                            hScroll = hScroll,
                            onSelectCell = { r, c -> selectedRow = r; selectedCol = c }
                        )
                    }
                }
            }
        }
    }

    if (showAddSheetDialog) {
        var name by remember { mutableStateOf("شیت ${doc.sheets.size + 1}") }
        AlertDialog(
            onDismissRequest = { showAddSheetDialog = false },
            title = { Text("افزودن شیت جدید") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("نام شیت") }, singleLine = true) },
            confirmButton = {
                Button(onClick = { onAddSheet(name); showAddSheetDialog = false }) { Text("افزودن") }
            },
            dismissButton = {
                TextButton(onClick = { showAddSheetDialog = false }) { Text("انصراف") }
            }
        )
    }
}

@Composable
private fun SpreadsheetRowView(
    rIdx: Int,
    row: List<String>,
    allRows: List<List<String>>,
    colCount: Int,
    selectedRow: Int,
    selectedCol: Int,
    format: CellNumberFormat,
    isHeaderRow: Boolean,
    hScroll: androidx.compose.foundation.ScrollState,
    onSelectCell: (Int, Int) -> Unit
) {
    Row(Modifier.horizontalScroll(hScroll)) {
        Box(
            modifier = Modifier
                .width(42.dp)
                .height(34.dp)
                .background(if (isHeaderRow) Color(0xFF16273F) else Color(0xFF0E1726))
                .border(0.5.dp, Color.White.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Text("${rIdx + 1}", color = Color(0xFF93A6BE), fontSize = 10.5.sp)
        }
        for (c in 0 until colCount) {
            val raw = row.getOrNull(c).orEmpty()
            val shown = remember(raw, allRows, format) {
                OfficeDocumentEngine.evaluateCellDisplay(raw, allRows, format)
            }
            val isSel = rIdx == selectedRow && c == selectedCol
            Box(
                modifier = Modifier
                    .width(110.dp)
                    .height(34.dp)
                    .background(
                        when {
                            isSel -> TealDeep.copy(alpha = 0.5f)
                            isHeaderRow -> Color(0xFF15283C)
                            else -> Color(0xFF0A1220)
                        }
                    )
                    .border(
                        width = if (isSel) 1.5.dp else 0.5.dp,
                        color = if (isSel) TealNeon else Color.White.copy(alpha = 0.12f)
                    )
                    .clickable { onSelectCell(rIdx, c) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = shown,
                    color = if (raw.trim().startsWith("=")) EmeraldOk else Color.White,
                    fontWeight = if (isHeaderRow) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// EDITABLE POWERPOINT (.pptx) STUDIO + FULLSCREEN SLIDESHOW PRESENTER
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun OfficePresentationStudio(
    doc: ActiveOfficeDocument.PresentationDoc,
    onUpdateSlide: (Int, String, String) -> Unit,
    onAddSlide: () -> Unit,
    onDeleteSlide: (Int) -> Unit
) {
    var editingSlideIdx by remember { mutableStateOf<Int?>(null) }
    var slideshowActive by remember { mutableStateOf(false) }
    var slideshowIdx by remember { mutableIntStateOf(0) }

    if (slideshowActive && doc.slides.isNotEmpty()) {
        val safeIdx = slideshowIdx.coerceIn(0, doc.slides.lastIndex)
        val slide = doc.slides[safeIdx]
        BackHandler { slideshowActive = false }
        Surface(color = Color(0xFF050A12), modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("اسلاید ${safeIdx + 1} از ${doc.slides.size}", color = TealNeon, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { slideshowActive = false }) {
                        Icon(Icons.Rounded.Close, "خروج از ارائه", tint = Color.White)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xFF0F1B2E),
                    border = BorderStroke(1.5.dp, TealNeon.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp)
                ) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(slide.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(16.dp))
                        HorizontalDivider(color = TealNeon.copy(alpha = 0.4f))
                        Spacer(Modifier.height(16.dp))
                        slide.bodyLines.forEach { bullet ->
                            Text("• $bullet", color = Color(0xFFDCE7F5), fontSize = 16.sp, lineHeight = 26.sp)
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    FilledTonalButton(onClick = { if (safeIdx > 0) slideshowIdx = safeIdx - 1 }, enabled = safeIdx > 0) {
                        Text("اسلاید قبلی")
                    }
                    Button(
                        onClick = { if (safeIdx < doc.slides.lastIndex) slideshowIdx = safeIdx + 1 else slideshowActive = false },
                        colors = ButtonDefaults.buttonColors(containerColor = TealDeep)
                    ) {
                        Text(if (safeIdx < doc.slides.lastIndex) "اسلاید بعدی" else "پایان ارائه")
                    }
                }
            }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        // Studio Action Bar
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF0E1726)).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    slideshowIdx = 0
                    slideshowActive = true
                },
                enabled = doc.slides.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = TealDeep),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("پخش ارائه (Slideshow)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            FilledTonalButton(onClick = onAddSlide) {
                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("اسلاید جدید", fontSize = 12.sp)
            }
        }

        LazyColumn(
            Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(doc.slides.size) { idx ->
                val slide = doc.slides[idx]
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF0F1827),
                    border = BorderStroke(1.dp, AmberWarm.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("اسلاید ${slide.index}", color = AmberWarm, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            IconButton(onClick = { editingSlideIdx = idx }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Edit, "ویرایش اسلاید", tint = TealNeon, modifier = Modifier.size(16.dp))
                            }
                            if (doc.slides.size > 1) {
                                IconButton(onClick = { onDeleteSlide(idx) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.DeleteOutline, "حذف اسلاید", tint = RoseAlert, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        Text(slide.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        slide.bodyLines.forEach { line ->
                            Text("• $line", color = Color(0xFFCAD6E5), fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }

    editingSlideIdx?.let { idx ->
        val slide = doc.slides.getOrNull(idx) ?: return@let
        var title by remember(idx) { mutableStateOf(slide.title) }
        var body by remember(idx) { mutableStateOf(slide.bodyLines.joinToString("\n")) }
        AlertDialog(
            onDismissRequest = { editingSlideIdx = null },
            title = { Text("ویرایش اسلاید ${slide.index}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("عنوان اسلاید") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text("متن و بولت‌ها (هر خط یک مورد)") },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateSlide(idx, title, body)
                    editingSlideIdx = null
                }) { Text("ذخیره") }
            },
            dismissButton = {
                TextButton(onClick = { editingSlideIdx = null }) { Text("انصراف") }
            }
        )
    }
}
