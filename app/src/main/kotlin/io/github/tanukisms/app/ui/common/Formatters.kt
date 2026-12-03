package io.github.tanukisms.app.ui.common

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())

fun formatTimestamp(ms: Long): String {
    if (ms <= 0L) return "--"
    return timeFormat.format(Date(ms))
}
