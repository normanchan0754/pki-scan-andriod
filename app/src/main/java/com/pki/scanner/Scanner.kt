package com.pki.scanner

import android.app.Activity
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** 取代 zmp-sdk scanQRCode。使用者取消時回傳 null；錯誤時丟出例外。 */
suspend fun scanOnce(activity: Activity, scantype: String): String? {
    val formats = when (scantype) {
        "qrCode" -> intArrayOf(Barcode.FORMAT_QR_CODE)
        "barCode" -> intArrayOf(
            Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_CODE_93,
            Barcode.FORMAT_CODABAR, Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8,
            Barcode.FORMAT_ITF, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
        )
        else -> intArrayOf(Barcode.FORMAT_ALL_FORMATS)
    }
    val options = GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(formats.first(), *formats.drop(1).toIntArray())
        .enableAutoZoom()
        .build()
    val scanner = GmsBarcodeScanning.getClient(activity, options)
    return suspendCancellableCoroutine { cont ->
        scanner.startScan()
            .addOnSuccessListener { if (cont.isActive) cont.resume(it.rawValue) }
            .addOnCanceledListener { if (cont.isActive) cont.resume(null) }
            .addOnFailureListener { if (cont.isActive) cont.resumeWith(Result.failure(it)) }
    }
}
