package com.auraledger.autobook.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 内存级实时捕获雷达日志（仅保存在运行内存中，最多保留最近 30 条，绝不落盘或联网）
 * 方便用户在「双擎中枢」直观看到淘宝/NFC/微信/支付宝的每一次识别过程
 */
object DiagnosticLogStore {

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private var lastIdenticalSummary = ""

    fun log(tag: String, message: String) {
        val summaryKey = "$tag|$message"
        synchronized(this) {
            if (summaryKey == lastIdenticalSummary) return
            lastIdenticalSummary = summaryKey

            val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            val entry = "[$time] $tag · $message"
            val updated = (listOf(entry) + _logs.value).take(30)
            _logs.value = updated
        }
    }

    fun clear() {
        synchronized(this) {
            lastIdenticalSummary = ""
            _logs.value = emptyList()
        }
    }
}
