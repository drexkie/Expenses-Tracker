package com.andrex.expensetracker

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

private const val URL_KOFI = "https://ko-fi.com/drexsouiey"
private const val URL_BUY_ME_A_COFFEE = "https://buymeacoffee.com/drexsouiey"
private const val URL_PAYPAL = "https://www.paypal.me/AndrexJudeJDagolsapo"

private data class QrOption(
    val title: String,
    val fileSlug: String,
    @DrawableRes val resId: Int,
    val hint: String
)

@Composable
internal fun SupportDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var activeQr by remember { mutableStateOf<QrOption?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Support Development") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Expense Tracker is 100% free with no locked features. Optional donations help fund the Google Play Store release and future updates—thank you!",
                    style = MaterialTheme.typography.bodySmall
                )

                HorizontalDivider()
                Text("Online Support", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                Button(
                    onClick = { openExternalUrl(context, URL_KOFI) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Support on Ko-fi")
                }
                OutlinedButton(
                    onClick = { openExternalUrl(context, URL_BUY_ME_A_COFFEE) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Buy Me a Coffee")
                }
                OutlinedButton(
                    onClick = { openExternalUrl(context, URL_PAYPAL) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Donate via PayPal")
                }

                HorizontalDivider()
                Text("Philippines QR (InstaPay)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            activeQr = QrOption(
                                title = "GCash QR",
                                fileSlug = "expense-tracker-gcash-qr.png",
                                resId = R.drawable.qr_gcash,
                                hint = "Scan or save to upload inside GCash / any InstaPay app."
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("GCash QR")
                    }
                    OutlinedButton(
                        onClick = {
                            activeQr = QrOption(
                                title = "MariBank QR",
                                fileSlug = "expense-tracker-maribank-qr.png",
                                resId = R.drawable.qr_maribank,
                                hint = "Scan or save to upload inside MariBank / any InstaPay app."
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("MariBank QR")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )

    activeQr?.let { qr ->
        QrPreviewDialog(qr = qr, onDismiss = { activeQr = null })
    }
}

@Composable
private fun QrPreviewDialog(qr: QrOption, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(qr.title) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = qr.resId),
                        contentDescription = qr.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    )
                }
                Text(
                    text = qr.hint,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { saveQrToGallery(context, qr) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save QR")
                    }
                    OutlinedButton(
                        onClick = { shareQrImage(context, qr) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Share QR")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

private fun openExternalUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: Exception) {
        Toast.makeText(context, "Could not open link.", Toast.LENGTH_SHORT).show()
    }
}

private fun saveQrToGallery(context: Context, qr: QrOption) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        shareQrImage(context, qr)
        return
    }
    try {
        val bitmap = BitmapFactory.decodeResource(context.resources, qr.resId)
            ?: error("Could not load QR image.")
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, qr.fileSlug)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ExpenseTracker")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Unable to create image file.")
        resolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        } ?: error("Unable to write image file.")
        Toast.makeText(context, "${qr.title} saved to Pictures/ExpenseTracker.", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(context, "Save failed: ${e.message ?: "error"}", Toast.LENGTH_SHORT).show()
    }
}

private fun shareQrImage(context: Context, qr: QrOption) {
    try {
        val bitmap = BitmapFactory.decodeResource(context.resources, qr.resId)
            ?: error("Could not load QR image.")
        val file = File(context.cacheDir, qr.fileSlug)
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share ${qr.title}"))
    } catch (e: Exception) {
        Toast.makeText(context, "Share failed: ${e.message ?: "error"}", Toast.LENGTH_SHORT).show()
    }
}
