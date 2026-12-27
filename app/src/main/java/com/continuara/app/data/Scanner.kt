package com.continuara.app.data

import android.content.Context
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/** Lee un código de barras. Devuelve el código, nulo si se cancela, o un fallo si no se puede abrir la cámara. */
fun interface Scanner {
    fun scan(context: Context, done: (Result<String?>) -> Unit)
}

/** Lector de Google Play: abre su propia cámara, así que la app no necesita ese permiso. */
val PlayScanner = Scanner { context, done ->
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_EAN_13).enableAutoZoom().build()
    runCatching {
        GmsBarcodeScanning.getClient(context, options).startScan()
            .addOnSuccessListener { done(Result.success(it.rawValue)) }
            .addOnCanceledListener { done(Result.success(null)) }
            .addOnFailureListener { done(Result.failure(it)) }
    }.onFailure { done(Result.failure(it)) }
}
