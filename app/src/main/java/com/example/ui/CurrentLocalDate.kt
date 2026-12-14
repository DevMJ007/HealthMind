package com.example.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Keeps date based dashboards current when the app remains open across local midnight. */
@Composable
fun rememberCurrentLocalDate(): LocalDate = produceState(
    initialValue = LocalDate.now(ZoneId.systemDefault())
) {
    while (true) {
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(zone)
        val waitMillis = Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1_000L)
        delay(waitMillis)
        value = LocalDate.now(ZoneId.systemDefault())
    }
}.value
