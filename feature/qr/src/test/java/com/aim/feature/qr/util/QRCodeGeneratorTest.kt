package com.aim.feature.qr.util

import com.aim.feature.qr.data.GroupInviteConfig
import com.aim.feature.qr.data.InviteExpiryOption
import com.aim.feature.qr.data.InviteStatus
import com.aim.feature.qr.data.InviteUsageOption
import com.aim.feature.qr.data.QrInvite
import com.aim.feature.qr.data.QRException
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QRCodeGeneratorTest {
    private fun decode(matrix: com.google.zxing.common.BitMatrix): String {
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                pixels[y * w + x] = if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        val source = RGBLuminanceSource(w, h, pixels)
        return MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    }

    @Test
    fun generatedQrDecodesToFullInviteUrl() {
        val url = "https://im.alsoapp.com/invite/${"A".repeat(40)}xyz/"
        val matrix = QRCodeGenerator.generateMatrix(url, 720)
        assertEquals(720, matrix.width)
        assertEquals(720, matrix.height)
        assertEquals(url, decode(matrix))
    }

    @Test
    fun generatedQrHasQuietZoneAndBlackModules() {
        val url = "https://im.alsoapp.com/invite/${"Q".repeat(43)}/"
        val matrix = QRCodeGenerator.generateMatrix(url, 640)
        // 最外圈留白（false = 白色）
        assertFalse(matrix.get(0, 0))
        assertFalse(matrix.get(0, matrix.width - 1))
        assertFalse(matrix.get(matrix.height - 1, 0))
        var black = 0
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y)) black++
            }
        }
        assertTrue("二维码应包含黑色模块", black > 1000)
    }

    @Test
    fun defaultGroupInviteConfigMatchesProductRequirement() {
        assertEquals(InviteExpiryOption.SEVEN_DAYS, GroupInviteConfig.DEFAULT.expiry)
        assertEquals(7L * 24 * 60 * 60, GroupInviteConfig.DEFAULT.expiry.seconds)
        assertEquals(InviteUsageOption.HUNDRED, GroupInviteConfig.DEFAULT.usage)
        assertEquals(100, GroupInviteConfig.DEFAULT.usage.limit)
        assertFalse(GroupInviteConfig.DEFAULT.approvalRequired)
    }

    @Test
    fun inviteLabelsAndUsability() {
        val now = 1_800_000_000_000L
        val invite = QrInvite(
            token = "A".repeat(43),
            inviteUrl = "https://im.alsoapp.com/invite/${"A".repeat(43)}/",
            expireAt = now + 7L * 24 * 60 * 60 * 1000,
            createdAt = now,
            usageLimit = 100,
            usageCount = 12,
            approvalRequired = true,
            status = InviteStatus.ACTIVE,
        )
        assertEquals("7 天", invite.expiryDurationLabel(now))
        assertEquals("12 / 100", invite.usageLabel())
        assertEquals("需要管理员审核", invite.approvalLabel())
        assertEquals("有效", invite.statusLabel())
        assertTrue(invite.isUsable(now))

        val unlimited = invite.copy(expireAt = 0, usageLimit = 0, usageCount = 3, approvalRequired = false)
        assertEquals("永久有效", unlimited.expiryDurationLabel(now))
        assertEquals("不限次数（已使用 3 次）", unlimited.usageLabel())
        assertEquals("无需审核", unlimited.approvalLabel())
        assertTrue(unlimited.isUsable(now))

        assertFalse(invite.copy(status = InviteStatus.REVOKED).isUsable(now))
        assertFalse(invite.copy(expireAt = now - 1).isUsable(now))
        assertFalse(invite.copy(usageCount = 100).isUsable(now))
    }

    @Test
    fun errorMappingCoversInviteAndGroupPermissionCodes() {
        val repo = com.aim.feature.qr.data.QRRepository(
            sdk = io.mockk.mockk(relaxed = true),
            cache = io.mockk.mockk(relaxed = true),
        )
        assertEquals("邀请已过期，请联系对方重新生成", repo.describeError(QRException("", 1902)))
        assertEquals("邀请已被撤销，请联系对方获取新的二维码", repo.describeError(QRException("", 1903)))
        assertEquals("邀请使用次数已用完", repo.describeError(QRException("", 1904)))
        assertEquals("仅群主或管理员可以生成群二维码", repo.describeError(QRException("", 1905)))
        assertEquals("你已经是该群成员", repo.describeError(QRException("", 1908)))
        assertEquals("已有待处理的好友申请，请勿重复发送", repo.describeError(QRException("", 1907)))
        assertEquals("你们已经是好友", repo.describeError(QRException("", 1304)))
    }
}