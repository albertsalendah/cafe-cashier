package com.albertsalendah.cafecashier.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

// Where the camera app writes a receipt photo: one temporary file in cacheDir/camera, shared through the
// FileProvider. It is copied into app storage (downscaled) and deleted straight after. The app has no
// camera permission: it only asks the phone's camera app to take the picture.

fun receiptCameraFile(context: Context): File =
    File(File(context.cacheDir, "camera").apply { mkdirs() }, "receipt.jpg")

fun receiptCameraUri(context: Context): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", receiptCameraFile(context))
