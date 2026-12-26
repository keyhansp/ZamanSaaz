package ir.zamansaz.pro.ui.screens

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    val recentDocs by officeVm.recentDocs.collectAsState()
    val activeDoc by officeVm.activeDoc.collectAsState()
    val isLoading by officeVm.isLoading.collectAsState()
    val toastMsg by officeVm.toastMsg.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    val openDocLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) officeVm.openUri(uri)
    }
    val saveDocxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
    ) { uri -> if (uri != null) officeVm.exportWordToDocx(uri) }
    val savePdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri -> if (uri != null) officeVm.exportWordToPdf(uri) }
    val saveXlsxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    ) { uri -> if (uri != null) officeVm.exportSpreadsheetToXlsx(uri) }
    val saveCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> if (uri != null) officeVm.exportSpreadsheetToCsv(uri) }

    LaunchedEffect(toastMsg) {
        toastMsg?.let {
            snackbarHostState.showSnackbar(it)
            officeVm.clearToast()
        }
    }

    BackHandler(enabled = true) {
        if (activeDoc != null) officeVm.closeDocument() else onClose()
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = Color(0xFF060A10),
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = when (val d = activeDoc) {
                                    is ActiveOfficeDocument.PdfDoc -> d.title
                                    is ActiveOfficeDocument.WordOrTextDoc -> d.title
                                    is ActiveOfficeDocument.SpreadsheetDoc -> d.title
                                    is ActiveOfficeDocument.PresentationDoc -> d.title
                                    null -> "آفیس زوروان (Zurvan Office)"
                                },
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (activeDoc == null) "PDF • Word • Excel • PowerPoint • CSV" else "آفلاین و بومی",
                                fontSize = 10.sp,
                                color = TealNeon
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { if (activeDoc != null) officeVm.closeDocument() else onClose() }) {
                            Icon(Icons.Rounded.ArrowForward, contentDescription = "بازگشت", tint = TealNeon)
                        }
                    },
                    actions = {
                        when (val d = activeDoc) {
                            is ActiveOfficeDocument.WordOrTextDoc -> {
                                IconButton(onClick = {
                                    val base = d.title.substringBeforeLast('.').ifBlank { "zurvan_doc" }
                                    saveDocxLauncher.launch("$base.docx")
                                }) {
                                    Icon(Icons.Rounded.Save, contentDescription = "ذخیره Word", tint = TealNeon)
                                }
                                IconButton(onClick = {
                                    val base = d.title.substringBeforeLast('.').ifBlank { "zurvan_doc" }
                                    savePdfLauncher.launch("$base.pdf")
                                }) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = "خروجی PDF", tint = AmberWarm)
                                }
                            }
                            is ActiveOfficeDocument.SpreadsheetDoc -> {
                                IconButton(onClick = {
                                    val base = d.title.substringBeforeLast('.').ifBlank { "zurvan_sheet" }
                                    saveXlsxLauncher.launch("$base.xlsx")
                                }) {
                                    Icon(Icons.Rounded.Save, contentDescription = "ذخیره Excel", tint = EmeraldOk)
                                }
                                IconButton(onClick = {
                                    val base = d.title.substringBeforeLast('.').ifBlank { "zurvan_sheet" }
                                    saveCsvLauncher.launch("$base.csv")
                                }) {
                                    Icon(Icons.Rounded.TableChart, contentDescription = "خروجی CSV", tint = TealNeon)
                                }
                            }
                            else -> {
                                IconButton(onClick = { openDocLauncher.launch(arrayOf("*/*")) }) {
                                    Icon(Icons.Rounded.FolderOpen, contentDescription = "باز کردن فایل", tint = TealNeon)
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF060A10))
                )
            }
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad)) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = TealNeon)
                } else {
                    when (val doc = activeDoc) {
                        null -> OfficeHubView(
                            recentDocs = recentDocs,
                            onOpenPicker = { openDocLauncher.launch(arrayOf("*/*")) },
                            onNewWord = { officeVm.createNewWordDocument() },
                            onNewExcel = { officeVm.createNewSpreadsheet() },
                            onOpenRecent = { officeVm.openUri(Uri.parse(it.uriString)) },
                            onRemoveRecent = { officeVm.removeRecent(it.uriString) }
                        )
                        is ActiveOfficeDocument.PdfDoc -> OfficePdfViewer(doc)
                        is ActiveOfficeDocument.WordOrTextDoc -> OfficeWordEditor(
                            doc = doc,
                            onTitleChange = { officeVm.updateWordTitle(it) },
                            onContentChange = { officeVm.updateWordContent(it) }
                        )
                        is ActiveOfficeDocument.SpreadsheetDoc -> OfficeSpreadsheetEditor(
                            doc = doc,
                            onSelectSheet = { officeVm.selectSpreadsheetSheet(it) },
                            onUpdateCell = { r, c, v -> officeVm.updateSpreadsheetCell(r, c, v) },
                            onAddRow = { officeVm.addSpreadsheetRow() },
                            onAddCol = { officeVm.addSpreadsheetColumn() }
                        )
                        is ActiveOfficeDocument.PresentationDoc -> OfficePresentationViewer(doc)
                    }
                }
            }
        }
    }
}

@Composable
private fun OfficeHubView(
    recentDocs: List<RecentOfficeDoc>,
    onOpenPicker: () -> Unit,
    onNewWord: () -> Unit,
    onNewExcel: () -> Unit,
    onOpenRecent: (RecentOfficeDoc) -> Unit,
    onRemoveRecent: (RecentOfficeDoc) -> Unit
) {
    var filterType by remember { mutableStateOf<OfficeFileType?>(null) }
    val filtered = remember(recentDocs, filterType) {
        if (filterType == null) recentDocs else recentDocs.filter { it.type == filterType }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // Quick Action Cards
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = onOpenPicker,
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF0E1B24),
                    border = BorderStroke(1.dp, TealNeon.copy(alpha = 0.45f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null, tint = TealNeon, modifier = Modifier.size(28.dp))
                        Text("باز کردن فایل", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
                        Text("PDF / Word / Excel / PPT", fontSize = 9.sp, color = Color.White.copy(alpha = 0.6f))
                    }
                }
                Surface(
                    onClick = onNewWord,
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF101828),
                    border = BorderStroke(1.dp, Color(0xFF60A5FA).copy(alpha = 0.4f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.EditNote, null, tint = Color(0xFF60A5FA), modifier = Modifier.size(28.dp))
                        Text("سند جدید", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
                        Text("Word (.docx) + PDF", fontSize = 9.sp, color = Color.White.copy(alpha = 0.6f))
                    }
                }
                Surface(
                    onClick = onNewExcel,
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF0E2019),
                    border = BorderStroke(1.dp, EmeraldOk.copy(alpha = 0.4f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.GridOn, null, tint = EmeraldOk, modifier = Modifier.size(28.dp))
                        Text("جدول جدید", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
                        Text("Excel (.xlsx) + CSV", fontSize = 9.sp, color = Color.White.copy(alpha = 0.6f))
                    }
                }
            }
        }

        // Filter Chips
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = filterType == null,
                        onClick = { filterType = null },
                        label = { Text("همه (${recentDocs.size})", fontSize = 11.sp) }
                    )
                }
                items(OfficeFileType.entries) { t ->
                    FilterChip(
                        selected = filterType == t,
                        onClick = { filterType = if (filterType == t) null else t },
                        label = { Text(t.label, fontSize = 11.sp) }
                    )
                }
            }
        }

        item {
            Text("اسناد اخیر", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TealNeon)
        }

        if (filtered.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFF0E1520),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Description, null, tint = TealNeon.copy(alpha = 0.55f), modifier = Modifier.size(40.dp))
                        Text("هنوز فایلی باز نشده", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
                        Text(
                            "فایل‌های PDF، Word (.docx)، Excel (.xlsx)، PowerPoint (.pptx)، CSV و متن را مستقیم از گوشی باز کن یا سند جدید بساز.",
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.65f)
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.uriString }) { doc ->
                val badgeColor = when (doc.type) {
                    OfficeFileType.PDF -> RoseAlert
                    OfficeFileType.WORD -> Color(0xFF60A5FA)
                    OfficeFileType.EXCEL, OfficeFileType.CSV -> EmeraldOk
                    OfficeFileType.POWERPOINT -> AmberWarm
                    OfficeFileType.TEXT -> TealNeon
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF0E1520),
                    border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.08f)),
                    modifier = Modifier.fillMaxWidth().clickable { onOpenRecent(doc) }
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = badgeColor.copy(alpha = 0.16f),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(doc.type.ext.uppercase(), fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = badgeColor)
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(doc.displayName, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(doc.type.label, fontSize = 10.sp, color = Color.White.copy(alpha = 0.6f))
                        }
                        IconButton(onClick = { onRemoveRecent(doc) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, "حذف از لیست", tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OfficePdfViewer(doc: ActiveOfficeDocument.PdfDoc) {
    val context = LocalContext.current
    var pageCount by remember { mutableIntStateOf(0) }
    var currentPage by remember { mutableIntStateOf(0) }
    var darkInvert by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var renderedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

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

    LaunchedEffect(doc.uriString, currentPage, zoom) {
        withContext(Dispatchers.IO) {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                pfd = context.contentResolver.openFileDescriptor(Uri.parse(doc.uriString), "r")
                    ?: throw IllegalStateException("دسترسی به فایل PDF ممکن نیست")
                renderer = PdfRenderer(pfd)
                pageCount = renderer.pageCount
                if (pageCount > 0) {
                    val safePage = currentPage.coerceIn(0, pageCount - 1)
                    renderer.openPage(safePage).use { page ->
                        val scale = (2f * zoom).coerceIn(1.5f, 4f)
                        val w = (page.width * scale).toInt().coerceAtMost(2400)
                        val h = (page.height * scale).toInt().coerceAtMost(3400)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        renderedBitmap = bmp
                    }
                }
                errorMsg = null
            } catch (e: Exception) {
                errorMsg = e.message ?: "خطا در رندر صفحه PDF"
            } finally {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Controls Bar
        Surface(color = Color(0xFF0E1520), modifier = Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (currentPage > 0) currentPage-- }, enabled = currentPage > 0) {
                        Icon(Icons.Rounded.ChevronRight, "صفحه قبل", tint = TealNeon)
                    }
                    Text(
                        if (pageCount > 0) "${currentPage + 1} / $pageCount" else "0 / 0",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = Color.White
                    )
                    IconButton(onClick = { if (currentPage < pageCount - 1) currentPage++ }, enabled = currentPage < pageCount - 1) {
                        Icon(Icons.Rounded.ChevronLeft, "صفحه بعد", tint = TealNeon)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { zoom = (zoom - 0.25f).coerceAtLeast(1f) }) {
                        Icon(Icons.Rounded.ZoomOut, "کوچک‌نمایی", tint = Color.White)
                    }
                    Text("${(zoom * 100).toInt()}%", fontSize = 11.sp, color = TealNeon)
                    IconButton(onClick = { zoom = (zoom + 0.25f).coerceAtMost(2.5f) }) {
                        Icon(Icons.Rounded.ZoomIn, "بزرگ‌نمایی", tint = Color.White)
                    }
                    IconButton(onClick = { darkInvert = !darkInvert }) {
                        Icon(Icons.Rounded.DarkMode, "حالت شب PDF", tint = if (darkInvert) AmberWarm else Color.White.copy(alpha = 0.7f))
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color(0xFF0A0E14))
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(10.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            if (errorMsg != null) {
                Text(errorMsg ?: "", color = RoseAlert, fontSize = 13.sp)
            } else {
                renderedBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "PDF Page",
                        contentScale = ContentScale.Fit,
                        colorFilter = if (darkInvert) invertFilter else null,
                        modifier = Modifier
                            .width((360 * zoom).dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                }
            }
        }
    }
}

@Composable
private fun OfficeWordEditor(
    doc: ActiveOfficeDocument.WordOrTextDoc,
    onTitleChange: (String) -> Unit,
    onContentChange: (String) -> Unit
) {
    var isRtl by remember { mutableStateOf(true) }
    val wordCount = remember(doc.content) {
        doc.content.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = doc.title,
                onValueChange = onTitleChange,
                label = { Text("نام سند") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(onClick = { isRtl = !isRtl }) {
                Text(if (isRtl) "راست‌چین" else "LTR", fontSize = 11.sp)
            }
        }
        Text(
            "کلمات: $wordCount  •  کاراکتر: ${doc.content.length}  •  برای ذخیره Word یا خروجی PDF از آیکون‌های بالا استفاده کن",
            fontSize = 10.sp,
            color = TealNeon
        )
        CompositionLocalProvider(LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            OutlinedTextField(
                value = doc.content,
                onValueChange = onContentChange,
                placeholder = { Text("متن سند خود را بنویسید...") },
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
        }
    }
}

@Composable
private fun OfficeSpreadsheetEditor(
    doc: ActiveOfficeDocument.SpreadsheetDoc,
    onSelectSheet: (Int) -> Unit,
    onUpdateCell: (Int, Int, String) -> Unit,
    onAddRow: () -> Unit,
    onAddCol: () -> Unit
) {
    val sheet = doc.sheets.getOrNull(doc.activeSheetIndex) ?: return
    var editingCell by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    Column(Modifier.fillMaxSize()) {
        // Sheet Tabs + Add Row/Col
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(doc.sheets.indices.toList()) { idx ->
                    FilterChip(
                        selected = idx == doc.activeSheetIndex,
                        onClick = { onSelectSheet(idx) },
                        label = { Text(doc.sheets[idx].name, fontSize = 11.sp) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton(onClick = onAddRow, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Text("+ سطر", fontSize = 10.sp)
                }
                FilledTonalButton(onClick = onAddCol, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Text("+ ستون", fontSize = 10.sp)
                }
            }
        }

        // Scrollable Grid (LTR for A, B, C columns)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            val hScroll = rememberScrollState()
            val vScroll = rememberScrollState()
            val colCount = sheet.rows.maxOfOrNull { it.size } ?: 3

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .horizontalScroll(hScroll)
                    .verticalScroll(vScroll)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                // Column Header Row (A, B, C...)
                Row {
                    Box(
                        Modifier.width(40.dp).height(32.dp).background(Color(0xFF132230)).border(0.5.dp, Color.White.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) { Text("#", fontSize = 10.sp, color = TealNeon, fontWeight = FontWeight.Bold) }
                    for (c in 0 until colCount) {
                        Box(
                            Modifier.width(110.dp).height(32.dp).background(Color(0xFF132230)).border(0.5.dp, Color.White.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(OfficeDocumentEngine.colIndexToLetter(c), fontSize = 11.sp, color = TealNeon, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                // Data Rows
                sheet.rows.forEachIndexed { rIdx, row ->
                    Row {
                        Box(
                            Modifier.width(40.dp).height(38.dp).background(Color(0xFF0E1520)).border(0.5.dp, Color.White.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) { Text("${rIdx + 1}", fontSize = 10.sp, color = Color.White.copy(alpha = 0.6f)) }
                        for (cIdx in 0 until colCount) {
                            val rawVal = row.getOrNull(cIdx) ?: ""
                            val displayVal = OfficeDocumentEngine.evaluateCellDisplay(rawVal, sheet.rows)
                            Box(
                                modifier = Modifier
                                    .width(110.dp)
                                    .height(38.dp)
                                    .background(if (rIdx == 0) Color(0xFF101D2A) else Color(0xFF080D14))
                                    .border(0.5.dp, Color.White.copy(alpha = 0.12f))
                                    .clickable { editingCell = rIdx to cIdx }
                                    .padding(horizontal = 6.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = displayVal,
                                    fontSize = 11.sp,
                                    fontWeight = if (rIdx == 0) FontWeight.Bold else FontWeight.Normal,
                                    color = if (rawVal.trim().startsWith("=")) EmeraldOk else Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editingCell?.let { (r, c) ->
        val currentVal = sheet.rows.getOrNull(r)?.getOrNull(c) ?: ""
        var draft by remember(r, c) { mutableStateOf(currentVal) }
        val cellRef = "${OfficeDocumentEngine.colIndexToLetter(c)}${r + 1}"
        AlertDialog(
            onDismissRequest = { editingCell = null },
            title = { Text("ویرایش سلول $cellRef") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("مقدار یا فرمول (مثل =SUM(B2:B6))") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateCell(r, c, draft)
                    editingCell = null
                }) { Text("ثبت") }
            },
            dismissButton = {
                TextButton(onClick = { editingCell = null }) { Text("انصراف") }
            }
        )
    }
}

@Composable
private fun OfficePresentationViewer(doc: ActiveOfficeDocument.PresentationDoc) {
    var slideIdx by remember { mutableIntStateOf(0) }
    val slides = doc.slides

    if (slides.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("اسلایدی در این فایل پیدا نشد.", color = Color.White.copy(alpha = 0.7f))
        }
        return
    }

    val slide = slides[slideIdx.coerceIn(0, slides.lastIndex)]
    Column(
        Modifier.fillMaxSize().padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF0E1824),
            border = BorderStroke(1.dp, TealNeon.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            Column(
                Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("اسلاید ${slide.index} از ${slides.size}", fontSize = 11.sp, color = AmberWarm, fontWeight = FontWeight.Bold)
                Text(slide.title, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
                HorizontalDivider(color = TealNeon.copy(alpha = 0.25f))
                slide.bodyLines.forEach { line ->
                    Text("• $line", fontSize = 14.sp, color = Color.White.copy(alpha = 0.88f), lineHeight = 22.sp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = { if (slideIdx > 0) slideIdx-- }, enabled = slideIdx > 0) {
                Text("اسلاید قبلی")
            }
            Text("${slideIdx + 1} / ${slides.size}", color = TealNeon, fontWeight = FontWeight.Bold)
            Button(
                onClick = { if (slideIdx < slides.lastIndex) slideIdx++ },
                enabled = slideIdx < slides.lastIndex,
                colors = ButtonDefaults.buttonColors(containerColor = TealDeep)
            ) {
                Text("اسلاید بعدی")
            }
        }
    }
}
