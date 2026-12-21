package de.cleantube.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import de.cleantube.app.model.VideoCardItem
import de.cleantube.app.util.Formatters

val ScreenPadding = 16.dp
private val ThumbShape = RoundedCornerShape(14.dp)

fun videoMeta(video: VideoCardItem, exactDate: Boolean, withChannel: Boolean = true): String {
    val date = (if (exactDate) Formatters.formatIsoShort(video.exactDateIso) else null) ?: video.relativePublishedText
    return listOf(if (withChannel) video.channelName else "", video.viewCountText, date)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
}

@Composable
fun Thumbnail(
    url: String,
    modifier: Modifier = Modifier,
    badge: String = "",
    progress: Float = 0f
) {
    Box(modifier = modifier.clip(ThumbShape).background(Palette.Chip)) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize()
        )
        if (badge.isNotBlank()) {
            Text(
                text = badge,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 7.dp, bottom = 8.dp)
                    .background(Color(0xBF000000), RoundedCornerShape(5.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        if (progress > 0f) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66000000)))
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress).height(4.dp).background(Palette.Accent))
        }
    }
}

@Composable
fun Avatar(url: String, name: String, size: Dp = 36.dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(Palette.Raised),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = name.trim().trimStart('@').take(1).uppercase(),
            style = MaterialTheme.typography.titleSmall,
            color = Palette.Muted
        )
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}

/** Große Karte: für das jeweils wichtigste Video eines Abschnitts. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BigVideoCard(
    video: VideoCardItem,
    exactDate: Boolean,
    progress: Float,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    onChannel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onMenu)
            .padding(horizontal = ScreenPadding, vertical = 8.dp)
    ) {
        Thumbnail(
            url = video.thumbnailUrl,
            badge = video.durationText,
            progress = progress,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
        )
        Row(modifier = Modifier.padding(top = 11.dp), verticalAlignment = Alignment.Top) {
            Avatar(
                url = video.channelAvatarUrl,
                name = video.channelName,
                modifier = Modifier.clip(CircleShape).clickable(onClickLabel = "Kanal ansehen", onClick = onChannel)
            )
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                MetaText(videoMeta(video.withExactDate(exactDate), exactDate), Modifier.padding(top = 3.dp))
            }
            MenuButton(onMenu)
        }
    }
}

/** Kompakte Zeile für alle Listen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoRow(
    video: VideoCardItem,
    exactDate: Boolean,
    progress: Float,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
    showChannel: Boolean = true,
    /** Ersetzt Aufrufe und Datum, z. B. „Bei 7:06 fortsetzen“. */
    note: String? = null,
    trailing: @Composable () -> Unit = { MenuButton(onMenu) }
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onMenu)
            .padding(start = ScreenPadding, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.Top
    ) {
        Thumbnail(
            url = video.thumbnailUrl,
            badge = video.durationText,
            progress = progress,
            modifier = Modifier.size(width = 148.dp, height = 84.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            if (showChannel && video.channelName.isNotBlank()) MetaText(video.channelName, maxLines = 1)
            MetaText(note ?: videoMeta(video.withExactDate(exactDate), exactDate, withChannel = false), maxLines = 1)
        }
        trailing()
    }
}

@Composable
private fun MenuButton(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
        Icon(
            Icons.Outlined.MoreVert,
            contentDescription = "Weitere Aktionen",
            tint = Palette.Muted,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
fun MetaText(text: String, modifier: Modifier = Modifier, maxLines: Int = 2) {
    if (text.isBlank()) return
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = Palette.Muted,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
fun PillChip(selected: Boolean, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(CircleShape)
            .background(if (selected) Palette.Accent else Palette.Chip)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 15.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) Palette.OnAccent else Palette.Text,
            maxLines = 1
        )
    }
}

@Composable
fun ScreenTitle(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .padding(start = if (onBack != null) 4.dp else ScreenPadding, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Zurück")
            }
        }
        Text(
            text = title,
            style = if (onBack != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() }
        )
        actions()
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(start = ScreenPadding, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() }
        )
        trailing()
    }
}

/** Neutrale Hauptaktion (Abonnieren & Co.) – der Akzent bleibt Auswahl und Fortschritt vorbehalten. */
@Composable
fun SubscribeButton(subscribed: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (subscribed) Palette.Chip else Palette.Text,
            contentColor = if (subscribed) Palette.Text else Color(0xFF161412)
        )
    ) { Text(if (subscribed) "Abonniert" else "Abonnieren", fontWeight = FontWeight.Bold) }
}

@Composable
fun ErrorBox(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPadding, vertical = 10.dp)
            .background(Palette.Card, MaterialTheme.shapes.medium)
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = Palette.Muted)
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = Palette.TextSoft,
            modifier = Modifier.padding(top = 10.dp, bottom = 12.dp)
        )
        Button(onClick = onRetry) { Text("Erneut versuchen") }
    }
}

@Composable
fun EmptyHint(
    icon: ImageVector,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {}
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Icon(icon, contentDescription = null, tint = Palette.Muted, modifier = Modifier.size(34.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.Muted,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null) TextButton(onClick = onAction) { Text(actionLabel) }
    }
}

@Composable
fun LoadingRow(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
    }
}

/** Ans Listenende setzen: lädt nach, sobald es sichtbar wird. */
@Composable
fun LoadMore(itemCount: Int, loading: Boolean, error: String?, onLoad: () -> Unit) {
    if (error != null) {
        ErrorBox(error, onLoad)
        return
    }
    LaunchedEffect(itemCount, loading) { if (!loading) onLoad() }
    LoadingRow()
}
