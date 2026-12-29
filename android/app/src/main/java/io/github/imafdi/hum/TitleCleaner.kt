package io.github.imafdi.hum

/** What a messy YouTube title is really called. */
data class CleanTitle(val name: String, val artist: String, val tag: String? = null)

/**
 * Turns "Channa Mereya - 8K/4K Music Video | Arijit Singh | Ranbir Kapoor" into Channa Mereya by Arijit Singh.
 * Rules, not a music database. Unsure cases fall back to YouTube's own title and channel.
 */
object TitleCleaner {
    const val LONG_TRACK = 20 * 60.0

    fun clean(title: String, channel: String, duration: Double): CleanTitle {
        val by = cleanChannel(channel)
        val tag = tag(title, duration)
        // Fan uploads (slowed, lofi) use emoji as separators. Elsewhere they are decoration.
        val text = buildString {
            title.codePoints().forEach { if (isEmoji(it)) { if (tag != null) append('|') } else appendCodePoint(it) }
        }.replace('｜', '|').replace('\u00a0', ' ')

        var segments = text.split('|').map(::trim).filter { it.isNotEmpty() }
        // Long recordings are talks and mixes. They have a headline, not a song and an artist.
        if (duration >= LONG_TRACK || tag == "Podcast") {
            val name = stripNoise(segments.firstOrNull() ?: title).name
            return CleanTitle(if (name.length > 1) name else title, by, tag)
        }

        val isSeries = segments.firstOrNull()?.contains(series) == true
        if (isSeries) segments.filterNot { it.contains(seriesPart) }.let { if (it.isNotEmpty()) segments = it }
        val first = segments.firstOrNull() ?: return CleanTitle(title, by, tag)

        var name: String
        var artist: String?
        // "Guru Randhawa - Pan India - MV - Bhushan Kumar": what follows the "MV" is credits.
        var parts = first.split(dash).map(::trim).filter { it.isNotEmpty() }
        if (parts.size > 2) parts.drop(1).indexOfFirst(::isNoise).let { if (it >= 0) parts = parts.take(it + 1) }
        val hyphen = first.indexOf('-')
        if (parts.size == 1 && hyphen > 0 && isArtist(first.take(hyphen))) parts = listOf(trim(first.take(hyphen)), trim(first.drop(hyphen + 1)))
        val sides = if (parts.size > 2) listOf(parts[0], parts.drop(1).joinToString(" - ")) else parts

        val split = if (sides.size >= 2) splitDash(sides, by, segments.size > 1) else null
        val colon = first.indexOf(':')
        val singer = if (colon > 0) singers.firstOrNull { matches(first.take(colon), it) } else null
        if (split != null) {
            name = split.first; artist = split.second
        } else if (singer != null) {
            name = stripNoise(first.drop(colon + 1)).name; artist = singer
        } else {
            val stripped = stripNoise(first)
            name = stripped.name; artist = stripped.trailing
        }
        if (artist == null && isSeries && segments.size > 1) artist = stripNoise(segments[1]).name
        if (artist == null && tag != null && segments.size > 1 && isGroup(segments[1])) artist = segments[1]
        if (artist == null && isLabel(by)) singers.filter { text.contains(it, ignoreCase = true) }.take(2).let { if (it.isNotEmpty()) artist = it.joinToString(", ") }

        // "Afghan Jalebi (Video) Lyrics": the leftover isn't a person.
        if (artist?.let { isNoise(it) || it.endsWith(" cover", ignoreCase = true) } == true) artist = null
        name = unshout(name)
        if (name.length <= 1) return CleanTitle(title, by, tag)
        return CleanTitle(name, artist?.let(::unshout)?.ifEmpty { null } ?: by, tag)
    }

    private val series = Regex("^(coke studio|mtv unplugged)", RegexOption.IGNORE_CASE)
    private val seriesPart = Regex("^(coke studio|mtv unplugged|season \\d)", RegexOption.IGNORE_CASE)
    private val dash = Regex("\\s+[-–—:]\\s+|\\s+-(?=\\S)")

    /** "Artist - Song" and "Song - Artist" are both common, so look for evidence of which side is which. */
    private fun splitDash(sides: List<String>, channel: String, hasSegments: Boolean): Pair<String, String?>? {
        val left = stripNoise(sides[0])
        val right = stripNoise(sides[1])
        if (left.name.isEmpty()) return if (right.name.isEmpty()) null else right.name to null
        if (right.name.isEmpty()) return left.name to left.trailing
        val song = left.name to right.name
        val swapped = right.name to left.name
        return when {
            matches(left.name, channel) || isArtist(left.name) -> swapped
            matches(right.name, channel) || isArtist(right.name) || left.removedBracket -> song
            isGroup(left.name) -> swapped
            isGroup(right.name) || singers.any { right.name.contains(it, ignoreCase = true) } -> song
            hasSegments -> song
            else -> swapped
        }
    }

    private fun isGroup(s: String) = s.contains(group)
    private val group = Regex(",| x | & ", RegexOption.IGNORE_CASE)

    private fun matches(name: String, channel: String): Boolean {
        val a = name.lowercase().filter(Char::isLetter)
        val b = channel.lowercase().filter(Char::isLetter)
        return a.length > 2 && b.length > 2 && (b in a || a in b)
    }

    private class Stripped(val name: String, val trailing: String?, val removedBracket: Boolean)

    private val prefix = Regex("^\\s*(full|official|lyrical?|new)?\\s*(video|song|audio|lyrical)\\s*:\\s*", RegexOption.IGNORE_CASE)
    private val hindiNoise = Regex("['\"]?\\s*(पूरा|फुल|ऑफिशियल)?\\s*(वीडियो|ऑडियो)\\s*(गाना|सॉन्ग|सांग)?")
    private val fromFilm = Regex("[(\\[]\\s*from\\b[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)
    private val bracket = Regex("[(\\[]([^)\\]]*)[)\\]]")
    private val feature = Regex("^(ft|feat|with)\\b", RegexOption.IGNORE_CASE)
    private val featured = Regex("[(\\[]?\\s*\\b(ft|feat)\\b\\.?\\s.*$", RegexOption.IGNORE_CASE)

    /** Removes "(Official Video)", "Lyrics", "ft. …". `trailing` is text found after such a bracket: usually the artist. */
    private fun stripNoise(s: String): Stripped {
        var text = s.replace(prefix, "").replace(hindiNoise, "").replace(fromFilm, "")
        var trailing: String? = null
        var removed = false
        while (true) {
            val found = bracket.findAll(text).firstOrNull { isNoise(it.groupValues[1]) } ?: break
            val after = trim(text.substring(found.range.last + 1))
            val before = trim(text.substring(0, found.range.first))
            if (before.isNotEmpty() && after.any(Char::isLetter) && !after.contains(feature) && after[0] !in "([") {
                trailing = trailing ?: after
                text = before
            } else {
                text = if (before.isEmpty()) after else if (after.isEmpty()) before else "$before $after"
            }
            removed = true
        }
        text = text.replace(featured, "")
        // Loose trailing words, but only with proof: "Love Song" stays, "Aashiqui Lyrics" doesn't.
        var words = text.split(' ').filter { it.isNotEmpty() }
        val tail = words.reversed().takeWhile(::isNoise)
        if (tail.any { it.lowercase().trim { c -> !c.isLetterOrDigit() } in strongNoise }) words = words.dropLast(tail.size)
        return Stripped(trim(words.joinToString(" ")), trailing?.let(::trim), removed)
    }

    private fun isNoise(s: String) = s.lowercase().split(notWord).filter { it.isNotEmpty() }
        .all { it in strongNoise || it in weakNoise || it.toIntOrNull() != null }

    // Vowel signs belong to words in Indian scripts, so Java's \W would cut them up.
    private val notWord = Regex("[^\\p{L}\\p{M}\\p{N}]+")

    private val strongNoise = setOf("official", "video", "audio", "lyric", "lyrics", "lyrical", "visualizer", "visualiser",
        "4k", "8k", "hd", "hq", "eclipsa", "mv", "remaster", "remastered")
    private val weakNoise = setOf("music", "full", "song", "songs", "version", "new", "latest", "original", "with", "and", "dolby", "atmos",
        "slowed", "reverb", "live", "remix", "lofi", "lo", "fi", "acoustic", "cover", "karaoke", "unplugged",
        "high", "quality", "exclusive", "out", "now", "jukebox", "mashup", "track", "film", "movie", "3d", "8d")

    private fun rx(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)
    private val podcast = rx("podcast|\\bep(isode)?\\.?\\s?#?\\d+|\\binterview\\b")
    private val mix = rx("\\bmix\\b|jukebox|non-?\\s?stop|playlist|\\bsongs\\b")
    private val tags = listOf("Slowed" to rx("\\bslowed\\b"), "Lofi" to rx("\\blo-?fi\\b"), "Remix" to rx("\\bremix\\b"), "Mashup" to rx("\\bmashup\\b"),
        "Karaoke" to rx("\\bkaraoke\\b|\\binstrumental\\b"), "Acoustic" to rx("\\bacoustic\\b|\\bunplugged\\b"),
        "Live" to rx("[(\\[]\\s*live\\b|\\blive (at|in|from|performance|session)\\b|- live\\b"),
        "Cover" to rx("[(\\[][^)\\]]*\\bcover\\b|\\bcover by\\b"))

    fun tag(title: String, duration: Double): String? {
        if (duration > 8 * 60 && title.contains(podcast)) return "Podcast"
        tags.firstOrNull { title.contains(it.second) }?.let { return it.first }
        return if (duration >= LONG_TRACK && title.contains(mix)) "Mix" else null
    }

    private val channelNoise = rx("\\s+and \\d+ more$|\\s+-\\s+topic$|\\s*vevo$")
    fun cleanChannel(s: String): String {
        val name = trim(s.replace(channelNoise, ""))
        // "Anuv Jain and Sony Music India"
        val and = name.lastIndexOf(" and ")
        if (and > 0 && isLabel(name.substring(and + 5))) return name.take(and)
        return name.ifEmpty { s }
    }

    private val label = rx("series|records?\\b|music\\b|saregama|\\btips\\b|\\byrf\\b|films?\\b|productions?\\b|entertainment|studios?\\b|company|lyri|lofi|official")
    fun isLabel(channel: String) = channel.contains(label)

    private fun unshout(s: String): String {
        val letters = s.filter(Char::isLetter)
        if (letters.length <= 4 || letters != letters.uppercase() || letters == letters.lowercase()) return s
        return s.lowercase().split(' ').joinToString(" ") { word ->
            val at = word.indexOfFirst(Char::isLetter)
            if (at < 0) word else word.take(at) + word[at].uppercase() + word.drop(at + 1)
        }
    }

    private val spaces = Regex("\\s+")
    private fun trim(s: String): String {
        val text = s.replace(spaces, " ").trim { it.isWhitespace() || it in "-–—|:,•♫♪\"“”~_" }
        // Quotes around the whole title go; the one in "Rockin'" stays.
        return if (text.length > 2 && text.startsWith('\'') && text.endsWith('\'')) text.drop(1).dropLast(1) else text
    }

    private fun isEmoji(c: Int) = c == 0xFE0F || c in 0x1F000..0x1FAFF || c in 0x2600..0x27BF || c in 0x2B00..0x2BFF

    // Film labels upload most Hindi and Punjabi songs, so the channel doesn't say who sings.
    private val singers = listOf("Arijit Singh", "Shreya Ghoshal", "Atif Aslam", "Sonu Nigam", "Jubin Nautiyal", "Neha Kakkar", "Badshah",
        "Diljit Dosanjh", "Karan Aujla", "AP Dhillon", "Armaan Malik", "Darshan Raval", "Sunidhi Chauhan", "Rahat Fateh Ali Khan",
        "Kishore Kumar", "Lata Mangeshkar", "Mohammed Rafi", "Asha Bhosle", "Udit Narayan", "Alka Yagnik", "Kumar Sanu", "Mohit Chauhan",
        "A.R. Rahman", "A. R. Rahman", "Honey Singh", "Sidhu Moose Wala", "Vishal Mishra", "Anirudh Ravichander", "Sachin-Jigar", "Jasleen Royal",
        "B Praak", "Guru Randhawa", "Amrinder Gill", "Satinder Sartaaj", "Farhan Saeed", "Shankar Mahadevan", "Palak Muchhal", "Madhubanti")
    private val artists by lazy { (singers + ArtistGuide.groups.values.flatten().flatten()).map(String::key).toSet() }
    private fun isArtist(name: String) = name.key() in artists
}
