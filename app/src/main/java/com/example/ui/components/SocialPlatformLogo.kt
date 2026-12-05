package com.example.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R

val SOCIAL_PLATFORM_OPTIONS = listOf(
    "facebook",
    "whatsapp",
    "telegram",
    "youtube",
    "instagram",
    "tiktok",
    "website",
    "custom"
)

fun socialPlatformDisplayLabel(platform: String): String = when (platform.lowercase()) {
    "facebook" -> "Facebook"
    "whatsapp" -> "WhatsApp"
    "telegram" -> "Telegram"
    "youtube" -> "YouTube"
    "instagram" -> "Instagram"
    "tiktok" -> "TikTok"
    "website" -> "Website"
    else -> "Custom"
}

fun inferSocialPlatformFromInput(title: String, url: String = ""): String? {
    val combined = "${title.trim()} ${url.trim()}".lowercase()
    return when {
        combined.contains("instagram") || combined.contains("instagr.am") -> "instagram"
        combined.contains("telegram") || combined.contains("t.me/") || combined.contains("telegram.me") -> "telegram"
        combined.contains("tiktok") -> "tiktok"
        combined.contains("youtube") || combined.contains("youtu.be") -> "youtube"
        combined.contains("whatsapp") || combined.contains("wa.me") -> "whatsapp"
        combined.contains("facebook") || combined.contains("fb.com") || combined.contains("fb.me") || combined.contains("fb.watch") -> "facebook"
        combined.contains("website") || combined.contains("official site") || combined.contains("web portal") || combined.contains("homepage") -> "website"
        else -> null
    }
}

fun resolveSocialPlatform(
    platform: String,
    title: String = "",
    url: String = ""
): String {
    val normalized = platform.trim().lowercase()
    if (normalized in setOf("facebook", "whatsapp", "telegram", "youtube", "instagram", "tiktok", "website")) {
        return normalized
    }
    return inferSocialPlatformFromInput(title, url) ?: "custom"
}

@DrawableRes
fun socialPlatformDrawableRes(platform: String): Int? = when (platform.trim().lowercase()) {
    "facebook" -> R.drawable.ic_dev_facebook
    "whatsapp" -> R.drawable.ic_dev_whatsapp
    "instagram" -> R.drawable.ic_dev_instagram
    "telegram" -> R.drawable.ic_dev_telegram
    "tiktok" -> R.drawable.ic_dev_tiktok
    "youtube" -> R.drawable.ic_dev_youtube
    "website" -> R.drawable.ic_dev_website
    else -> null
}

@Composable
fun SocialPlatformAvatar(
    platform: String,
    title: String,
    url: String = "",
    size: Dp = 38.dp,
    modifier: Modifier = Modifier
) {
    val resolvedPlatform = resolveSocialPlatform(platform, title, url)
    val drawableRes = socialPlatformDrawableRes(resolvedPlatform)
    if (drawableRes != null) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = title.ifBlank { socialPlatformDisplayLabel(resolvedPlatform) },
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(CircleShape)
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Link,
                contentDescription = title.ifBlank { "Link" },
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(size * 0.54f)
            )
        }
    }
}
