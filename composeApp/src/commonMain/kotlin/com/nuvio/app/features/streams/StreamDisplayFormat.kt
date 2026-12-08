package com.nuvio.app.features.streams

import com.nuvio.app.features.debrid.DebridSettings
import com.nuvio.app.features.debrid.DebridStreamFormatter
import com.nuvio.app.features.debrid.DebridTemplateContext
import com.nuvio.app.features.usenet.UsenetStreamFormat

/**
 * A result as the stream list draws it, under Settings > Streams > Stream formatter. One place for the
 * source picker's cards and the player's source and episode lists, so they always read alike.
 */
internal object StreamDisplayFormat {
    private val customFormatter = DebridStreamFormatter()

    fun apply(
        stream: StreamItem,
        mode: StreamFormatterMode,
        usenetSubject: UsenetStreamFormat.Subject,
        showReleaseName: Boolean,
        debridSettings: DebridSettings,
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
                ),
            )
        }
        return UsenetStreamFormat.markDead(formatted)
    }
}
