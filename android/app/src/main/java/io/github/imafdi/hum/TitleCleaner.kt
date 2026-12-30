package io.github.imafdi.hum

/** What a messy YouTube title is really called. */
data class CleanTitle(
    val name: String,
    val artist: String,
    val tag: String? = null,
    /** Spoken recordings. YouTube has no mixes for them, and they say nothing about taste in music. */
    val isSpoken: Boolean = false,
)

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
        }.replace('｜', '|').replace('\u00a0', ' ').let { if ('@' in title) it else it.replace('_', ' ') }.replace(hashtag, "").replace(sharpVideo, " ")

        var segments = text.split('|').map(::trim).filter { it.isNotEmpty() }
        if (isSpoken(title, segments)) return spoken(segments, title, by, tag)
        // Long recordings are talks and mixes. They have a headline, not a song and an artist.
        if (duration >= LONG_TRACK || tag == "Podcast") {
            val headline = segments.firstOrNull() ?: title
            val sides = pieces(headline)
            val name = if (sides.size == 2 && isNoise(sides[1])) sides[0] else stripNoise(headline).name
            return CleanTitle(if (name.length > 1) name else title, by, tag)
        }

        val isSeries = segments.any { it.contains(series) }
        if (isSeries) segments.filterNot { it.contains(seriesPart) }.let { if (it.isNotEmpty()) segments = it }
        var first = segments.firstOrNull() ?: return CleanTitle(title, by, tag)

        var name: String
        var artist: String?
        // "Guru Randhawa - Pan India - MV - Bhushan Kumar": what follows the "MV" is credits.
        var parts = pieces(first)
        if (parts.size > 2) parts.drop(1).indexOfFirst(::isNoise).let { if (it >= 0) parts = parts.take(it + 1) }
        if (parts.size == 1 && first.contains(dash)) first = parts[0]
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
        if (artist == null && tag != null && tag != "Mashup" && segments.size > 1 && isGroup(segments[1])) artist = segments[1]
        if (artist?.contains(songWord) == true) artist = null
        // A label's "Shayad - Love Aaj Kal | … | Arijit Singh": the film or an actor stands where the singer is expected.
        val isUnsure = artist?.let { found -> !isGroup(found) && singers.none { found.contains(it, ignoreCase = true) } && !isArtist(found) } ?: true
        if (isUnsure && isLabel(by)) {
            val known = singers.filter { text.contains(it, ignoreCase = true) }.take(2)
            if (known.isNotEmpty()) artist = known.joinToString(", ")
            // "Khaab | Akhil | Parmish Verma | Punjabi Song 2025": Punjabi labels name the singer second.
            else if (artist == null && segments.size > 2 && text.contains(punjabi) && segments[1].length < 40 && !segments[1].contains(notSinger)) artist = segments[1]
        }

        // "Afghan Jalebi (Video) Lyrics": the leftover isn't a person.
        if (artist?.let { isNoise(it) || it.endsWith(" cover", ignoreCase = true) } == true) artist = null
        name = unshout(name)
        if (name.length <= 1) return CleanTitle(title, by, tag)
        return CleanTitle(name, artist?.let(::unshout)?.ifEmpty { null } ?: by, tag)
    }

    private fun pieces(s: String) = s.split(dash).map(::trim).filter { it.isNotEmpty() }
    private val hashtag = Regex("#\\p{L}[\\p{L}\\p{M}\\p{N}_]*")
    private val sharpVideo = rx("\\s(8k/4k|4k|8k)\\s+(full\\s+)?(music\\s+)?video\\b[^|(\\-:]*")
    private val songWord = rx("\\b(songs?|lofi|video|audio)\\b")
    private val songs = rx("\\bsongs?\\b")
    private val producer = rx("\\bprod\\b")
    private val punjabi = rx("punjabi songs?\\b")
    private val notSinger = rx("punjabi|\\bsongs?\\b|\\d")

    // Spoken recordings

    // Written out, because Java and Android name scripts differently. ﷺ and ﷻ are left out on purpose: they are never removed.
    private const val ARABIC = "\u0600-\u06FF\u0750-\u077F\u08A0-\u08FF\uFB50-\uFDF9\uFDFC-\uFDFF\uFE70-\uFEFC"
    private const val HONORIFIC = "sheikh|shaykh|shaikh|shk|sh\\.|qari|maulana|molana|mufti|hafiz|allama|ustadha?|ustadah|shiakh|shekh|shaih"
    private val topic = rx("\\b(qur'?a+n|sura[ht]?|tafs[ei]+r|tilawat|hadees|hadith|khutbah?|sermon|lecture|audiobook)\\b|سورة|القرآن|تفسير")
    private val surah = rx("\\bsura[ht]?\\b|سورة")
    private val surahNumber = rx("sura[ht]?\\W*\\d+$")
    private val description = rx("\\d|voice|recitation|beautiful|translat")
    private val translation = rx("[\\s\\-–—:(\\[]*\\b(with|in)\\s+(\\w+\\s+(and|&)\\s+)?(english|urdu|hindi|arabic|bangla|bengali)\\s+(translations?|subtitles?|tarjuma)\\b.*$")
    private val number = rx("^\\(?(dars|part|pt|lecture|lec|episode|ep|class|lesson|day|juz|para|chapter|session|bayan)\\W*\\d+")
    private val afterName = rx("\\s+(-|\\||\\(|\\[|\\d|mp[34]|hafi[zd]|tafs|qur|sura|emotional|bayan|explan|full|speech|for\\b|from\\b|in\\b|k[aei]\\b|kay\\b).*$")

    private val leadOut = rx("\\s+(by|[-–—:]+)$")
    private val blessing = rx("\\s+hafi[zd].*$")
    private val date = Regex("\\s*(\\d{1,2}[/.]\\d{1,2}[/.]\\d{2,4}|\\d{1,2} \\d{1,2} \\d{4})\\s*$")

    private class Speaker(titles: String) {
        /** Without a sign in between, only capitalised words up to the end are a name. */
        val loose = Regex("^(\\S+\\s+\\S.*?)\\s+((?i:$titles)\\.?(?:\\s+(?:\\p{Lu}[\\p{L}\\p{M}'’.\\-]*|ul|ur|al|bin|ibn|ud|un)){2,8})$")
        val inHeadline = rx("(?:\\bby\\s+|[$ARABIC)]\\s*|\\s[-–—:]+\\s*)((?:$titles)\\.?\\s+\\p{L}.*)$")
        val inPiece = rx("(?:^\\W*(?:by\\s+)?|\\bby\\s+|[$ARABIC)]\\s*|\\s[-–—:]+\\s*)((?:$titles)\\.?\\s+\\p{L}.*)$")
    }
    private val anySpeaker = Speaker(HONORIFIC)
    /** "Dr", "Ustad" and "Imam" only count next to a religious topic. There are musicians called Dr and Ustad. */
    private val topicSpeaker = Speaker("$HONORIFIC|ustad|dr\\.?|imam")

    /** Where a speaker's name can stand: at the start of a piece, after "by" or a dash, or after Arabic text. Not in the middle of a sentence. */
    private fun speaker(s: String, isFirst: Boolean, kind: Speaker = anySpeaker): Pair<String, String>? {
        if (isFirst) kind.loose.find(s)?.let { return trim(it.groupValues[1].replace(leadOut, "")) to unshout(trim(it.groupValues[2].replace(blessing, ""))) }
        val found = (if (isFirst) kind.inHeadline else kind.inPiece).find(s) ?: return null
        val name = trim(latin(found.groupValues[1]).replace(afterName, ""))
        if (name.split(' ').size !in 2..7) return null
        val first = found.value.first()
        return trim(s.take(found.range.first) + if (first == ')' || first in '\u0600'..'\u06FF') first else "") to unshout(name)
    }

    private fun isSpoken(title: String, segments: List<String>) =
        title.contains(topic) || segments.withIndex().any { (i, s) -> speaker(s.replace(date, ""), i == 0) != null }

    /** A spoken recording has a headline, often a number, and a speaker. */
    private fun spoken(all: List<String>, title: String, channel: String, tag: String?): CleanTitle {
        // What it comes with isn't its name.
        val segments = all.map { trim(it.replace(date, "").replace(translation, "")) }.filter { it.isNotEmpty() }
        var headline = segments.firstOrNull() ?: return CleanTitle(title, channel, tag, isSpoken = true)
        var person: String? = null
        val sides = pieces(headline)
        if (sides.size == 2 && sides[0].contains(surah) != sides[1].contains(surah) && !(sides[0].contains(topic) && sides[1].contains(topic))) {
            // "Speaker - Chapter": the side with the chapter is the name.
            val (name, other) = if (sides[0].contains(surah)) sides[0] to sides[1] else sides[1] to sides[0]
            // "Chapter 1 - The Opening": only a number, so the rest belongs to the name.
            if (!name.contains(surahNumber) && other.split(' ').size <= 5 && !isNoise(other) && !other.contains(description)) { headline = name; person = other }
        }
        val kind = if (title.contains(topic)) topicSpeaker else anySpeaker
        for (i in segments.indices) {
            if (person != null) break
            val (before, name) = speaker(if (i == 0) headline else segments[i], i == 0, kind) ?: continue
            person = name
            if (i == 0) headline = before
        }
        var name = if (headline.contains(surah)) latin(headline) else headline
        if (name.length <= 1) return CleanTitle(title, channel, tag, isSpoken = true)
        segments.drop(1).firstNotNullOfOrNull { number.find(it) }?.let { name += ", " + it.value }
        return CleanTitle(unshout(name), person ?: channel, tag, isSpoken = true)
    }

    private val otherScripts = Regex("[${ARABIC}\u0900-\u097F]+")
    private val emptyBrackets = Regex("\\(\\s*\\)|\\[\\s*\\]")
    /** A title in two scripts says it twice. Both don't fit on a phone, and the full title is in the menu. */
    private fun latin(s: String): String {
        val short = trim(s.replace(otherScripts, " ").replace(emptyBrackets, ""))
        return if (short.count(Char::isLetter) > 3) short else s
    }

    // A whole list

    private val notPerson = rx("${topic.pattern}|\\d|\\b(songs?|music|naat|playlist|hits|video)\\b")
    private val head = Regex(" / | \\| | [-–—:] ")

    /** In a playlist, what repeats in many titles isn't the name. What changes is. */
    fun clean(list: List<Track>): List<CleanTitle> {
        val result = list.map { clean(it.title, it.artist, it.duration) }.toMutableList()
        if (list.size < 5) return result
        fun parts(title: String) = title.split('|').flatMap { it.split(dash) }.map(::trim).filter { it.length > 3 }
        val seen = HashMap<String, MutableSet<String>>()
        list.forEach { track -> parts(track.title).forEach { seen.getOrPut(it.key()) { mutableSetOf() }.add(track.title) } }
        fun repeats(s: String) = (seen[s.key()]?.size ?: 0) >= 3
        list.forEachIndexed { i, track ->
            val clean = result[i]
            if (isLabel(track.artist) || clean.tag == "Mix") return@forEachIndexed
            val own = parts(track.title)
            if (repeats(clean.name) && !repeats(clean.artist) && own.firstOrNull()?.key() == clean.artist.key()) {
                result[i] = clean.copy(name = clean.artist, artist = clean.name)
            } else if (clean.artist == cleanChannel(track.artist) && own.size > 1) {
                val last = own.last()
                if (repeats(last) && last.split(' ').size in 2..5 && !isNoise(last) && !last.contains(notPerson) && last.key() != clean.name.key()) result[i] = clean.copy(artist = last)
            }
        }
        // "Name of the series / Chapter 1 - …" on all of them: only what follows tells them apart.
        list.indices.groupBy { list[it].artist }.values.filter { it.size >= 5 }.forEach { group ->
            group.groupBy { i -> head.find(result[i].name)?.let { result[i].name.take(it.range.last + 1) }.orEmpty() }.forEach { (start, items) ->
                if (start.isEmpty() || items.size * 5 < group.size * 4 || start.trim().split(' ').size < 3) return@forEach
                items.forEach { i -> result[i].name.drop(start.length).let { if (it.count(Char::isLetter) > 3) result[i] = result[i].copy(name = it) } }
            }
        }
        return result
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
            left.name.contains(songs) && !right.name.contains(songs) -> song
            isGroup(left.name) -> swapped
            isGroup(right.name) || right.name.contains(producer) || singers.any { right.name.contains(it, ignoreCase = true) } -> song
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
        "high", "quality", "exclusive", "out", "now", "jukebox", "mashup", "track", "film", "movie", "3d", "8d", "animated")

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
        return spellings[name.key()] ?: name.ifEmpty { s }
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
        "B Praak", "Guru Randhawa", "Amrinder Gill", "Satinder Sartaaj", "Farhan Saeed", "Shankar Mahadevan", "Palak Muchhal", "Madhubanti", "Aastha Gill")
    /** Channels are often written "ImagineDragons". */
    private val spellings by lazy { (singers + ArtistGuide.groups.values.flatten().flatten()).associateBy(String::key) }
    private val artists by lazy { (singers + ArtistGuide.groups.values.flatten().flatten()).map(String::key).toSet() }
    private fun isArtist(name: String) = name.key() in artists
}
