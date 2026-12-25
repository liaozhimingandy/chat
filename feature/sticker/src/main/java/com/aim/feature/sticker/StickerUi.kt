package com.aim.feature.sticker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import com.aim.core.model.StickerAsset
import com.aim.core.model.StickerPack
import com.aim.core.sdk.StickerRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File

/**
 * 表情市场模块从 Hilt 取仓库实例的入口。
 *
 * 市场/详情/管理三个页面都需要真实的表情文件（含动图），统一通过 [StickerRepository.cachedAsset]
 * 走「本地缓存优先 + 按 assetID 换签名直链」的既有链路，避免新增第二套下载逻辑。
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface StickerRepositoryEntryPoint {
    fun stickerRepository(): StickerRepository
}

@Composable
fun rememberStickerRepository(): StickerRepository {
    val context = LocalContext.current
    return remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            StickerRepositoryEntryPoint::class.java,
        ).stickerRepository()
    }
}

/**
 * 按 assetID 加载表情文件；[thumbnail] 为真时取服务端缩略图（静态首帧，适合网格）。
 * 加载失败时展示占位底色，不阻塞其余表情。
 */
@Composable
fun StickerAssetImage(
    repo: StickerRepository,
    asset: StickerAsset,
    modifier: Modifier = Modifier,
    thumbnail: Boolean = false,
) {
    var file by remember(asset.assetID, thumbnail) { mutableStateOf<File?>(null) }
    LaunchedEffect(asset.assetID, thumbnail) {
        file = runCatching {
            repo.cachedAsset(
                assetID = asset.assetID,
                format = asset.format,
                thumbnail = thumbnail,
                expectedSha256 = if (thumbnail) "" else asset.sha256,
            )
        }.getOrNull()
    }
    StickerFileImage(file, asset.altText, modifier)
}

/** 表情包封面：优先走服务端给出的 coverAssetID 缩略图。 */
@Composable
fun StickerPackCover(
    repo: StickerRepository,
    pack: StickerPack,
    modifier: Modifier = Modifier,
) {
    val coverID = pack.coverAssetID.ifBlank { pack.stickers.firstOrNull()?.assetID.orEmpty() }
    var file by remember(coverID, pack.version) { mutableStateOf<File?>(null) }
    LaunchedEffect(coverID, pack.version) {
        if (coverID.isBlank()) return@LaunchedEffect
        file = runCatching {
            repo.cachedAsset(assetID = coverID, format = "png", thumbnail = true)
        }.getOrNull()
    }
    StickerFileImage(file, pack.name, modifier)
}

@Composable
private fun StickerFileImage(file: File?, contentDescription: String?, modifier: Modifier) {
    if (file != null) {
        AsyncImage(
            model = file,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
        ) {
            Box(Modifier.fillMaxSize())
        }
    }
}

/** 字节数的可读格式（管理页缓存占用用）。 */
fun formatStickerBytes(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
}

/** 分类 key 的展示名：服务端分类目前是英文 key，这里做一层可读映射，未知 key 原样展示。 */
fun stickerCategoryLabel(key: String): String = when (key) {
    "" -> "全部"
    "animals" -> "动物"
    "daily" -> "日常"
    "festival" -> "节日"
    "mood" -> "心情"
    "work" -> "工作"
    "funny" -> "搞笑"
    "cute" -> "可爱"
    "text" -> "文字"
    "anime" -> "动漫"
    else -> key
}