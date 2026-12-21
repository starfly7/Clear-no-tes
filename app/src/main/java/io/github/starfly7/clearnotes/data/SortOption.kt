package io.github.starfly7.clearnotes.data

import java.text.Collator
import java.time.Instant
import java.time.ZoneId

/** The three sort buttons on the notes list. */
enum class SortField { NAME, DATE, TIME }

/** A sort field plus a direction. Tapping a field's button again flips its direction. */
enum class SortOption(val field: SortField) {
    NAME_AZ(SortField.NAME),
    NAME_ZA(SortField.NAME),
    DATE_NEWEST(SortField.DATE),
    DATE_OLDEST(SortField.DATE),
    TIME_NEWEST(SortField.TIME),
    TIME_OLDEST(SortField.TIME);

    fun reversed(): SortOption = when (this) {
        NAME_AZ -> NAME_ZA
        NAME_ZA -> NAME_AZ
        DATE_NEWEST -> DATE_OLDEST
        DATE_OLDEST -> DATE_NEWEST
        TIME_NEWEST -> TIME_OLDEST
        TIME_OLDEST -> TIME_NEWEST
    }

    companion object {
        /** Most recently edited first, like a normal notes app. */
        val DEFAULT = TIME_NEWEST

        fun defaultFor(field: SortField): SortOption = when (field) {
            SortField.NAME -> NAME_AZ
            SortField.DATE -> DATE_NEWEST
            SortField.TIME -> TIME_NEWEST
        }

        fun fromName(name: String?): SortOption = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * Returns the notes ordered by [option]:
 *  - Name: alphabetical, ignoring upper/lower case; untitled notes go last.
 *  - Date: by the day last changed, then by name within a day.
 *  - Time: by the exact moment last changed.
 */
fun List<Note>.sortedFor(option: SortOption): List<Note> = when (option) {
    SortOption.NAME_AZ -> sortedWith(nameComparator(ascending = true))
    SortOption.NAME_ZA -> sortedWith(nameComparator(ascending = false))
    SortOption.DATE_NEWEST ->
        sortedWith(compareByDescending<Note> { it.dayChanged() }.then(nameComparator(ascending = true)))
    SortOption.DATE_OLDEST ->
        sortedWith(compareBy<Note> { it.dayChanged() }.then(nameComparator(ascending = true)))
    SortOption.TIME_NEWEST -> sortedByDescending { it.updatedAt }
    SortOption.TIME_OLDEST -> sortedBy { it.updatedAt }
}

private fun Note.dayChanged(): Long =
    Instant.ofEpochMilli(updatedAt).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

private fun nameComparator(ascending: Boolean): Comparator<Note> {
    val collator = Collator.getInstance().apply { strength = Collator.SECONDARY }
    return Comparator { a, b ->
        val aBlank = a.title.isBlank()
        val bBlank = b.title.isBlank()
        when {
            aBlank && bBlank -> b.updatedAt.compareTo(a.updatedAt)
            aBlank -> 1
            bBlank -> -1
            else -> {
                val byName = collator.compare(a.title.trim(), b.title.trim())
                val ordered = if (ascending) byName else -byName
                if (ordered != 0) ordered else b.updatedAt.compareTo(a.updatedAt)
            }
        }
    }
}
