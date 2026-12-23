package com.aim.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerProtocolTest {
    private fun msg(content: String) = ChatMessage(
        clientMsgID = "c", serverMsgID = "", sendID = "u1", recvID = "u2",
        groupID = "", sessionType = 1, contentType = ContentTypes.CUSTOM, content = content,
        sendTime = 0, status = MessageStatus.SENT,
    )

    @Test
    fun structuredEnvelopeDecodesAssetIdentity() {
        val data = """{"customType":"sticker","schema":1,"packID":"aim_anim_gif_01","stickerID":"s01","assetID":"aim_anim_gif_01_s01","format":"gif","thumbnail":"aim_anim_gif_01/s01_thumb.png","altText":"开心旋转","version":2}"""
        val envelope = org.json.JSONObject().put("data", data).put("extension", "sticker").put("description", "[表情]")
        val body = MessageContent.decode(msg(envelope.toString())) as MessageBody.Sticker
        assertEquals("aim_anim_gif_01_s01", body.assetID)
        assertEquals("aim_anim_gif_01", body.packID)
        assertEquals("s01", body.stickerID)
        assertEquals("gif", body.format)
        assertEquals("开心旋转", body.altText)
        assertEquals(2, body.version)
        assertTrue(body.hasStableAsset)
        assertTrue(body.animated)
    }

    @Test
    fun legacyTopLevelStickerStillDecodes() {
        val body = MessageContent.decode(msg("""{"customType":"sticker","url":"https://example.com/old.png"}""")) as MessageBody.Sticker
        assertEquals("https://example.com/old.png", body.url)
        assertFalse(body.hasStableAsset)
        assertEquals("表情", body.altText)
    }

    @Test
    fun unknownCustomPayloadDegradesToUnsupported() {
        val body = MessageContent.decode(msg("""{"customType":"other","data":"opaque"}"""))
        assertTrue(body is MessageBody.Unsupported)
    }

    @Test
    fun payloadRoundTripKeepsStableFields() {
        val payload = StickerPayload(
            packID = "aim_pets_01", stickerID = "s01", assetID = "aim_pets_01_s01",
            format = "webp_animated", thumbnail = "aim_pets_01/s01_thumb.png", altText = "猫猫", version = 1,
        )
        val parsed = StickerPayload.fromJson(payload.toJson())!!
        assertEquals(payload.assetID, parsed.assetID)
        assertEquals(payload.format, parsed.format)
        assertEquals("", parsed.url)
    }
}