package dev.keycode.app.ui.components

import dev.keycode.app.data.AttachmentRef
import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentPreviewTest {

    @Test
    fun `resolveAttachmentMimeType strips parameters normalizes aliases and falls back to extension`() {
        assertEquals("audio/webm", resolveAttachmentMimeType("note.webm", "audio/webm; codecs=opus"))
        assertEquals("audio/mpeg", resolveAttachmentMimeType("clip.mp3", "audio/mp3"))
        assertEquals("audio/wav", resolveAttachmentMimeType("voice.wav", "audio/x-wav"))
        assertEquals("audio/mp4", resolveAttachmentMimeType("memo.m4a", "audio/x-m4a"))
        assertEquals("video/mp4", resolveAttachmentMimeType("demo.m4v", "video/x-m4v"))
        assertEquals("application/pdf", resolveAttachmentMimeType("spec.PDF", "application/octet-stream"))
        assertEquals("video/quicktime", resolveAttachmentMimeType("screen.mov", null))
        assertEquals("image/jpeg", resolveAttachmentMimeType("photo.jpg", "image/jpg"))
        assertEquals("application/octet-stream", resolveAttachmentMimeType("archive.bin", ""))
    }

    @Test
    fun `classifyAttachmentMedia and labels cover image audio video pdf text and other`() {
        val cases = listOf(
            AttachmentRef("1", "a.png", "image/png", 100, "/p") to (AttachmentMediaKind.IMAGE to "图片"),
            AttachmentRef("2", "b.ogg", "audio/ogg", 200, "/p") to (AttachmentMediaKind.AUDIO to "音频"),
            AttachmentRef("3", "c.mp4", "video/mp4", 300, "/p") to (AttachmentMediaKind.VIDEO to "视频"),
            AttachmentRef("4", "d.pdf", "application/octet-stream", 400, "/p") to (AttachmentMediaKind.PDF to "PDF"),
            AttachmentRef("5", "e.md", "text/markdown", 500, "/p") to (AttachmentMediaKind.TEXT to "文档"),
            AttachmentRef("5b", "logo.svg", "image/svg+xml", 250, "/p") to (AttachmentMediaKind.TEXT to "文档"),
            AttachmentRef("6", "f.zip", "application/zip", 600, "/p") to (AttachmentMediaKind.OTHER to "文件"),
        )
        for ((att, expected) in cases) {
            val kind = classifyAttachmentMedia(att)
            assertEquals(expected.first, kind)
            assertEquals(expected.second, attachmentMediaBadgeLabel(kind))
        }
    }

    @Test
    fun `formatMediaDurationMs and formatBytes render readable strings`() {
        assertEquals("00:00", formatMediaDurationMs(-500))
        assertEquals("00:09", formatMediaDurationMs(9_200))
        assertEquals("02:05", formatMediaDurationMs(125_000))
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.5 KB", formatBytes(1536))
        assertEquals("15.0 MB", formatBytes(MAX_CLIENT_ATTACHMENT_BYTES))
    }
}
