package eu.kanade.tachiyomi.util.chapter

import eu.kanade.tachiyomi.data.database.models.Chapter
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.isMergedChapter
import java.util.IdentityHashMap
import kotlin.math.floor
import org.nekomanga.domain.chapter.ChapterItem

/** This attempts to create a smart source order used when a manga is merged */
fun reorderChapters(sourceChapters: List<Chapter>): List<Chapter> {
    val chapterNum = comparableChapterNum(sourceChapters)

    // Mangadex and other sources tend to not always include a volume number, so we'll try to
    // interpolate

    // Specials from Weebcentral have null chapter and should go at the end
    var (specials, nonSpecials) = sourceChapters.partition { it.name.startsWith("Special") }
    specials = specials.sortedWith(compareByDescending { getVolumeNum(it) })

    // We can assume the null volume is a positive value, so Vol.0 always come before null volume
    // chapters
    var (zeroVolume, nonZeroVolume) = nonSpecials.partition { getVolumeNum(it) == 0 }
    zeroVolume =
        zeroVolume.sortedWith(
            compareByDescending<Chapter> { chapterNum(it) == null }
                .thenByDescending { chapterNum(it) },
        )

    var (nullVolume, withVolume) = nonZeroVolume.partition { getVolumeNum(it) == null }
    nullVolume =
        nullVolume.sortedWith(
            compareByDescending<Chapter> { chapterNum(it) == null }
                .thenByDescending { chapterNum(it) },
        )
    withVolume =
        withVolume.sortedWith(
            compareByDescending<Chapter> { getVolumeNum(it) }
                .thenByDescending { chapterNum(it) == null }
                .thenByDescending { chapterNum(it) },
        )

    val comp = compareBy<Chapter> { chapterNum(it) != null }.thenBy { chapterNum(it) }
    // If the chapter number resets on volume change,
    // we assume null volume chapters are part of volume 1.
    // This includes volumes with only null chapters.
    val hasVolumeChange =
        withVolume
            .groupBy { getVolumeNum(it) }
            .values
            .windowed(2)
            .any { (a, b) ->
                val first = a.mapNotNull { chapterNum(it) }.minOrNull()
                val second = b.mapNotNull { chapterNum(it) }.maxOrNull()
                first == null ||
                    second == null ||
                    (first < second &&
                        // It's not a volume reset if both are have the same whole part
                        // and at least one is a dot chapter
                        ((first % 1f == 0f && second % 1f == 0f) || floor(first) != floor(second)))
            }
    if (hasVolumeChange || hasFirstSeasonWithoutVolume(nullVolume, withVolume, chapterNum)) {
        val (firstVolume, withVolume) = withVolume.partition { getVolumeNum(it) == 1 }
        return buildList {
            addAll(specials)
            addAll(withVolume)
            addAll(listOf(nullVolume, firstVolume).mergeSorted(comp))
            addAll(zeroVolume)
        }
    }
    // Otherwise, we assume null volume chapters are part of any volume
    return buildList {
        addAll(specials)
        addAll(listOf(nullVolume, withVolume).mergeSorted(comp))
        addAll(zeroVolume)
    }
}

/**
 * Weeb Central gives "S2 - Episode 1" volume 2 and "Episode 1" no volume. Returns true for such
 * seasons. Both lists have a chapter 1 of the same scanlator then. Chapter 1 of another scanlator
 * can be the same chapter.
 */
private fun hasFirstSeasonWithoutVolume(
    nullVolume: List<Chapter>,
    withVolume: List<Chapter>,
    chapterNum: (SChapter) -> Float?,
): Boolean {
    val firstSeason = nullVolume.filter { chapterNum(it) == 1f }.map { it.scanlator }
    return withVolume.none { getVolumeNum(it) == 1 } &&
        withVolume.any { chapterNum(it) == 1f && it.scanlator in firstSeason }
}

// Adapted from https://stackoverflow.com/a/69041133
fun <T> List<List<T>>.mergeSorted(comparator: Comparator<T>): List<T> {
    val iteratorToCurrentValues = map {
        it.reversed().iterator()
    }
        .filter { it.hasNext() }
        .associateWith { it.next() }
        .toMutableMap()

    val c: Comparator<Map.Entry<Iterator<T>, T>> = Comparator.comparing({ it.value }, comparator)

    return sequence {
        while (iteratorToCurrentValues.isNotEmpty()) {
            val smallestEntry = iteratorToCurrentValues.minWithOrNull(c)!!

            yield(smallestEntry.value)

            if (!smallestEntry.key.hasNext()) iteratorToCurrentValues.remove(smallestEntry.key)
            else iteratorToCurrentValues[smallestEntry.key] = smallestEntry.key.next()
        }
    }
        .toList()
        .reversed()
}

fun getChapterNum(chapter: SChapter): Float? {
    return getChapterNumText(chapter)?.toFloat()
}

/**
 * Returns a function that gives the number to compare the chapters of a manga by. It knows only the
 * objects in [chapters].
 *
 * Chapter 5.10 is the tenth part of chapter 5 and comes after 5.9, but as a decimal it is 5.1. So
 * the parts of a chapter that has a tenth part are counted. 5.1 gives 5.001 and 5.10 gives 5.010.
 * This works for up to 999 parts. Other numbers stay decimal, because 5.25 comes before 5.5.
 */
fun comparableChapterNum(chapters: List<SChapter>): (SChapter) -> Float? {
    val countedChapters =
        chapters
            .mapNotNull { getChapterNumText(it) }
            .filter { it.endsWith(".10") }
            .mapTo(HashSet()) { it.toFloat().toInt() }

    // A sort asks for each number many times. The map compares by identity, because equals() of a
    // chapter compares the MangaDex id, which merged chapters do not have.
    val numbers = IdentityHashMap<SChapter, Float?>()
    chapters.associateWithTo(numbers) { chapter ->
        getChapterNumText(chapter)?.let { text ->
            val number = text.toFloat()
            val whole = number.toInt()
            if (whole in countedChapters) {
                whole + (text.substringAfter('.', "").toIntOrNull() ?: 0) / 1000f
            } else {
                number
            }
        }
    }
    return numbers::get
}

/** Returns the number of a chapter as it is written, or null if it has none. */
private fun getChapterNumText(chapter: SChapter): String? {
    return when (chapter.name.contains("oneshot", true) && !chapter.isMergedChapter()) {
        true -> "0"
        false -> {
            val txt = chapter.chapter_txt
            txt.subStringNumberOrNull("Ch.")
                ?: txt.subStringNumberOrNull("Chp.")
                ?: txt.subStringNumberOrNull("Chapter")
                ?: txt.substringBeforeLast(".cbz")
                    .substringBeforeLast(".zip")
                    .split(" - ")
                    .getOrNull(1)
                    ?.numberOrNull()
        }
    }
}

private fun String.subStringNumberOrNull(delimiter: String): String? {
    return this.substringAfter(delimiter)
        .takeWhile { it.isWhitespace() || it.isDigit() || it == '.' }
        .numberOrNull()
}

private fun String.numberOrNull(): String? = takeIf { it.toFloatOrNull() != null }?.trim()

fun getVolumeNum(chapter: SChapter): Int? {
    return chapter.vol.toIntOrNull()
}

fun getVolumeNum(chapter: ChapterItem): Int? {
    return getVolumeNum(chapter.chapter.toDbChapter())
}
