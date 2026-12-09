package com.superbizz.alarmnote.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.graphics.Color
import com.superbizz.alarmnote.data.model.TaskCategory
import com.superbizz.alarmnote.ui.theme.CodingCyan
import com.superbizz.alarmnote.ui.theme.CreatorPurple
import com.superbizz.alarmnote.ui.theme.PersonalOrange
import com.superbizz.alarmnote.ui.theme.WorkBlue

fun categoryAccentColor(category: TaskCategory): Color {
    return when (category) {
        TaskCategory.WORK -> WorkBlue
        TaskCategory.CREATOR -> CreatorPurple
        TaskCategory.CODING -> CodingCyan
        TaskCategory.PERSONAL -> PersonalOrange
    }
}

fun openExternalUrl(context: Context, rawUrl: String) {
    val clean = rawUrl.trim()
    if (clean.isEmpty()) return
    val url = if (clean.startsWith("http://") || clean.startsWith("https://")) clean else "https://$clean"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}

fun openExactAlarmSettings(context: Context) {
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        runCatching { context.startActivity(intent) }
    }
}

fun openAppDetailsSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.parse("package:${context.packageName}")
    }
    runCatching { context.startActivity(intent) }
}
