package com.nuvio.app.features.streams

import com.nuvio.app.features.debrid.DebridSettings
import com.nuvio.app.features.debrid.DebridStreamFormatter
import com.nuvio.app.features.debrid.DebridTemplateContext
import com.nuvio.app.features.usenet.UsenetStreamFormat

/**
 * A result as the stream list draws it, under Settings > Streams > Stream formatter. One place for the
 * source picker's cards and the player's source and episode lists, so they always read alike.
 * Built-in Usenet rows arrive in the HTPC layout, which Addon and HTPC keep and Custom replaces.
 */
internal object StreamDisplayFormat {
    private val customFormatter = DebridStreamFormatter()

    fun apply(
        stream: StreamItem,
        mode: StreamFormatterMode,
        usenetSubject: UsenetStreamFormat.Subject,
        showReleaseName: Boolean,
        debridSettings: DebridSettings,
        scoring: StreamScoring? = null,
    ): StreamItem {
        val formatted = when (mode) {
            StreamFormatterMode.ADDON -> stream
            StreamFormatterMode.HTPC -> UsenetStreamFormat.formatForAllResults(
                stream = stream,
                subject = usenetSubject,
                showReleaseName = showReleaseName,
            )
            StreamFormatterMode.CUSTOM -> customFormatter.formatAnyResult(
                stream = stream,
                settings = debridSettings,
                context = DebridTemplateContext(
                    title = usenetSubject.title,
                    year = usenetSubject.year,
                    isSeries = usenetSubject.series,
                    scoring = scoring,
                    runtimeMinutes = usenetSubject.runtimeMinutes,
                ),
            )
        }
        return UsenetStreamFormat.markDead(formatted)
    }
}
