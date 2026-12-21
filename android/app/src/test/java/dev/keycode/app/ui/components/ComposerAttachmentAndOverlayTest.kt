package dev.keycode.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComposerAttachmentAndOverlayTest {
    @Test
    fun `computeAttachedSurfaceMetrics keeps base height invariant when overlay expands`() {
        val closed = computeAttachedSurfaceMetrics(
            overlayHeightPx = 0,
            attachedTopHeightPx = 0,
            bodyHeightPx = 220,
            tuckPx = 42,
        )
        assertEquals(0, closed.overlayExtraPx)
        assertEquals(220, closed.baseHeightPx)
        assertEquals(220, closed.totalHeightPx)

        // While animating below tuck overlap, total height and base height stay unchanged
        val peeking = computeAttachedSurfaceMetrics(
            overlayHeightPx = 20,
            attachedTopHeightPx = 0,
            bodyHeightPx = 220,
            tuckPx = 42,
        )
        assertEquals(0, peeking.overlayExtraPx)
        assertEquals(220, peeking.baseHeightPx)
        assertEquals(220, peeking.totalHeightPx)

        // Once expanded above tuck overlap, total height grows but baseHeightPx stays strictly constant
        val expanded = computeAttachedSurfaceMetrics(
            overlayHeightPx = 300,
            attachedTopHeightPx = 0,
            bodyHeightPx = 220,
            tuckPx = 42,
        )
        assertEquals(258, expanded.overlayExtraPx)
        assertEquals(220, expanded.baseHeightPx)
        assertEquals(478, expanded.totalHeightPx)
    }

    @Test
    fun `computeAttachedSurfaceMetrics keeps attached top height inside baseHeightPx`() {
        val withAttachedOnly = computeAttachedSurfaceMetrics(
            overlayHeightPx = 0,
            attachedTopHeightPx = 120,
            bodyHeightPx = 220,
            tuckPx = 42,
        )
        assertEquals(0, withAttachedOnly.overlayExtraPx)
        assertEquals(78, withAttachedOnly.attachedExtraPx)
        assertEquals(298, withAttachedOnly.baseHeightPx)
        assertEquals(298, withAttachedOnly.totalHeightPx)

        val withAttachedAndOverlay = computeAttachedSurfaceMetrics(
            overlayHeightPx = 300,
            attachedTopHeightPx = 120,
            bodyHeightPx = 220,
            tuckPx = 42,
        )
        assertEquals(258, withAttachedAndOverlay.overlayExtraPx)
        assertEquals(78, withAttachedAndOverlay.attachedExtraPx)
        assertEquals(298, withAttachedAndOverlay.baseHeightPx)
        assertEquals(556, withAttachedAndOverlay.totalHeightPx)
    }

    @Test
    fun `formatBatchAttachmentUploadError handles single and multi select outcomes`() {
        assertNull(
            formatBatchAttachmentUploadError(
                BatchAttachmentUploadStats(totalCount = 3, successCount = 3),
            ),
        )
        assertEquals(
            "单个附件不能超过 15MB",
            formatBatchAttachmentUploadError(
                BatchAttachmentUploadStats(totalCount = 1, tooLargeCount = 1),
            ),
        )
        assertEquals(
            "附件内容为空，无法上传",
            formatBatchAttachmentUploadError(
                BatchAttachmentUploadStats(totalCount = 1, emptyCount = 1),
            ),
        )
        assertEquals(
            "读取附件失败",
            formatBatchAttachmentUploadError(
                BatchAttachmentUploadStats(totalCount = 1, readFailCount = 1),
            ),
        )
        assertEquals(
            "上传附件失败，请检查连接后重试",
            formatBatchAttachmentUploadError(
                BatchAttachmentUploadStats(totalCount = 1, uploadFailCount = 1),
            ),
        )
        assertEquals(
            "已添加 2 个附件，1 个超过 15MB、1 个上传失败",
            formatBatchAttachmentUploadError(
                BatchAttachmentUploadStats(
                    totalCount = 4,
                    successCount = 2,
                    tooLargeCount = 1,
                    uploadFailCount = 1,
                ),
            ),
        )
        assertEquals(
            "1 个为空、2 个读取失败",
            formatBatchAttachmentUploadError(
                BatchAttachmentUploadStats(
                    totalCount = 3,
                    readFailCount = 2,
                    emptyCount = 1,
                ),
            ),
        )
    }
}
