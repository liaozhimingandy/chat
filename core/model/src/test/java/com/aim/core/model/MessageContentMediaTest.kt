package com.aim.core.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageContentMediaTest {
    @Test fun decodesSendSuccessCallbackShapeWithoutContentField() {
        val raw = JSONObject(
            """
            {
              "clientMsgID":"c1","serverMsgID":"s1","sendID":"me","recvID":"peer","sessionType":1,
              "contentType":102,"status":2,"sendTime":1700000000000,
              "pictureElem":{"sourcePicture":{"uuid":"u1","url":"http://192.168.0.105:10002/object/pic.jpg","width":800,"height":600,"size":1234}}
            }
            """.trimIndent(),
        )
        val msg = MessageContent.decodeRawJson(raw)
        val body = MessageContent.decode(msg)
        assertTrue(body is MessageBody.Image)
        body as MessageBody.Image
        assertEquals("http://192.168.0.105:10002/object/pic.jpg", body.url)
        assertEquals("http://192.168.0.105:10002/object/pic.jpg", body.thumbUrl)
        assertEquals(800, body.width)
        assertEquals(600, body.height)
    }

    @Test fun acceptsRelativeObjectUrlInsteadOfDroppingIt() {
        val raw = JSONObject("""{"contentType":102,"content":"{\"sourcePicture\":{\"url\":\"/object/rel.jpg\",\"width\":10,\"height\":20}}"}""")
        val body = MessageContent.decode(MessageContent.decodeRawJson(raw)) as MessageBody.Image
        assertEquals("/object/rel.jpg", body.url)
        assertEquals("/object/rel.jpg", body.thumbUrl)
    }

    @Test fun decodesDoubleEncodedJsonContent() {
        val inner = """{"sourcePicture":{"url":"http://host/object/double.png","width":100,"height":80}}"""
        val quoted = JSONObject.quote(inner)
        val msg = ChatMessage("c2", "s2", "me", "peer", "", 1, ContentTypes.PICTURE, quoted, 0, MessageStatus.SENT)
        val body = MessageContent.decode(msg) as MessageBody.Image
        assertEquals("http://host/object/double.png", body.url)
        assertEquals(100, body.width)
        assertEquals(80, body.height)
    }

    @Test fun decodesVoiceLocalPathAndSourceUrl() {
        val raw = JSONObject("""{"contentType":103,"content":"{\"sourceUrl\":\"http://host/object/v.m4a\",\"duration\":6,\"localPath\":\"/data/user/0/app/files/aim_voice/v.m4a\"}"}""")
        val body = MessageContent.decode(MessageContent.decodeRawJson(raw)) as MessageBody.Voice
        assertEquals("http://host/object/v.m4a", body.url)
        assertEquals(6, body.duration)
        assertEquals("/data/user/0/app/files/aim_voice/v.m4a", body.localPath)
    }
}