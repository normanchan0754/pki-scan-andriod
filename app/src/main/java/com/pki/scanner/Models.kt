package com.pki.scanner

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 掃描結果（對應原 Zalo 版的 ItemData） */
data class ItemData(val id: Long, val title: String, val details: String, val original: String = "")

/** 部門：id + 一組設定項目（title / details） */
data class DeptItem(val id: String, val details: List<ItemData>)

/** 部門掃描規則 */
data class DeptConfig(
    val splitChar: String = "",
    val specialChar: String = "",
    val keyPosition: Int = 0,
    val qtyPosition: Int = 1,
    val infoPositions: List<Int> = emptyList(),
    val server: String = "",
    val username: String = "",
    val scantype: String = "qrCode",
    val process: String = "UNKNOWN",
    val apiSecretKey: String? = null,
    val deleteDuplicates: Boolean = false,
)

const val DEFAULT_DEPT_ID = "DEFAULT_DEPT"

val DEFAULT_DEPT_CONFIG = DeptConfig(
    keyPosition = 0, qtyPosition = 1, infoPositions = listOf(2, 3),
    server = "https://httpbin.org/post", username = "guest", process = "TEST",
)

/** 由部門設定項目解析出 DeptConfig（title 不分大小寫），與原 convertItemsToConfig 相同規則 */
fun convertItemsToConfig(items: List<ItemData>): DeptConfig? = try {
    fun get(title: String) =
        items.firstOrNull { it.title.equals(title, ignoreCase = true) }?.details?.trim().orEmpty()
    fun int(s: String, fb: Int) = s.trim().toIntOrNull() ?: fb
    val dup = get("deleteDuplicates")
    DeptConfig(
        splitChar = get("splitChar"),
        specialChar = get("specialChar"),
        keyPosition = int(get("Key Position"), 0),
        qtyPosition = int(get("QTY Position"), 1),
        infoPositions = get("Info").split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it >= 0 },
        server = get("SERVER"),
        username = get("USERNAME"),
        scantype = get("scantype").ifEmpty { "qrCode" },
        process = get("Process").ifEmpty { "UNKNOWN" },
        apiSecretKey = get("apiSecretKey").ifEmpty { get("APIKEY") }.ifEmpty { null },
        deleteDuplicates = dup == "true" || dup == "1",
    )
} catch (e: Exception) { null }

fun splitParts(content: String, splitChar: String): List<String> =
    if (splitChar.isEmpty()) listOf(content) else content.split(splitChar)

// ───────── JSON 轉換 ─────────

fun ItemData.toJson() = JSONObject().put("id", id).put("title", title).put("details", details).put("original", original)

fun itemFromJson(o: JSONObject, fallbackId: Long) = ItemData(
    id = o.optLong("id", fallbackId),
    title = o.optString("title"),
    details = o.optString("details"),
    original = o.optString("original"),
)

fun JSONArray.toItems(): List<ItemData> = (0 until length()).map { itemFromJson(getJSONObject(it), it.toLong() + 1) }

fun List<ItemData>.toJsonArray() = JSONArray().also { a -> forEach { a.put(it.toJson()) } }

fun List<DeptItem>.deptsToJson() = JSONArray().also { a ->
    forEach { a.put(JSONObject().put("id", it.id).put("details", it.details.toJsonArray())) }
}

fun JSONArray.toDepts(): List<DeptItem> = (0 until length()).map {
    val o = getJSONObject(it)
    DeptItem(o.getString("id"), o.optJSONArray("details")?.toItems() ?: emptyList())
}

/**
 * 解析部門設定 JSON。支援兩種格式：
 *  新格式 { "depts": [...], "common": [...] }
 *  舊格式 { "barcodeDept": [ { id, details } ] }
 */
fun parseDeptJson(text: String): List<DeptItem> {
    val root = JSONObject(text)
    root.optJSONArray("depts")?.let { depts ->
        val common = root.optJSONArray("common")?.toItems() ?: emptyList()
        return (0 until depts.length()).map { i ->
            val deptId = depts.getString(i)
            val base = listOf(
                ItemData(1, "Department", deptId),
                ItemData(2, "Remark", deptId),
                ItemData(3, "USERNAME", deptId),
            )
            DeptItem(deptId, base + common.mapIndexed { idx, it -> it.copy(id = if (it.id > 0) it.id else idx + 4L) })
        }
    }
    root.optJSONArray("barcodeDept")?.let { return it.toDepts() }
    throw IllegalArgumentException("Unsupported format: missing depts / barcodeDept")
}

// ───────── 本機儲存（取代 zmp-sdk getStorage / setStorage） ─────────

class Store(context: Context) {
    private val sp = context.getSharedPreferences("pki_scanner", Context.MODE_PRIVATE)

    var items: List<ItemData>
        get() = runCatching { JSONArray(sp.getString("items", "[]")).toItems() }.getOrDefault(emptyList())
        set(v) = sp.edit().putString("items", v.toJsonArray().toString()).apply()

    var depts: List<DeptItem>
        get() = runCatching { JSONArray(sp.getString("depts", "[]")).toDepts() }.getOrDefault(emptyList())
        set(v) = sp.edit().putString("depts", v.deptsToJson().toString()).apply()

    var selectedDeptId: String
        get() = sp.getString("selected_dept_id", "").orEmpty()
        set(v) = sp.edit().putString("selected_dept_id", v).apply()

    var remoteUrl: String
        get() = sp.getString("remote_url", "https://pkiqrcode-one.vercel.app/api/getconfig?file=data.json").orEmpty()
        set(v) = sp.edit().putString("remote_url", v).apply()

    /** 不再在程式碼中寫死預設金鑰，由使用者在設定頁輸入 */
    var apiKey: String
        get() = sp.getString("api_key", "").orEmpty()
        set(v) = sp.edit().putString("api_key", v).apply()

    var scanInterval: Int
        get() = sp.getInt("scan_interval", 800)
        set(v) = sp.edit().putInt("scan_interval", v).apply()
}
