package com.pki.scanner

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class UiMsg(@StringRes val res: Int, val args: List<Any> = emptyList(), val raw: String? = null)

class ScanViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)

    val items = mutableStateListOf<ItemData>()
    var depts by mutableStateOf<List<DeptItem>>(emptyList()); private set
    var selectedDeptId by mutableStateOf(DEFAULT_DEPT_ID); private set
    var config by mutableStateOf(DEFAULT_DEPT_CONFIG); private set
    var remoteUrl by mutableStateOf(store.remoteUrl); private set
    var apiKey by mutableStateOf(store.apiKey); private set
    var scanInterval by mutableStateOf(store.scanInterval); private set
    var busy by mutableStateOf(false); private set

    /** 下載連結（上傳成功後伺服器回傳），由 UI 開啟瀏覽器 */
    val openUrl = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val messages = MutableSharedFlow<UiMsg>(extraBufferCapacity = 8)
    private fun msg(@StringRes r: Int, vararg a: Any) { messages.tryEmit(UiMsg(r, a.toList())) }

    init {
        items.addAll(store.items)
        var list = store.depts
        if (list.isEmpty()) {
            list = listOf(DeptItem(DEFAULT_DEPT_ID, emptyList()))
            store.depts = list
        }
        depts = list
        val saved = store.selectedDeptId
        selectedDeptId = if (list.any { it.id == saved }) saved else list.first().id
        store.selectedDeptId = selectedDeptId
        syncConfig()
    }

    private fun syncConfig() {
        val dept = depts.find { it.id == selectedDeptId }
        config = if (dept == null || dept.details.isEmpty()) DEFAULT_DEPT_CONFIG
                 else convertItemsToConfig(dept.details) ?: DEFAULT_DEPT_CONFIG
    }

    private fun saveItems() { store.items = items.toList() }

    fun selectDept(id: String, clearItems: Boolean) {
        selectedDeptId = id
        store.selectedDeptId = id
        syncConfig()
        if (clearItems) { items.clear(); saveItems() }
        msg(R.string.switch_dept, id)
    }

    // ───────── 掃描 ─────────

    /** 處理一筆掃描內容；回傳 false 代表被拒絕（缺少特定字元或重複） */
    fun addScan(content: String): Boolean {
        val clean = content.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return false
        val c = config
        if (c.specialChar.isNotEmpty() && !clean.contains(c.specialChar)) {
            msg(R.string.invalid_content_missing_special_char); return false
        }
        if (c.deleteDuplicates && items.any { it.original == clean }) {
            msg(R.string.duplicate_ignored); return false
        }
        val parts = splitParts(clean, c.splitChar)
        val title = if (c.splitChar.isEmpty())
            SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.getDefault()).format(Date())
        else "${parts.getOrNull(c.keyPosition) ?: "N/A"}      ${parts.getOrNull(c.qtyPosition) ?: "N/A"}"
        val details = c.infoPositions.mapNotNull { parts.getOrNull(it) }.filter { it.isNotEmpty() }
            .joinToString(" ").ifEmpty { clean }
        items.add(0, ItemData(System.currentTimeMillis(), title, details, clean))
        saveItems()
        return true
    }

    fun deleteItem(item: ItemData) { items.removeAll { it.id == item.id }; saveItems(); msg(R.string.delete_item) }
    fun clearAll() { items.clear(); saveItems() }

    fun shareText(): String =
        items.mapIndexed { i, it -> "${i + 1}. ${it.title} | ${it.details}" }.joinToString("\n")

    // ───────── 上傳（multipart/form-data，與原版欄位相同） ─────────

    fun upload() {
        if (items.isEmpty()) { msg(R.string.no_data_upload); return }
        val c = config
        val key = c.apiSecretKey?.trim().orEmpty().ifEmpty { apiKey.trim() }
        val user = c.username.ifEmpty { "USERNAME" }
        val process = c.process.ifEmpty { "PROCESS" }
        val dept = selectedDeptId
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "$dept-$user-$ts.csv"
        fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        val csv = buildString {
            append("SOURCE,PROCESS,DEPT,USERNAME,KEY,raw\n")
            items.forEach {
                val parts = splitParts(it.original, c.splitChar.ifEmpty { "|" })
                append(listOf(fileName, process, dept, user, parts.getOrNull(c.keyPosition).orEmpty(), it.original)
                    .joinToString(",") { v -> q(v) }).append("\n")
            }
        }
        busy = true
        msg(R.string.uploading)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { postMultipart(c.server, key, fileName, csv, mapOf("DeptId" to dept, "userId" to user, "process" to process)) }
            }
            busy = false
            result.onSuccess { (code, body) ->
                if (code in 200..299) {
                    msg(R.string.upload_success, fileName)
                    val json = runCatching { JSONObject(body) }.getOrNull()
                    val dl = json?.optString("download_url").orEmpty().ifEmpty { json?.optString("url").orEmpty() }
                    if (dl.startsWith("http")) openUrl.tryEmit(dl)
                    clearAll()
                } else msg(R.string.upload_failed, "$code ${body.take(50)}")
            }.onFailure { msg(R.string.upload_failed, it.message ?: "network") }
        }
    }

    private fun postMultipart(url: String, key: String, fileName: String, csv: String, fields: Map<String, String>): Pair<Int, String> {
        val boundary = "----PKI${System.currentTimeMillis()}"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 15000; readTimeout = 30000
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            if (key.isNotEmpty()) setRequestProperty("Authorization", "Bearer $key")
        }
        DataOutputStream(conn.outputStream).use { out ->
            fun w(s: String) = out.write(s.toByteArray(Charsets.UTF_8))
            fields.forEach { (k, v) -> w("--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n") }
            w("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$fileName\"\r\n")
            w("Content-Type: text/csv; charset=utf-8\r\n\r\n$csv\r\n--$boundary--\r\n")
        }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        conn.disconnect()
        return code to body
    }

    // ───────── 部門設定載入 ─────────

    private fun applyDepts(list: List<DeptItem>) {
        val merged = list.toMutableList()
        if (merged.none { it.id == DEFAULT_DEPT_ID }) depts.find { it.id == DEFAULT_DEPT_ID }?.let { merged.add(it) }
        depts = merged
        store.depts = merged
        selectedDeptId = if (merged.any { it.id == selectedDeptId }) selectedDeptId else merged.first().id
        store.selectedDeptId = selectedDeptId
        syncConfig()
        msg(R.string.loaded_departments, list.size)
    }

    fun importFromQr(content: String) {
        runCatching { parseDeptJson(content.trim()) }
            .onSuccess { applyDepts(it) }
            .onFailure { msg(R.string.load_failed, it.message ?: "invalid JSON") }
    }

    fun loadRemote(url: String, key: String) {
        if (url.isBlank()) { msg(R.string.url_cannot_empty); return }
        remoteUrl = url; apiKey = key; store.remoteUrl = url; store.apiKey = key
        busy = true
        msg(R.string.loading_config)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val sep = if (url.contains("?")) "&" else "?"
                    val conn = (URL("$url${sep}t=${System.currentTimeMillis()}").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000; readTimeout = 30000
                        setRequestProperty("Accept", "application/json")
                        if (key.isNotEmpty()) setRequestProperty("Authorization", "Bearer $key")
                    }
                    val code = conn.responseCode
                    when (code) {
                        401 -> error("Invalid API key")
                        404 -> error("data.json not found")
                        !in 200..299 -> error("HTTP $code")
                    }
                    conn.inputStream.bufferedReader().use { it.readText() }
                }.mapCatching { parseDeptJson(it).also { l -> require(l.isNotEmpty()) { "Invalid data" } } }
            }
            busy = false
            result.onSuccess { applyDepts(it) }.onFailure { msg(R.string.load_failed, it.message ?: "network") }
        }
    }

    fun updateInterval(ms: Int) { scanInterval = ms; store.scanInterval = ms }
}
