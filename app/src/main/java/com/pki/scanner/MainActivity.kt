package com.pki.scanner

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { App() } }
    }
}

private val Primary = Color(0xFF006AF5)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(vm: ScanViewModel = viewModel()) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        launch {
            vm.messages.collect { m ->
                Toast.makeText(ctx, m.raw ?: ctx.getString(m.res, *m.args.toTypedArray()), Toast.LENGTH_SHORT).show()
            }
        }
        vm.openUrl.collect { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
    }
    // 不在首頁時，返回鍵回到首頁（取代原版阻擋左滑返回）
    BackHandler(enabled = tab != 0) { tab = 0 }

    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf(
                    Triple(R.string.nav_home, Icons.Default.QrCodeScanner, 0),
                    Triple(R.string.nav_setting, Icons.Default.Settings, 1),
                    Triple(R.string.nav_about, Icons.Default.Info, 2),
                ).forEach { (label, icon, i) ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i },
                        icon = { Icon(icon, null) }, label = { Text(stringResource(label)) })
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> HomeScreen(vm)
                1 -> SettingsScreen(vm)
                else -> AboutScreen()
            }
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }
}

// ───────────────────────── 首頁 ─────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(vm: ScanViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var deptDialog by remember { mutableStateOf(false) }
    var clearDialog by remember { mutableStateOf(false) }
    var shareDialog by remember { mutableStateOf(false) }
    var uploadDialog by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ItemData?>(null) }

    // 連續掃描：使用者在掃描畫面按返回／X 即停止
    fun startScan() {
        if (scanning) return
        scanning = true
        scope.launch {
            try {
                while (scanning) {
                    val content = scanOnce(ctx as Activity, vm.config.scantype) ?: break
                    vm.addScan(content)
                    delay(vm.scanInterval.toLong())
                }
            } catch (e: Exception) {
                Toast.makeText(ctx, ctx.getString(R.string.scan_failed) + ": " + e.message, Toast.LENGTH_LONG).show()
            } finally { scanning = false }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // 頂部列
        Row(Modifier.fillMaxWidth().background(Primary).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.List, null, tint = Color.White, modifier = Modifier.padding(start = 8.dp))
            Spacer(Modifier.weight(1f))
            FilledTonalButton(onClick = { deptDialog = true }, enabled = vm.items.isEmpty(), modifier = Modifier.widthIn(min = 200.dp)) {
                Text(vm.selectedDeptId)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { clearDialog = true }, enabled = vm.items.isNotEmpty()) {
                Icon(Icons.Default.Delete, null, tint = if (vm.items.isEmpty()) Color.White.copy(alpha = .4f) else Color.White)
            }
        }

        // 掃描列表
        if (vm.items.isEmpty()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                Text(stringResource(R.string.manual_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.manual_guide))
            }
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(vm.items, key = { it.id }) { item ->
                    ListItem(
                        headlineContent = { Text(item.title) },
                        supportingContent = { Text(item.details) },
                        trailingContent = { Icon(Icons.Default.ChevronRight, null) },
                        modifier = Modifier.clickable { selected = item },
                    )
                    HorizontalDivider()
                }
            }
        }

        // 底部操作列：+ 掃描 ｜ 計數 ｜ 分享（短按）/ 上傳（長按）
        Surface(tonalElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { startScan() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Default.AddCircle, null, tint = Color.Red, modifier = Modifier.size(44.dp))
                }
                Spacer(Modifier.weight(1f))
                Text("${stringResource(R.string.count)}: ${vm.items.size}", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Surface(
                    color = Primary, contentColor = Color.White, shape = MaterialTheme.shapes.small,
                    modifier = Modifier.combinedClickable(
                        onClick = { if (vm.items.isEmpty()) toast(ctx, R.string.no_data_download) else shareDialog = true },
                        onLongClick = { if (vm.items.isEmpty()) toast(ctx, R.string.no_data_upload) else uploadDialog = true },
                    )
                ) { Text(stringResource(R.string.share), Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) }
            }
        }
    }

    if (deptDialog) AlertDialog(
        onDismissRequest = { deptDialog = false },
        title = { Text(stringResource(R.string.select_config)) },
        text = {
            LazyColumn {
                items(vm.depts, key = { it.id }) { d ->
                    ListItem(
                        headlineContent = { Text(d.id) },
                        trailingContent = { if (d.id == vm.selectedDeptId) Icon(Icons.Default.CheckCircle, null, tint = Primary) },
                        modifier = Modifier.clickable { vm.selectDept(d.id, clearItems = true); deptDialog = false },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { deptDialog = false }) { Text(stringResource(R.string.cancel)) } },
    )

    selected?.let { item ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(item.title) },
            text = { Text(item.details) },
            confirmButton = { TextButton(onClick = { vm.deleteItem(item); selected = null }) { Text(stringResource(R.string.delete), color = Color.Red) } },
            dismissButton = { TextButton(onClick = { selected = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (clearDialog) ConfirmDialog(
        title = stringResource(R.string.delete_all_confirm),
        body = stringResource(R.string.delete_all_desc, vm.items.size),
        confirm = stringResource(R.string.confirm_clear),
        onConfirm = { vm.clearAll(); clearDialog = false }, onDismiss = { clearDialog = false },
    )

    if (shareDialog) ConfirmDialog(
        title = stringResource(R.string.share),
        body = stringResource(R.string.confirm_share_desc, vm.items.size),
        confirm = stringResource(R.string.share),
        onConfirm = {
            shareDialog = false
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, vm.shareText())
            ctx.startActivity(Intent.createChooser(send, null))
            vm.clearAll()
        },
        onDismiss = { shareDialog = false },
    )

    if (uploadDialog) ConfirmDialog(
        title = stringResource(R.string.confirm_upload),
        body = stringResource(R.string.confirm_upload_desc, vm.items.size) + "\n" + stringResource(R.string.confirm_upload_desc2),
        confirm = stringResource(R.string.confirm_upload),
        onConfirm = { uploadDialog = false; vm.upload() }, onDismiss = { uploadDialog = false },
    )
}

// ───────────────────────── 設定 ─────────────────────────

@Composable
fun SettingsScreen(vm: ScanViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(vm.remoteUrl) }
    var key by remember { mutableStateOf(vm.apiKey) }
    var showKey by remember { mutableStateOf(false) }
    var interval by remember { mutableFloatStateOf(vm.scanInterval.toFloat()) }
    var deptDialog by remember { mutableStateOf(false) }

    val currentItems = vm.depts.find { it.id == vm.selectedDeptId }?.details.orEmpty()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.configuration), style = MaterialTheme.typography.titleLarge)

        OutlinedTextField(url, { url = it }, label = { Text(stringResource(R.string.remote_url)) }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            key, { key = it }, label = { Text("API Key") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { IconButton(onClick = { showKey = !showKey }) { Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, null) } },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.loadRemote(url.trim(), key.trim()) }) {
                Icon(Icons.Default.CloudDownload, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.load_remote))
            }
            OutlinedButton(onClick = {
                scope.launch {
                    runCatching { scanOnce(ctx as Activity, "qrCode") }
                        .onSuccess { if (it.isNullOrBlank()) toast(ctx, R.string.scan_cancelled_or_empty) else vm.importFromQr(it) }
                        .onFailure { toast(ctx, R.string.scan_failed) }
                }
            }) { Icon(Icons.Default.QrCode, null); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.scan_qr_to_load_config)) }
        }

        HorizontalDivider()
        Text("${stringResource(R.string.scan_interval)}: ${interval.toInt()} ms")
        Slider(interval, { interval = it }, valueRange = 200f..3000f, steps = 27,
            onValueChangeFinished = { vm.updateInterval(interval.toInt()); toast(ctx, R.string.saved_interval, interval.toInt()) })

        HorizontalDivider()
        OutlinedButton(onClick = { deptDialog = true }, modifier = Modifier.fillMaxWidth()) {
            Text("${stringResource(R.string.select_config)}: ${vm.selectedDeptId}")
        }
        Text(stringResource(R.string.current_items, currentItems.size), style = MaterialTheme.typography.titleSmall)
        if (currentItems.isEmpty()) Text(stringResource(R.string.no_config_items))
        currentItems.forEach { ListItem(headlineContent = { Text(it.title) }, supportingContent = { Text(it.details) }) }
    }

    if (deptDialog) AlertDialog(
        onDismissRequest = { deptDialog = false },
        title = { Text(stringResource(R.string.select_config)) },
        text = {
            LazyColumn {
                items(vm.depts, key = { it.id }) { d ->
                    ListItem(headlineContent = { Text(d.id) },
                        trailingContent = { if (d.id == vm.selectedDeptId) Icon(Icons.Default.CheckCircle, null, tint = Primary) },
                        modifier = Modifier.clickable { vm.selectDept(d.id, clearItems = false); deptDialog = false })
                }
            }
        },
        confirmButton = { TextButton(onClick = { deptDialog = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

// ───────────────────────── 關於 ─────────────────────────

@Composable
fun AboutScreen() {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.app_description))
        Text("Version ${BuildConfigVersion.NAME}")
        Text("${stringResource(R.string.designer)}: Norman Chan")
    }
}

object BuildConfigVersion { const val NAME = "3.0.0" }

@Composable
private fun ConfirmDialog(title: String, body: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) =
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )

private fun toast(ctx: android.content.Context, res: Int, vararg args: Any) =
    Toast.makeText(ctx, ctx.getString(res, *args), Toast.LENGTH_SHORT).show()
