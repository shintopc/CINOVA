/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 */
package com.shintopc.cinova.torrenthub.util

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.Year
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.util.Locale

object TorrentDateParser {
    private val RelativeTimePattern = Regex(
        """\b(\d+(?:\.\d+)?)\s*(s|sec|secs|second|seconds|m|min|mins|minute|minutes|h|hr|hrs|hour|hours|d|day|days|w|wk|wks|week|weeks|mo|mos|month|months|y|yr|yrs|year|years)\b\s*(ago)?\b""",
        RegexOption.IGNORE_CASE,
    )

    private val DefaultTimeZone get() = ZoneOffset.UTC
    private val DisplayDateFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)

    fun parse(date: String, format: String): Instant? = runCatching {
        val inputFormatter = DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern(format)
            .toFormatter(Locale.ENGLISH)

        try {
            LocalDateTime.parse(date.trim(), inputFormatter).toInstant(DefaultTimeZone)
        } catch (_: DateTimeParseException) {
            LocalDate.parse(date.trim(), inputFormatter)
                .atStartOfDay(DefaultTimeZone)
                .toInstant()
        }
    }.getOrNull()

    fun tryParseRelative(date: String): Instant? {
        val clean = date.removeSuffix("+").trim()
        tryParseSpecialRelative(clean)?.let { return it }

        val matched = RelativeTimePattern.find(clean) ?: return null
        val value = matched.groupValues[1].toDoubleOrNull()?.toLong() ?: return null
        val unit = matched.groupValues[2].lowercase(Locale.ENGLISH)
        val duration = when (unit) {
            "s", "sec", "secs", "second", "seconds" -> Duration.ofSeconds(value)
            "m", "min", "mins", "minute", "minutes" -> Duration.ofMinutes(value)
            "h", "hr", "hrs", "hour", "hours" -> Duration.ofHours(value)
            "d", "day", "days" -> Duration.ofDays(value)
            "w", "wk", "wks", "week", "weeks" -> Duration.ofDays(value * 7L)
            "mo", "mos", "month", "months" -> Duration.ofDays(value * 30L)
            "y", "yr", "yrs", "year", "years" -> Duration.ofDays(value * 365L)
            else -> return null
        }
        return Instant.now().minus(duration)
    }

    fun tryParseSpecialRelative(date: String): Instant? = when (date.lowercase(Locale.ENGLISH)) {
        "today", "just now", "moments ago" -> Instant.now()
        "yesterday" -> LocalDate.now(DefaultTimeZone)
            .minusDays(1L)
            .atStartOfDay(DefaultTimeZone)
            .toInstant()
        "last week" -> Instant.now().minus(Duration.ofDays(7))
        "last month" -> Instant.now().minus(Duration.ofDays(30))
        "last year" -> Instant.now().minus(Duration.ofDays(365))
        else -> null
    }

    fun epochSecondToInstant(second: Long): Instant = Instant.ofEpochSecond(second)

    fun parseIso(date: String): Instant? = runCatching {
        OffsetDateTime.parse(date.trim()).toInstant()
    }.getOrNull()

    fun parseRFC1123(date: String): Instant? = runCatching {
        DateTimeFormatter.RFC_1123_DATE_TIME.parse(date.trim(), Instant::from)
    }.getOrNull()

    fun formatDisplay(instant: Instant?): String? {
        instant ?: return null
        return DisplayDateFormatter.format(instant.atZone(DefaultTimeZone))
    }

    private val russianMonthMap = mapOf(
        "Янв" to "Jan",
        "Фев" to "Feb",
        "Мар" to "Mar",
        "Апр" to "Apr",
        "Май" to "May",
        "Июн" to "Jun",
        "Июл" to "Jul",
        "Авг" to "Aug",
        "Сен" to "Sep",
        "Окт" to "Oct",
        "Ноя" to "Nov",
        "Дек" to "Dec",
    )

    fun tryParseTime(time: String): Instant? = runCatching {
        val timeFormatter = DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("h:m a")
            .toFormatter(Locale.ENGLISH)
        val localTime = LocalTime.parse(time.trim(), timeFormatter)
        LocalDate.now(DefaultTimeZone).atTime(localTime).toInstant(DefaultTimeZone)
    }.getOrNull()

    fun getTodayDate(): Instant =
        LocalDate.now(DefaultTimeZone).atStartOfDay(DefaultTimeZone).toInstant()

    fun getYesterdayDate(): Instant =
        LocalDate.now(DefaultTimeZone).minusDays(1L).atStartOfDay(DefaultTimeZone).toInstant()

    fun getCurrentYear(): Int = Year.now(DefaultTimeZone).value

    fun convertRussianMonthToEnglish(date: String): String {
        val parts = date.trim().split(' ', limit = 3)
        if (parts.size < 3) return date
        val englishMonth = russianMonthMap[parts[1]] ?: parts[1]
        return "${parts[0]} $englishMonth ${parts[2]}"
    }
}
