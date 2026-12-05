package com.nuvio.app.features.player

import com.nuvio.app.features.player.PlaybackSourcePolicy.Verdict
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PlaybackSourcePolicyTest {
    private val noRoots = emptyList<String>()

    private fun allowed(source: String, roots: List<String> = noRoots) =
        assertEquals(Verdict.Allowed, PlaybackSourcePolicy.check(source, roots), source)

    private fun rejected(source: String, roots: List<String> = noRoots) =
        assertIs<Verdict.Rejected>(PlaybackSourcePolicy.check(source, roots), source)

    @Test
    fun `ordinary stream and local sources pass`() {
        allowed("https://cdn.example.com/video.mkv?token=abc")
        allowed("http://127.0.0.1:11470/abc/0")
        allowed("rtmp://live.example.com/app/stream")
        allowed("C:\\Users\\me\\Videos\\film.mkv")
        allowed("D:/Media/film.mp4")
        allowed("file:///C:/Users/me/Videos/film.mkv")
    }

    @Test
    fun `option-shaped sources are refused`() {
        rejected("--script=\\\\evil\\share\\x.lua")
        rejected("-v")
        rejected("/dub evil")
        rejected("  --include=x")
    }

    @Test
    fun `network shares are refused unless under a library folder`() {
        rejected("\\\\attacker.example\\share\\a.mkv")
        rejected("//attacker.example/share/a.mkv")
        rejected("file://attacker.example/share/a.mkv")
        rejected("file:////attacker.example/share/a.mkv")

        val roots = listOf("\\\\nas\\Media")
        allowed("\\\\nas\\Media\\Films\\a.mkv", roots)
        allowed("file://nas/Media/Films/a%20b.mkv", roots)
        rejected("\\\\nas\\MediaOther\\a.mkv", roots)
        rejected("\\\\nas\\Other\\a.mkv", roots)
    }

    @Test
    fun `other schemes are refused`() {
        rejected("ms-settings:privacy")
        rejected("search-ms:query=x")
        rejected("javascript:alert(1)")
    }

    @Test
    fun `in-process playback takes streams and local files only`() {
        fun inAllowed(source: String, roots: List<String> = noRoots) =
            assertEquals(Verdict.Allowed, PlaybackSourcePolicy.checkInProcess(source, roots), source)
        fun inRejected(source: String, roots: List<String> = noRoots) =
            assertIs<Verdict.Rejected>(PlaybackSourcePolicy.checkInProcess(source, roots), source)

        inAllowed("https://cdn.example.com/a.mkv")
        inAllowed("http://127.0.0.1:11470/abc/0")
        inAllowed("udp://@239.0.0.1:1234")
        inAllowed("C:\\a.mkv")
        inAllowed("file:///C:/Videos/a%20b.mkv")
        inAllowed("\\\\nas\\Media\\a.mkv", listOf("\\\\nas\\Media\\"))

        inRejected("\\\\host\\s\\a.mkv")
        // mpv's own protocols can wrap a share or a local file.
        inRejected("ytdl://abc")
        inRejected("edl://%22%\\\\host\\s\\a.mkv,0,10")
        inRejected("lavfi://testsrc")
        inRejected("ffmpeg://smb://host/s/a.mkv")
        // NT path forms with no drive.
        inRejected("\\??\\UNC\\host\\s\\a.mkv")
        inRejected("/host/s/a.mkv")
        // Percent-encoded share inside a file: URL.
        inRejected("file:///%5C%5Chost%5Cs%5Ca.mkv")
        inRejected("")
    }

    @Test
    fun `dot segments cannot climb out of a library share`() {
        val roots = listOf("\\\\nas\\Media")
        allowed("\\\\nas\\Media\\Films\\.\\a.mkv", roots)
        rejected("\\\\nas\\Media\\..\\Private\\a.mkv", roots)
        rejected("file://nas/Media/%2E%2E/Private/a.mkv", roots)
    }

    @Test
    fun `a file URL with a fragment or query never reaches the OS handler`() {
        assertFalse(PlaybackSourcePolicy.allowsSystemHandler("file:///C:/x/app.exe#.mp4", noRoots))
        assertFalse(PlaybackSourcePolicy.allowsSystemHandler("file:///C:/x/app.exe?.mkv", noRoots))
    }

    @Test
    fun `untrusted share detection for artwork`() {
        assertTrue(PlaybackSourcePolicy.isUntrustedNetworkShare("file:///%5C%5Chost%5Cs%5Cp.jpg", noRoots))
        assertTrue(PlaybackSourcePolicy.isUntrustedNetworkShare("\\\\host\\s\\p.jpg", noRoots))
        assertFalse(PlaybackSourcePolicy.isUntrustedNetworkShare("\\\\nas\\Media\\p.jpg", listOf("\\\\nas\\Media")))
        assertFalse(PlaybackSourcePolicy.isUntrustedNetworkShare("C:\\cache\\p.jpg", noRoots))
        assertFalse(PlaybackSourcePolicy.isUntrustedNetworkShare("https://image.tmdb.org/p.jpg", noRoots))
    }

    @Test
    fun `the OS handler only gets web streams and media files`() {
        assertTrue(PlaybackSourcePolicy.allowsSystemHandler("https://x.example/a.mkv", noRoots))
        assertTrue(PlaybackSourcePolicy.allowsSystemHandler("C:\\Videos\\a.mkv", noRoots))
        assertTrue(PlaybackSourcePolicy.allowsSystemHandler("file:///C:/Videos/a.mp4", noRoots))
        assertFalse(PlaybackSourcePolicy.allowsSystemHandler("file:///C:/Windows/System32/calc.exe", noRoots))
        assertFalse(PlaybackSourcePolicy.allowsSystemHandler("C:\\x\\run.bat", noRoots))
        assertFalse(PlaybackSourcePolicy.allowsSystemHandler("rtsp://x.example/live", noRoots))
    }
}
