package applet

import computer.nirvana.moksha.runtime.FileGrant
import org.junit.Assert.*
import org.junit.Test

class PhotoEditorTest {
    @Test fun cropsStayInsideThePreviewAtEveryPosition() {
        for (w in listOf(1, 215, 1024)) for (h in listOf(1, 417, 1024))
            for (crop in Crop.entries) for (offset in -4..4) {
                val b = Adjustment(crop, offset).bounds(w, h)
                assertTrue(b.width > 0 && b.left >= 0 && b.left + b.width <= w)
                assertTrue(b.height > 0 && b.top >= 0 && b.top + b.height <= h)
            }
        assertEquals(FrameBounds(200, 0, 600, 600), Adjustment(Crop.SQUARE).bounds(1000, 600))
        assertEquals(FrameBounds(0, 400, 600, 600), Adjustment(Crop.SQUARE, 4).bounds(600, 1000))
        assertEquals(FrameBounds(0, 0, 1000, 600), Adjustment().bounds(1000, 600))
    }

    @Test fun exposureIsBoundedAndResetIsNeutral() {
        assertEquals(1f, Adjustment().gain, 0f)
        assertEquals(4f, Adjustment(exposure = 10).gain, 0f)
        assertEquals(.25f, Adjustment(exposure = -10).gain, 0f)
    }

    @Test fun movingPendingFilesAndPostsKeepsEditsAndBlocksCrossingAnUploadedTile() {
        val draft = Draft()
        val first = draft.part
        val second = Piece("second")
        draft.parts.add(second)
        val a = Upload("photo", null, "", 1f).apply {
            pending = FileGrant("a", 1000L)
            alt = "A tree"
            edit = Adjustment(Crop.TALL)
        }
        val b = Upload("video", null, "", 1f).apply { pending = FileGrant("b", 1000L) }
        first.shots.addAll(listOf(a, b))
        first.shift(b, -1)
        draft.move(first, 1)
        assertSame(first, draft.part)
        assertSame(b, draft.parts[1].shots.first())
        assertEquals("A tree", draft.part.shots.last().alt)
        assertEquals(Crop.TALL, draft.part.shots.last().edit.crop)
        b.tile = "attached"
        b.pending = null
        first.shift(a, -1)
        draft.move(second, 1)
        assertSame(second, draft.parts.first())
        assertSame(b, first.shots.first())
    }
}
