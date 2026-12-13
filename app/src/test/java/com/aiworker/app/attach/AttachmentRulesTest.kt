package com.aiworker.app.attach

import org.junit.Assert.*
import org.junit.Test

class AttachmentRulesTest {
    private val MB = AttachmentRules.MB

    @Test fun kindFromMimeAndExtension() {
        assertEquals(AttachKind.IMAGE, AttachmentRules.kindFor("image/png", "a.png"))
        assertEquals(AttachKind.IMAGE, AttachmentRules.kindFor(null, "IMG_1.JPG"))
        assertEquals(AttachKind.PDF, AttachmentRules.kindFor("application/pdf", "x"))
        assertEquals(AttachKind.DOCX, AttachmentRules.kindFor("application/octet-stream", "Arzi.docx"))
        assertEquals(AttachKind.XLSX, AttachmentRules.kindFor("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "a"))
        assertEquals(AttachKind.VIDEO, AttachmentRules.kindFor("video/mp4", "v.mp4"))
        assertEquals(AttachKind.AUDIO, AttachmentRules.kindFor(null, "voice_1.m4a"))
        assertEquals(AttachKind.TEXT, AttachmentRules.kindFor("text/csv", "data.csv"))
        assertEquals(AttachKind.TEXT, AttachmentRules.kindFor(null, "notes.md"))
        assertEquals(AttachKind.OTHER, AttachmentRules.kindFor("application/zip", "a.zip"))
        assertEquals(AttachKind.OTHER, AttachmentRules.kindFor("application/msword", "old.doc"))
    }

    @Test fun inlineKinds() {
        assertTrue(AttachKind.IMAGE.inline); assertTrue(AttachKind.PDF.inline)
        assertTrue(AttachKind.VIDEO.inline); assertTrue(AttachKind.AUDIO.inline)
        assertFalse(AttachKind.DOCX.inline); assertFalse(AttachKind.XLSX.inline)
        assertFalse(AttachKind.TEXT.inline); assertFalse(AttachKind.LOCATION.inline)
    }

    @Test fun geminiMimes() {
        assertEquals("image/jpeg", AttachmentRules.geminiMime(AttachKind.IMAGE, "image/png", "a.png"))
        assertEquals("audio/aac", AttachmentRules.geminiMime(AttachKind.AUDIO, null, "voice.m4a"))
        assertEquals("audio/mp3", AttachmentRules.geminiMime(AttachKind.AUDIO, "audio/mpeg", "song.mp3"))
        assertEquals("video/3gpp", AttachmentRules.geminiMime(AttachKind.VIDEO, null, "a.3gp"))
        assertEquals("application/pdf", AttachmentRules.geminiMime(AttachKind.PDF, null, "a.pdf"))
    }

    @Test fun singleFileSizeLimitsGiveHindiErrors() {
        assertNull(AttachmentRules.checkSingle(AttachKind.VIDEO, 10 * MB, "v.mp4"))
        val big = AttachmentRules.checkSingle(AttachKind.VIDEO, 20 * MB, "v.mp4")
        assertNotNull(big); assertTrue(big!!.contains("वीडियो"))
        assertNull(AttachmentRules.checkSingle(AttachKind.IMAGE, 30 * MB, "p.jpg")) // downscale hogi
        assertNotNull(AttachmentRules.checkSingle(AttachKind.PDF, 15 * MB, "a.pdf"))
        assertNotNull(AttachmentRules.checkSingle(AttachKind.TEXT, 6 * MB, "a.txt"))
        assertNotNull(AttachmentRules.checkSingle(AttachKind.OTHER, 1, "a.zip"))
        assertNull(AttachmentRules.checkSingle(AttachKind.LOCATION, 0, "loc"))
    }

    @Test fun totalInlineCapAndCount() {
        val img = Attachment(AttachKind.IMAGE, "a.jpg", "image/jpeg", "/x/a.jpg", 400 * 1024)
        assertNull(AttachmentRules.checkTotal(List(5) { img }))
        val video = Attachment(AttachKind.VIDEO, "v.mp4", "video/mp4", "/x/v.mp4", 13 * MB)
        val err = AttachmentRules.checkTotal(listOf(video, img, img, img))
        assertNotNull(err); assertTrue(err!!.contains("14 MB"))
        // Word ka text inline nahi jaata, size gina nahi jaata
        val doc = Attachment(AttachKind.DOCX, "d.docx", "x", "", 20 * MB, "text")
        assertNull(AttachmentRules.checkTotal(listOf(doc, img)))
        // App ki taraf se ginti par koi rok nahi (sirf kul size)
        assertNull(AttachmentRules.checkTotal(List(30) { img.copy(size = 100 * 1024) }))
    }

    @Test fun imageScaling() {
        assertEquals(1600 to 1200, AttachmentRules.scaledSize(4000, 3000))
        assertEquals(900 to 1600, AttachmentRules.scaledSize(2700, 4800))
        assertEquals(800 to 600, AttachmentRules.scaledSize(800, 600))
        assertEquals(2, AttachmentRules.sampleSize(4000, 3000))
        assertEquals(1, AttachmentRules.sampleSize(1200, 900))
    }

    @Test fun locationTextHasMapsLink() {
        val t = AttachmentRules.locationText(26.9124, 75.7873, 12f)
        assertTrue(t.contains("26.912400"))
        assertTrue(t.contains("https://maps.google.com/?q=26.912400,75.787300"))
        assertTrue(t.contains("12 m"))
    }

    @Test fun attachmentJsonRoundTripNeverHasUriText() {
        val list = listOf(
            Attachment(AttachKind.IMAGE, "a.jpg", "image/jpeg", "/data/files/attachments/a.jpg", 100),
            Attachment(AttachKind.LOCATION, "मेरी लोकेशन", "text/plain", text = "Latitude 1")
        )
        val json = Attachment.listToJson(list)
        assertFalse(json.contains("content://"))
        assertEquals(list, Attachment.listFromJson(json))
        assertTrue(Attachment.listFromJson("").isEmpty())
        assertTrue(Attachment.listFromJson("not json").isEmpty())
        assertEquals("", Attachment.listToJson(emptyList()))
    }
}
