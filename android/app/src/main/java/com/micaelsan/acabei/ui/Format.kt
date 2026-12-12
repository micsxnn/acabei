package com.micaelsan.acabei.ui

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ptBr: Locale = Locale("pt", "BR")

fun relativeTime(iso: String): String {
    val instant = runCatching { Instant.parse(iso) }.getOrNull() ?: return ""
    val seconds = Duration.between(instant, Instant.now()).seconds.coerceAtLeast(0)
    return when {
        seconds < 45 -> "agora"
        seconds < 3_600 -> "há ${seconds / 60} min"
        seconds < 86_400 -> "há ${seconds / 3_600} h"
        seconds < 172_800 -> "ontem"
        else -> DateTimeFormatter.ofPattern("d MMM", ptBr).format(instant.atZone(ZoneId.systemDefault()))
    }
}

fun dayLabel(iso: String): String {
    val date = runCatching { Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate() }
        .getOrNull() ?: return "—"
    val today = LocalDate.now()
    return when (date) {
        today -> "Hoje"
        today.minusDays(1) -> "Ontem"
        else -> DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", ptBr)
            .format(date)
            .replaceFirstChar { it.titlecase(ptBr) }
    }
}

fun clockTime(iso: String): String {
    val instant = runCatching { Instant.parse(iso) }.getOrNull() ?: return ""
    return DateTimeFormatter.ofPattern("HH:mm", ptBr).format(instant.atZone(ZoneId.systemDefault()))
}

fun fullTime(iso: String): String {
    val instant = runCatching { Instant.parse(iso) }.getOrNull() ?: return ""
    val formatter = DateTimeFormatter.ofPattern("d 'de' MMMM, HH:mm", ptBr)
    return formatter.format(instant.atZone(ZoneId.systemDefault()))
}
