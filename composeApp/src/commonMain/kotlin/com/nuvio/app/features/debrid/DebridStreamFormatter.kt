package com.nuvio.app.features.debrid

import com.nuvio.app.features.debrid.DebridStreamPresentation.isManagedDebridStream
import com.nuvio.app.features.streams.StreamClientResolve
import com.nuvio.app.features.streams.StreamClientResolveParsed
import com.nuvio.app.features.streams.StreamDebridCacheState
import com.nuvio.app.features.streams.StreamBadge
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.isScorableStream
import com.nuvio.app.features.usenet.BuiltInUsenet

/** What the list is showing, for the `metadata.*` fields: the title being browsed or played. */
data class DebridTemplateContext(
    val title: String? = null,
    val year: Int? = null,
    val isSeries: Boolean? = null,
    val season: Int? = null,
    val episode: Int? = null,
)

class DebridStreamFormatter(
    private val engine: DebridStreamTemplateEngine = DebridStreamTemplateEngine(),
) {

    fun format(
        stream: StreamItem,
        settings: DebridSettings,
    ): StreamItem = format(stream, settings, facts = null)

    /** [facts] are the ones computed while filtering (upstream def203a96); null computes them here. */
    internal fun format(
        stream: StreamItem,
        settings: DebridSettings,
        facts: DebridStreamFacts?,
    ): StreamItem {
        if (!stream.isManagedDebridStream) return stream
        val matchedBadges = stream.badges
        val preferences = DebridStreamMetadata.effectivePreferences(settings)
        val values = buildValues(
            stream = stream,
            matchedBadges = matchedBadges,
            facts = facts ?: DebridStreamMetadata.facts(stream = stream, preferences = preferences),
            preferences = preferences,
            context = null,
        )
        val formattedName = renderName(settings.streamNameTemplate, values)
        val formattedDescription = renderDescription(settings.streamDescriptionTemplate, values)

        return stream.copy(
            name = formattedName.ifBlank { stream.name ?: DebridProviders.displayName(serviceId(stream)) },
            description = formattedDescription.ifBlank { stream.description ?: stream.title },
            badges = stream.badges,
        )
    }

    /**
     * The templates applied to any result, for Settings > Streams > Stream formatter: Custom.
     *
     * Debrid links shown by [DebridStreamPresentation] were formatted with these templates when they
     * loaded, so they come back unchanged rather than formatted twice. A name template left at its
     * default keeps the addon's own name: that default ("2160p RD Instant") describes a debrid link.
     * Built-in Usenet rows and notice rows (no release in them) are left alone too.
     */
    fun formatAnyResult(
        stream: StreamItem,
        settings: DebridSettings,
        context: DebridTemplateContext? = null,
    ): StreamItem {
        if (stream.addonId == BuiltInUsenet.GROUP_ID || stream.needsUsenetPreparation) return stream
        if (!stream.isScorableStream) return stream
        if (settings.canResolvePlayableLinks && stream.isManagedDebridStream) return stream
        val keepName = settings.streamNameTemplate.trim() == DebridStreamFormatterDefaults.NAME_TEMPLATE.trim()
        if (keepName && settings.streamDescriptionTemplate.isBlank()) return stream
        val preferences = DebridStreamMetadata.effectivePreferences(settings)
        val values = buildValues(
            stream = stream,
            matchedBadges = stream.badges,
            facts = DebridStreamMetadata.facts(stream = stream, preferences = preferences),
            preferences = preferences,
            context = context,
        )
        val formattedName = if (keepName) "" else renderName(settings.streamNameTemplate, values)
        val formattedDescription = renderDescription(settings.streamDescriptionTemplate, values)
        return stream.copy(
            name = formattedName.ifBlank { stream.name },
            description = formattedDescription.ifBlank { stream.description },
        )
    }


    private fun renderName(template: String, values: Map<String, Any?>): String =
        engine.render(template, values).trim()

    private fun renderDescription(template: String, values: Map<String, Any?>): String =
        engine.render(template, values).trim()

    /**
     * The fields of AIOStreams' formatter that this app can fill (formatters/engine/fields.ts,
     * read 2026-12-08). Structured data from a debrid resolver (`clientResolve`) wins; otherwise the
     * stream's traits and its file name. Fields only an AIOStreams server knows (SeaDex, regex and
     * stream-expression scores, track lists, private/proxied) are left out, so templates treat them
     * as absent.
     */
    private fun buildValues(
        stream: StreamItem,
        matchedBadges: List<StreamBadge>,
        facts: DebridStreamFacts,
        preferences: DebridStreamPreferences,
        context: DebridTemplateContext?,
    ): Map<String, Any?> {
        val resolve = stream.clientResolve
        val raw = resolve?.stream?.raw
        val parsed = raw?.parsed
        val filename = raw?.filename
            ?: resolve?.filename
            ?: stream.behaviorHints.filename
            ?: stream.debridCacheStatus?.cachedName
        val releaseText = filename ?: stream.description?.lineSequence()?.firstOrNull { it.isNotBlank() }
        val fileEpisode = releaseText?.let { SEASON_EPISODE.find(it) }
        val seasons = parsed?.seasons.orEmpty().ifEmpty {
            listOfNotNull(resolve?.season ?: fileEpisode?.groupValues?.get(1)?.toIntOrNull())
        }
        val episodes = parsed?.episodes.orEmpty().ifEmpty {
            listOfNotNull(resolve?.episode ?: fileEpisode?.groupValues?.get(2)?.toIntOrNull())
        }
        val folderSeasons = parsed?.folderSeasons.orEmpty()
        val folderEpisodes = parsed?.folderEpisodes.orEmpty()
        val languages = languageNames(parsed, facts)
        val userLanguages = preferences.preferredLanguages
            .filterNot { it == DebridStreamLanguage.UNKNOWN }
            .map { TemplateLanguages.name(it.label) }
        val userLanguageKeys = userLanguages.map { it.lowercase() }.toSet()
        val uLanguages = languages.filter { it.lowercase() in userLanguageKeys }
        val editions = editions(parsed, releaseText)
        val size = facts.size
        val durationSeconds = facts.traits.durationSeconds
        val extension = filename?.substringAfterLast('.', "")?.lowercase()
            ?.takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) }
        val year = parsed?.year?.toString() ?: releaseText?.let { YEAR.find(it)?.value }
        val matchedBadgeNames = matchedBadges.map { it.name }
        val flags = releaseText.orEmpty()

        return linkedMapOf(
            "config.addonName" to stream.addonName,
            "stream.title" to (parsed?.parsedTitle ?: resolve?.title ?: releaseText?.let(::titleFromRelease) ?: stream.title),
            "stream.year" to year,
            "stream.filename" to filename,
            "stream.folderName" to (raw?.torrentName ?: resolve?.torrentName ?: stream.resolvedTorrentName)
                ?.takeIf { it != filename },
            "stream.size" to size,
            "stream.folderSize" to (raw?.folderSize ?: facts.traits.packSizeBytes),
            "stream.bitrate" to if (size != null && durationSeconds != null && durationSeconds > 0) {
                size * 8 / durationSeconds
            } else {
                null
            },
            "stream.duration" to durationSeconds?.let { it * 1000 },
            "stream.library" to false,
            "stream.resolution" to facts.resolution.labelUnlessUnknown(),
            "stream.quality" to facts.quality.labelUnlessUnknown(),
            "stream.encode" to facts.encode.labelUnlessUnknown(),
            "stream.visualTags" to facts.visualTags.mapNotUnknown { it.label },
            "stream.audioTags" to facts.audioTags.mapNotUnknown { it.label },
            "stream.audioChannels" to facts.audioChannels.mapNotUnknown { it.label },
            "stream.releaseGroup" to facts.releaseGroup.takeIf { it.isNotBlank() },
            "stream.languages" to languages,
            "stream.uLanguages" to uLanguages,
            "stream.languageEmojis" to emojis(languages),
            "stream.uLanguageEmojis" to emojis(uLanguages),
            "stream.wedontknowwhatakilometeris" to emojis(languages).map { if (it == "🇬🇧") "🇺🇸🦅" else it },
            "stream.uWedontknowwhatakilometeris" to emojis(uLanguages).map { if (it == "🇬🇧") "🇺🇸🦅" else it },
            "stream.languageCodes" to languages.map(TemplateLanguages::code).distinct(),
            "stream.uLanguageCodes" to uLanguages.map(TemplateLanguages::code).distinct(),
            "stream.smallLanguageCodes" to languages.map { smallCaps(TemplateLanguages.code(it)) }.distinct(),
            "stream.uSmallLanguageCodes" to uLanguages.map { smallCaps(TemplateLanguages.code(it)) }.distinct(),
            "stream.subtitles" to stream.externalSubtitles.map { TemplateLanguages.name(it.language) }.distinct(),
            "stream.edition" to editions.firstOrNull(),
            "stream.editions" to editions,
            "stream.network" to (parsed?.network ?: raw?.network),
            "stream.indexer" to (raw?.indexer ?: raw?.tracker ?: stream.sourceName),
            "stream.site" to (raw?.tracker ?: raw?.indexer),
            "stream.container" to extension,
            "stream.extension" to extension,
            "stream.season" to seasons.firstOrNull()?.toLong(),
            "stream.episode" to episodes.firstOrNull()?.toLong(),
            "stream.seasons" to seasons.map { it.toLong() },
            "stream.episodes" to episodes.map { it.toLong() },
            "stream.folderSeasons" to folderSeasons.map { it.toLong() },
            "stream.folderEpisodes" to folderEpisodes.map { it.toLong() },
            "stream.seasonEpisode" to listOfNotNull(formatRange("S", seasons), formatRange("E", episodes)),
            "stream.formattedSeasons" to formatRange("S", seasons),
            "stream.formattedEpisodes" to formatRange("E", episodes),
            "stream.formattedFolderSeasons" to formatRange("S", folderSeasons),
            "stream.formattedFolderEpisodes" to formatRange("E", folderEpisodes),
            "stream.seasonPack" to (parsed?.seasonPack ?: facts.traits.isSeasonPack),
            "stream.seeders" to seeders(stream),
            "stream.infoHash" to (stream.infoHash ?: resolve?.infoHash),
            "stream.type" to streamType(stream, resolve),
            "stream.repack" to Regex("\\bREPACK\\d?\\b", RegexOption.IGNORE_CASE).containsMatchIn(flags),
            "stream.proper" to Regex("\\bPROPER\\b", RegexOption.IGNORE_CASE).containsMatchIn(flags),
            "stream.unrated" to (parsed?.unrated == true || Regex("\\bUNRATED\\b", RegexOption.IGNORE_CASE).containsMatchIn(flags)),
            "stream.uncensored" to Regex("\\bUNCENSORED\\b", RegexOption.IGNORE_CASE).containsMatchIn(flags),
            "stream.upscaled" to facts.traits.isAiEnhanced,
            "stream.regraded" to Regex("\\bREGRADED?\\b", RegexOption.IGNORE_CASE).containsMatchIn(flags),
            "stream.dubbed" to Regex("\\bDUB(BED)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(flags),
            "stream.subbed" to Regex("\\bSUB(BED|S)?\\b", RegexOption.IGNORE_CASE).containsMatchIn(flags),
            "stream.regexMatched" to matchedBadgeNames.firstOrNull(),
            "stream.rankedRegexMatched" to matchedBadgeNames,
            "stream.rseMatched" to matchedBadgeNames,
            "service.id" to serviceId(stream),
            "service.cached" to serviceCached(stream, resolve),
            "service.shortName" to DebridProviders.shortName(serviceId(stream)),
            "service.name" to DebridProviders.displayName(serviceId(stream)),
            "addon.name" to stream.addonName,
            "addon.presetId" to stream.addonId,
            "metadata.title" to context?.title,
            "metadata.year" to context?.year?.toLong(),
            "metadata.type" to context?.isSeries?.let { if (it) "series" else "movie" },
            "metadata.season" to (context?.season ?: seasons.firstOrNull().takeIf { context?.isSeries == true })?.toLong(),
            "metadata.episode" to (context?.episode ?: episodes.firstOrNull().takeIf { context?.isSeries == true })?.toLong(),
            "user.languages" to userLanguages,
        )
    }

    private fun serviceId(stream: StreamItem): String? =
        stream.debridCacheStatus?.providerId
            ?: stream.clientResolve?.service
            ?: stream.streamData?.serviceId

    private fun serviceCached(stream: StreamItem, resolve: StreamClientResolve?): Boolean? =
        when (stream.debridCacheStatus?.state) {
            StreamDebridCacheState.CACHED -> true
            StreamDebridCacheState.NOT_CACHED -> false
            StreamDebridCacheState.CHECKING,
            StreamDebridCacheState.UNKNOWN,
            // Falls through to the addon's own flags so the displayed cache state matches the one
            // StreamTraitDetector scores.
            null -> resolve?.isCached ?: stream.streamData?.serviceCached
        }

    /** AIOStreams' stream types: debrid, usenet, p2p, youtube, http. */
    private fun streamType(stream: StreamItem, resolve: StreamClientResolve?): String? =
        when {
            stream.debridCacheStatus != null -> "debrid"
            resolve?.type.equals("debrid", ignoreCase = true) -> "debrid"
            stream.needsUsenetPreparation || stream.nzbUrl != null -> "usenet"
            resolve?.type.equals("torrent", ignoreCase = true) -> "p2p"
            stream.infoHash != null -> "p2p"
            stream.ytId != null -> "youtube"
            stream.url != null -> "http"
            else -> resolve?.type?.lowercase()
        }

    private fun editions(parsed: StreamClientResolveParsed?, releaseText: String?): List<String> {
        parsed?.edition?.takeIf { it.isNotBlank() }?.let { return listOf(it) }
        val text = releaseText.orEmpty()
        return buildList {
            if (parsed?.extended == true || Regex("\\bEXTENDED\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) add("Extended")
            if (parsed?.theatrical == true || Regex("\\bTHEATRICAL\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) add("Theatrical")
            if (parsed?.remastered == true || Regex("\\bREMASTERED\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) add("Remastered")
            if (parsed?.unrated == true || Regex("\\bUNRATED\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) add("Unrated")
            if (Regex("\\bDIRECTOR'?S[ .]CUT\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) add("Director's Cut")
            if (Regex("\\bIMAX\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)) add("IMAX")
        }
    }

    /** "S01", or "S01-05" for a run, as AIOStreams writes them; null when there are none. */
    private fun formatRange(prefix: String, numbers: List<Int>): String? {
        if (numbers.isEmpty()) return null
        val first = numbers.first().twoDigits()
        return if (numbers.size == 1) "$prefix$first" else "$prefix$first-${numbers.last().twoDigits()}"
    }

    private fun Int.twoDigits(): String = toString().padStart(2, '0')

    private fun languageNames(parsed: StreamClientResolveParsed?, facts: DebridStreamFacts): List<String> =
        parsed?.languages.orEmpty()
            .ifEmpty { facts.languages.filterNot { it == DebridStreamLanguage.UNKNOWN }.map { it.label } }
            .map(TemplateLanguages::name)
            .distinctBy { it.lowercase() }

    private fun emojis(languages: List<String>): List<String> =
        languages.map { TemplateLanguages.emoji(it) ?: it }.distinct()

    private fun smallCaps(text: String): String =
        text.map { char -> SMALL_CAPS[char.uppercaseChar()] ?: char }.joinToString("")

    /** Torrentio, Comet and AIOStreams put seeders in the text as "👤 42". */
    private fun seeders(stream: StreamItem): Long? =
        listOfNotNull(stream.name, stream.title, stream.description)
            .firstNotNullOfOrNull { SEEDERS.find(it)?.groupValues?.get(1)?.toLongOrNull() }

    /** The words of a release name before its year or episode: "The.Bear.S03E01..." gives "The Bear". */
    private fun titleFromRelease(release: String): String? {
        val name = release.substringAfterLast('/').substringAfterLast('\\')
        val cut = listOfNotNull(SEASON_EPISODE.find(name)?.range?.first, YEAR.find(name)?.range?.first).minOrNull()
            ?: return null
        return name.substring(0, cut).replace('.', ' ').replace('_', ' ').trim(' ', '-', '(', '[').takeIf { it.isNotBlank() }
    }

    private inline fun <T> List<T>.mapNotUnknown(label: (T) -> String): List<String> =
        map(label).filterNot { it.equals("Unknown", ignoreCase = true) }

    private fun DebridStreamResolution.labelUnlessUnknown(): String? =
        label.takeUnless { this == DebridStreamResolution.UNKNOWN }

    private fun DebridStreamQuality.labelUnlessUnknown(): String? =
        label.takeUnless { this == DebridStreamQuality.UNKNOWN }

    private fun DebridStreamEncode.labelUnlessUnknown(): String? =
        label.takeUnless { this == DebridStreamEncode.UNKNOWN }

    private companion object {
        val SEASON_EPISODE = Regex("\\bS(\\d{1,2})[ ._-]?E(\\d{1,3})\\b", RegexOption.IGNORE_CASE)
        val YEAR = Regex("\\b(19\\d{2}|20\\d{2})\\b")
        val SEEDERS = Regex("👤\\s*(\\d+)")
        val SMALL_CAPS: Map<Char, Char> = "ABCDEFGHIJKLMNOPQRSTUVWXYZ".zip("ᴀʙᴄᴅᴇғɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ").toMap()
    }
}
