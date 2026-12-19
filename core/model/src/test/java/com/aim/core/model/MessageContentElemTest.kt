package com.aim.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageContentElemTest {
    private fun msg(type: Int, content: String) = ChatMessage(
        clientMsgID = "c", serverMsgID = "", sendID = "u1", recvID = "u2",
        groupID = "", sessionType = 1, contentType = type, content = content,
        sendTime = 0, status = MessageStatus.SENT,
    )

    @Test
    fun pictureElemWrapperIsUnwrapped() {
        val raw = """{"pictureElem":{"sourcePicture":{"url":"/object/p.jpg","width":800,"height":600},"bigPicture":{"url":"/object/p-big.jpg"},"snapshotPicture":{"url":"/object/p-thumb.jpg"}}}"""
        val body = MessageContent.decode(msg(ContentTypes.PICTURE, raw)) as MessageBody.Image
        assertEquals("/object/p.jpg", body.url)
        assertEquals(800, body.width)
        assertEquals(600, body.height)
    }

    @Test
    fun videoSoundFileElemWrappersAreUnwrapped() {
        val video = MessageContent.decode(
            msg(ContentTypes.VIDEO, """{"videoElem":{"videoUrl":"/object/v.mp4","snapshotUrl":"/object/v.jpg","duration":12,"fileName":"v.mp4"}}"""),
        ) as MessageBody.Video
        assertEquals("/object/v.mp4", video.url)
        assertEquals("/object/v.jpg", video.thumbUrl)
        assertEquals(12, video.duration)

        val voice = MessageContent.decode(
            msg(ContentTypes.VOICE, """{"soundElem":{"sourceUrl":"/object/s.m4a","duration":7}}"""),
        ) as MessageBody.Voice
        assertEquals("/object/s.m4a", voice.url)
        assertEquals(7, voice.duration)

        val file = MessageContent.decode(
            msg(ContentTypes.FILE, """{"fileElem":{"fileUrl":"/object/f.pdf","fileName":"f.pdf","fileSize":2048,"fileType":"application/pdf"}}"""),
        ) as MessageBody.File
        assertEquals("/object/f.pdf", file.url)
        assertEquals("f.pdf", file.name)
        assertEquals(2048L, file.size)
        assertTrue(file.mime.contains("pdf"))
    }
}