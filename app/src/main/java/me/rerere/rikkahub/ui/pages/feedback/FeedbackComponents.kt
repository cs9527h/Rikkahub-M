package me.rerere.rikkahub.ui.pages.feedback

import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.feedback.FeedbackImage
import me.rerere.feedback.FeedbackItem
import me.rerere.feedback.FeedbackStatus
import me.rerere.feedback.FeedbackType
import me.rerere.feedback.PublicState
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.feedback.FeedbackRepository
import me.rerere.rikkahub.ui.theme.CustomColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Composable
fun typeLabel(type: FeedbackType): String = stringResource(
    when (type) {
        FeedbackType.BUG -> R.string.feedback_type_bug
        FeedbackType.FEATURE -> R.string.feedback_type_feature
        FeedbackType.UI -> R.string.feedback_type_ui
        FeedbackType.PERFORMANCE -> R.string.feedback_type_performance
        FeedbackType.OTHER -> R.string.feedback_type_other
    }
)

@Composable
fun statusLabel(status: FeedbackStatus): String = stringResource(
    when (status) {
        FeedbackStatus.PENDING -> R.string.feedback_status_pending
        FeedbackStatus.ACCEPTED -> R.string.feedback_status_accepted
        FeedbackStatus.IN_PROGRESS -> R.string.feedback_status_in_progress
        FeedbackStatus.RESOLVED -> R.string.feedback_status_resolved
        FeedbackStatus.WONT_FIX -> R.string.feedback_status_wont_fix
    }
)

@Composable
fun publicStateLabel(state: PublicState): String = stringResource(
    when (state) {
        PublicState.NONE -> R.string.feedback_public_private
        PublicState.PENDING -> R.string.feedback_public_pending
        PublicState.APPROVED -> R.string.feedback_public_approved
        PublicState.REJECTED -> R.string.feedback_public_rejected
    }
)

/** 状态色只区分「已解决 / 处理中 / 待处理」，不搞五颜六色。 */
@Composable
private fun statusContainer(status: FeedbackStatus): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return when (status) {
        FeedbackStatus.RESOLVED -> scheme.primaryContainer to scheme.onPrimaryContainer
        FeedbackStatus.ACCEPTED, FeedbackStatus.IN_PROGRESS -> scheme.secondaryContainer to scheme.onSecondaryContainer
        FeedbackStatus.WONT_FIX -> scheme.surfaceVariant to scheme.onSurfaceVariant
        FeedbackStatus.PENDING -> scheme.surfaceVariant to scheme.onSurfaceVariant
    }
}

@Composable
fun StatusChip(status: FeedbackStatus, modifier: Modifier = Modifier) {
    val (container, content) = statusContainer(status)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = container,
        contentColor = content,
    ) {
        Text(
            text = statusLabel(status),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun TagChip(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** ISO8601 → 「3 天前」；超过一年直接给日期，避免「412 天前」这种废话。 */
@Composable
fun relativeTime(iso: String): String {
    val instant = remember(iso) {
        runCatching { Instant.parse(iso) }.getOrNull()
    } ?: return iso.take(10)
    val now = Instant.now()
    val minutes = ChronoUnit.MINUTES.between(instant, now)
    val hours = ChronoUnit.HOURS.between(instant, now)
    val days = ChronoUnit.DAYS.between(instant, now)
    return when {
        minutes < 1 -> stringResource(R.string.feedback_time_just_now)
        minutes < 60 -> stringResource(R.string.feedback_time_minutes, minutes)
        hours < 24 -> stringResource(R.string.feedback_time_hours, hours)
        days < 30 -> stringResource(R.string.feedback_time_days, days)
        else -> DateTimeFormatter.ofPattern("yyyy-MM-dd")
            .withZone(ZoneId.systemDefault())
            .format(instant)
    }
}

/** 列表缩略图：走鉴权下载 + 有界内存缓存，不按 URL 无限建 Coil 条目。 */
private object FeedbackImageCache {
    private val cache = LruCache<String, ImageBitmap>(24)

    fun get(url: String): ImageBitmap? = cache.get(url)

    fun put(url: String, bitmap: ImageBitmap) {
        cache.put(url, bitmap)
    }

    fun clear() = cache.evictAll()
}

@Composable
fun FeedbackThumb(
    repository: FeedbackRepository,
    image: FeedbackImage,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val context = LocalContext.current
    var bitmap by remember(image.url) { mutableStateOf(FeedbackImageCache.get(image.url)) }
    LaunchedEffect(image.url) {
        if (bitmap != null) return@LaunchedEffect
        val bytes = runCatching { repository.imageBytes(image.url) }.getOrNull() ?: return@LaunchedEffect
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                var sample = 1
                while (options.outWidth / sample > 720 || options.outHeight / sample > 720) sample *= 2
                android.graphics.BitmapFactory.decodeByteArray(
                    bytes, 0, bytes.size,
                    android.graphics.BitmapFactory.Options().apply { inSampleSize = sample },
                )?.asImageBitmap()
            }.getOrNull()
        } ?: return@LaunchedEffect
        FeedbackImageCache.put(image.url, decoded)
        bitmap = decoded
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxWidth().height(72.dp),
            )
        } ?: Text(
            text = stringResource(R.string.feedback_image_loading),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun AvatarBadge(nickname: String, modifier: Modifier = Modifier) {
    val initial = nickname.trim().firstOrNull()?.uppercase() ?: "R"
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

/** 信息流卡片：标题两行、摘要三行、缩略图一行，高度可控，不因图片数量撑高。 */
@Composable
fun FeedbackCard(
    item: FeedbackItem,
    repository: FeedbackRepository,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = CustomColors.cardColors,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AvatarBadge(item.nickname.ifBlank { stringResource(R.string.feedback_anonymous) })
                Spacer(Modifier.width(8.dp))
                Text(
                    text = item.nickname.ifBlank { stringResource(R.string.feedback_anonymous) },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "·",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = relativeTime(item.createdAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
                Spacer(Modifier.weight(1f))
                if (item.pinned) TagChip(stringResource(R.string.feedback_pinned))
            }

            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (item.body.isNotBlank()) {
                Text(
                    text = item.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (item.images.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item.images.take(3).forEach { image ->
                        FeedbackThumb(
                            repository = repository,
                            image = image,
                            modifier = Modifier.width(72.dp).height(72.dp),
                        )
                    }
                    if (item.images.size > 3) {
                        Box(
                            modifier = Modifier
                                .width(72.dp)
                                .height(72.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "+${item.images.size - 3}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TagChip(typeLabel(item.feedbackType))
                StatusChip(item.feedbackStatus)
                if (item.isOwner && item.publicStateEnum == PublicState.NONE) {
                    TagChip(publicStateLabel(PublicState.NONE))
                }
                Spacer(Modifier.weight(1f))
                if (item.messages.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.feedback_reply_count, item.messages.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        }
    }
}
