package com.subbu.ganeshcamera

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * Shares MediaStore photo URIs. No FileProvider is needed: the URIs come from
 * MediaStore and the read grant travels with the intent's ClipData.
 */
object Sharing {
    val WHATSAPP = listOf("com.whatsapp", "com.whatsapp.w4b")
    val GMAIL = listOf("com.google.android.gm")

    private fun intentFor(context: Context, uris: List<Uri>): Intent {
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.type = "image/jpeg"
        intent.clipData = ClipData.newUri(context.contentResolver, "photo", uris[0]).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return intent
    }

    fun shareAny(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val title = if (uris.size == 1) "Share photo" else "Share ${uris.size} photos"
        context.startActivity(Intent.createChooser(intentFor(context, uris), title))
    }

    /** Opens the first installed app from [packages]; falls back to the normal share sheet. */
    fun shareTo(context: Context, uris: List<Uri>, packages: List<String>, appName: String) {
        if (uris.isEmpty()) return
        for (pkg in packages) {
            try {
                context.startActivity(intentFor(context, uris).setPackage(pkg))
                return
            } catch (_: ActivityNotFoundException) {
                // try the next package
            }
        }
        Toast.makeText(context, "$appName is not installed", Toast.LENGTH_SHORT).show()
        shareAny(context, uris)
    }
}
