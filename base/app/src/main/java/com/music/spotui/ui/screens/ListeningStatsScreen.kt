package com.music.spotui.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.api.ArtistRef
import app.myspoti.api.FriendActivity
import app.myspoti.api.TimeRange
import app.myspoti.api.TopContent
import app.myspoti.api.best
import app.myspoti.engine.R
import app.myspoti.host.android.MyspotiRuntime
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.api.TopStats
import com.music.spotui.data.local.ListenHistory
import com.music.spotui.data.local.TopRankWeeks
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.components.ProfileAvatar
import com.music.spotui.ui.components.bottomBarsSpace
import com.music.spotui.ui.components.spotifyImageUrl
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.navigation.artistRoute
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.PageFill
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * The "Listening stats" page in the official app's look: "This week" over a board of cards
 * (minutes, top artist, top song, and what friends are playing), then the ranked pages behind
 * them ("Top artists", "Top songs") and the minutes page. Classic look only: the Immersive one
 * keeps its own recap (ImmersiveRecapScreen).
 *
 * Where the numbers come from: the minutes are ListenHistory's own count of what Revera played
 * on this phone this week. Top artists and songs are Spotify's ranking of the account's recent
 * listening (userTopContent, its nearest window); Spotify shares no play counts or minutes.
 * TopRankWeeks keeps each week's top 10, which is what the ▲/▼ and "N weeks in top 10" read.
 */

/** The board's cards, a shade above #121212 as the official app draws them. */
private val CardFill: Color get() = tone(0xFF1F1F1F)
/** Spotify's light blue on the big headline ("18 artists this week"). */
private val StatsBlue = Color(0xFF5AA9F0)
private val RankUpColor = Color(0xFF4ED27B)
private val RankDownColor = Color(0xFFF2556E)

/** Opens the system share sheet on [text] (the stats pages' share button). */
private fun statsShare(context: android.content.Context, text: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, text)
    runCatching {
        context.startActivity(
            android.content.Intent.createChooser(send, context.getString(R.string.action_share_label))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** The top bar of the stats pages: back, a centred title, and share. */
@Composable
private fun StatsTopBar(title: String, onBack: () -> Unit, onShare: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.accessibility_navigate_back),
                tint = AppText, modifier = Modifier.size(23.dp))
        }
        Text(title, color = AppText, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        IconButton(onClick = onShare) {
            Icon(Icons.Outlined.Share, stringResource(R.string.action_share_label), tint = AppText, modifier = Modifier.size(21.dp))
        }
    }
}

/** "This week" and the days it covers ("Dec 7–13"), with the little help button beside it. */
@Composable
private fun WeekHeader(weekStart: Long, onInfo: () -> Unit) {
    val range = remember(weekStart) { weekRangeLabel(weekStart) }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.stats_this_week_title), color = AppText, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Outlined.HelpOutline, contentDescription = stringResource(R.string.stats_info_title),
                tint = AppMuted, modifier = Modifier.size(20.dp).clip(CircleShape).clickable(onClick = onInfo))
        }
        Text(range, color = AppText, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
    }
}

/** The week's first and last day, as the locale writes a short date ("Dec 7–13", "7–13 déc."). */
private fun weekRangeLabel(weekStart: Long): String {
    val locale = java.util.Locale.getDefault()
    val start = java.util.Calendar.getInstance().apply { timeInMillis = weekStart }
    val end = java.util.Calendar.getInstance().apply {
        timeInMillis = weekStart
        add(java.util.Calendar.DAY_OF_MONTH, 6)
    }
    val monthDay = android.text.format.DateFormat.getBestDateTimePattern(locale, "MMMd")
    val sameMonth = start.get(java.util.Calendar.MONTH) == end.get(java.util.Calendar.MONTH)
    val startText = java.text.SimpleDateFormat(monthDay, locale).format(start.time)
    val endFormat = java.text.SimpleDateFormat(
        if (sameMonth) android.text.format.DateFormat.getBestDateTimePattern(locale, "d") else monthDay, locale,
    )
    return startText + "\u2013" + endFormat.format(end.time)
}

/** A section's title on the stats pages ("Top tracks", "Minutes per week"). */
@Composable
private fun StatsSectionTitle(text: String) =
    Text(text, color = AppText, fontSize = 20.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp))

// --- The board -------------------------------------------------------------------------------

/** What this week holds on this phone: its minutes, its listens, and the local top lists. */
private data class WeekRecap(val minutes: Long, val listens: Int, val recap: ListenHistory.Recap)

private fun weekRecap(weekStart: Long, nowMs: Long): WeekRecap {
    val all = ListenHistory.all().filter { it.atMs >= weekStart && it.atMs <= nowMs }
    return WeekRecap(all.sumOf { it.playedMs } / 60_000, all.size, ListenHistory.recap(weekStart))
}

/** A friend's song as the "Top songs with friends" card shows it. */
private data class FriendSong(val name: String, val artists: String, val cover: String, val uri: String)

/** The songs most friends are on, the one several of them share first. */
private fun friendsTopSongs(list: List<FriendActivity>): List<FriendSong> = list
    .mapNotNull { f ->
        val t = f.track ?: return@mapNotNull null
        FriendSong(
            name = t.name,
            artists = t.artists.joinToString(", ") { it.name },
            cover = f.trackImageUrl?.replaceFirst("http://", "https://")
                ?: t.album?.images?.best(300)?.url.orEmpty(),
            uri = t.uri,
        )
    }
    .groupBy { it.uri }
    .map { (_, group) -> group.first() to group.size }
    .sortedByDescending { it.second }
    .map { it.first }

/** The artists friends are on, the one several of them share first. */
private fun friendsTopArtists(list: List<FriendActivity>): List<ArtistRef> = list
    .mapNotNull { it.track?.artists?.firstOrNull() }
    .groupBy { it.uri }
    .map { (_, group) -> group.first() to group.size }
    .sortedByDescending { it.second }
    .map { it.first }

/**
 * How far an entry moved since last week, in ranks: positive = climbed, negative = fell, null
 * when it was not ranked then (or is where it was). [rank] is its 1-based place now.
 */
private fun moveOf(uri: String?, previous: List<String>?, rank: Int = 1): Int? {
    if (uri == null || previous == null) return null
    val was = previous.indexOf(uri)
    if (was < 0) return null
    val move = (was + 1) - rank
    return move.takeIf { it != 0 }
}

@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun Cover(url: String?, modifier: Modifier = Modifier, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(6.dp)) {
    GlideImage(model = spotifyImageUrl(url), contentDescription = null, contentScale = ContentScale.Crop,
        modifier = modifier.clip(shape).background(tone(0xFF2A2A2A)))
}

/** One card of the board: its label and chevron, then the card's own content. */
@Composable
private fun StatCard(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardFill)
            .clickable(onClick = onClick).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = AppText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = AppMuted,
                modifier = Modifier.size(18.dp))
        }
        content()
    }
}

/** A small solid triangle: up for a climb, down for a fall. */
@Composable
private fun RankArrow(up: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val p = Path().apply {
            if (up) {
                moveTo(size.width / 2f, 0f); lineTo(size.width, size.height); lineTo(0f, size.height)
            } else {
                moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2f, size.height)
            }
            close()
        }
        drawPath(p, color)
    }
}

/** The "▲ 1" chip under an artist's name. */
@Composable
private fun MoveChip(move: Int) {
    val up = move > 0
    val color = if (up) RankUpColor else RankDownColor
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(AppText.copy(alpha = 0.10f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        RankArrow(up = up, color = color, modifier = Modifier.size(8.dp))
        Spacer(Modifier.width(4.dp))
        Text("$move", color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MinutesCard(minutes: Long, listens: Int, onClick: () -> Unit) {
    StatCard(stringResource(R.string.stats_minutes_listened), onClick = onClick) {
        Spacer(Modifier.height(16.dp))
        Text("$minutes", color = AppText, fontSize = 44.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Text(
            if (listens > 0) stringResource(R.string.stats_listens_week, listens) else stringResource(R.string.stats_no_minutes),
            color = AppMuted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun TopArtistCard(
    artist: app.myspoti.api.Artist?,
    move: Int?,
    onClick: () -> Unit,
) {
    StatCard(stringResource(R.string.stats_top_artist), onClick = onClick) {
        Spacer(Modifier.height(10.dp))
        Text(artist?.name ?: "–", color = AppText, fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (move != null) {
            Spacer(Modifier.height(8.dp))
            MoveChip(move)
        }
        Spacer(Modifier.height(16.dp))
        if (artist != null) {
            Cover(spotifyImageUrl(artist.images.best(320)?.url), Modifier.fillMaxWidth().aspectRatio(1f), CircleShape)
        } else {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(tone(0xFF2A2A2A)))
        }
    }
}

@Composable
private fun TopSongCard(track: app.myspoti.api.Track?, onClick: () -> Unit) {
    StatCard(stringResource(R.string.stats_top_song), onClick = onClick) {
        Spacer(Modifier.height(10.dp))
        Text(track?.name ?: "–", color = AppText, fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 25.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            Cover(spotifyImageUrl(track?.album?.images?.best(320)?.url), Modifier.fillMaxSize())
        }
    }
}

/** The friends' song, the cover drawn as a small stack of covers as the official card does. */
@Composable
private fun FriendsSongCard(song: FriendSong, onClick: () -> Unit) {
    StatCard(stringResource(R.string.stats_top_songs_friends), onClick = onClick) {
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(148.dp), contentAlignment = Alignment.Center) {
            Cover(song.cover, Modifier.size(92.dp).graphicsLayer { rotationZ = -10f; alpha = 0.45f })
            Cover(song.cover, Modifier.size(98.dp).graphicsLayer { rotationZ = 7f; alpha = 0.75f })
            Cover(song.cover, Modifier.size(100.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(song.name, color = AppText, fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 23.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The friends' artists: their circles, overlapped, then the first one's name. */
@Composable
private fun FriendsArtistsCard(artists: List<ArtistRef>, onClick: () -> Unit) {
    StatCard(stringResource(R.string.stats_top_artists_friends), onClick = onClick) {
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(66.dp)) {
            artists.take(2).forEachIndexed { i, a ->
                Box(Modifier.offset(x = (i * 38).dp).size(66.dp)) {
                    ProfileAvatar(url = null, name = a.name, size = 66.dp)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(artists.first().name, color = AppText, fontSize = 19.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The two columns of the board, each card opening its own page. */
@Composable
private fun StatsBoard(
    minutes: Long,
    listens: Int,
    topArtist: app.myspoti.api.Artist?,
    topTrack: app.myspoti.api.Track?,
    artistMove: Int?,
    friendSong: FriendSong?,
    friendArtists: List<ArtistRef>,
    onMinutes: () -> Unit,
    onTopArtist: () -> Unit,
    onTopSong: () -> Unit,
    onFriends: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MinutesCard(minutes, listens, onClick = onMinutes)
            TopArtistCard(topArtist, artistMove, onClick = onTopArtist)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            friendSong?.let { FriendsSongCard(it, onClick = onFriends) }
            TopSongCard(topTrack, onClick = onTopSong)
            if (friendArtists.isNotEmpty()) FriendsArtistsCard(friendArtists, onClick = onFriends)
        }
    }
}

// --- The page --------------------------------------------------------------------------------

/**
 * "Listening stats" in the official app's layout: this week's board, with the ranked pages and
 * the phone's own minutes behind the cards. Classic look (the Immersive look has its own).
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun ListeningStatsScreen(navController: NavController) {
    val context = LocalContext.current
    var info by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val weekStart = remember { ListenHistory.weekStart() }
    val week by produceState<WeekRecap?>(null, weekStart) {
        value = withContext(Dispatchers.IO) { weekRecap(weekStart, System.currentTimeMillis()) }
    }
    val state by produceState<Result<TopContent>?>(TopStats.cached(TimeRange.SHORT_TERM)?.let { Result.success(it) }, attempt) {
        value = runCatching { TopStats.get(TimeRange.SHORT_TERM, force = attempt > 0) }
    }
    val friends by produceState<List<FriendActivity>?>(null) {
        value = runCatching { MyspotiRuntime.api.users.friendActivity() }.getOrNull()
    }
    val previousArtists by produceState<List<String>?>(null, weekStart) {
        value = withContext(Dispatchers.IO) { TopRankWeeks.previous(TopRankWeeks.Kind.ARTISTS, weekStart) }
    }
    val top = state?.getOrNull()
    val topArtist = top?.artists?.firstOrNull()
    val topTrack = top?.tracks?.firstOrNull()
    val friendSong = remember(friends) { friendsTopSongs(friends.orEmpty()).firstOrNull() }
    val friendArtists = remember(friends) { friendsTopArtists(friends.orEmpty()) }

    // This week's top 10, kept so the next week can say what moved.
    LaunchedEffect(top, weekStart) {
        val artists = top?.artists?.take(10)?.map { it.uri }.orEmpty()
        val tracks = top?.tracks?.take(10)?.map { it.uri }.orEmpty()
        if (artists.isEmpty() && tracks.isEmpty()) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            if (artists.isNotEmpty()) TopRankWeeks.record(TopRankWeeks.Kind.ARTISTS, weekStart, artists)
            if (tracks.isNotEmpty()) TopRankWeeks.record(TopRankWeeks.Kind.TRACKS, weekStart, tracks)
        }
    }

    val shareText = listOfNotNull(
        stringResource(R.string.stats_share_header),
        week?.let { stringResource(R.string.stats_share_minutes, it.minutes) },
        topArtist?.let { stringResource(R.string.stats_share_top_artist, it.name) },
        topTrack?.let { stringResource(R.string.stats_share_top_song, it.name) },
    ).joinToString("\n")

    Column(Modifier.fillMaxSize().background(PageFill).statusBarsPadding()) {
        StatsTopBar(
            title = stringResource(R.string.stats_listening_stats),
            onBack = { navController.popBackStack() },
            onShare = { statsShare(context, shareText) },
        )
        LazyColumn(contentPadding = PaddingValues(bottom = bottomBarsSpace())) {
            item(key = "week") { WeekHeader(weekStart) { info = true } }
            item(key = "board") {
                StatsBoard(
                    minutes = week?.minutes ?: 0L,
                    listens = week?.listens ?: 0,
                    topArtist = topArtist,
                    topTrack = topTrack,
                    artistMove = moveOf(topArtist?.uri, previousArtists),
                    friendSong = friendSong,
                    friendArtists = friendArtists,
                    onMinutes = { navController.navigate(Routes.ListeningMinutes.route) },
                    onTopArtist = { navController.navigate(Routes.ListeningTopArtists.route) },
                    onTopSong = { navController.navigate(Routes.ListeningTopSongs.route) },
                    onFriends = { navController.navigate(Routes.Friends.route) },
                )
            }
            if (state != null && top == null) item(key = "failed") {
                com.music.spotui.ui.components.ErrorRetry(stringResource(R.string.stats_failed)) { attempt++ }
            }
            item(key = "note") {
                Text(stringResource(R.string.stats_listening_note), color = AppMuted, fontSize = 12.sp,
                    lineHeight = 16.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
            }
        }
    }
    if (info) {
        com.music.spotui.ui.components.LookAlertDialog(
            onDismissRequest = { info = false },
            containerColor = tone(0xFF1F1F1F),
            title = { Text(stringResource(R.string.stats_info_title), color = AppText) },
            text = { Text(stringResource(R.string.stats_info_body), color = AppMuted, fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = { info = false }) { Text(stringResource(R.string.add_to_playlist_button_cancel), color = AppText) }
            },
        )
    }
}

// --- The ranked pages ------------------------------------------------------------------------

/** "You listened to 18 artists this week", the count in Spotify's blue, over a thin rule. */
@Composable
private fun RankedHeadline(count: Int, tracks: Boolean) {
    val before = stringResource(R.string.stats_headline_you_listened)
    val after = stringResource(if (tracks) R.string.stats_headline_songs else R.string.stats_headline_artists, count)
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp)) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = AppText)) { append(before); append(" ") }
                withStyle(SpanStyle(color = StatsBlue)) { append(after) }
            },
            color = AppText, fontSize = 30.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp,
        )
        Spacer(Modifier.height(20.dp))
        HorizontalDivider(color = tone(0xFF2E2E2E))
    }
}

/** One ranked artist or song: its move, its rank, its picture, its name, and its own menu. */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
private fun RankRow(
    rank: Int,
    name: String,
    subtitle: String,
    imageUrl: String?,
    round: Boolean,
    move: Int?,
    menuLabel: String,
    onOpen: () -> Unit,
    onMenu: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(Modifier.width(34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (move != null && move > 0) {
                RankArrow(up = true, color = RankUpColor, modifier = Modifier.size(8.dp))
                Spacer(Modifier.height(4.dp))
            }
            Text("$rank", color = AppText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (move != null && move < 0) {
                Spacer(Modifier.height(4.dp))
                RankArrow(up = false, color = RankDownColor, modifier = Modifier.size(8.dp))
            }
        }
        if (round) {
            Cover(imageUrl, Modifier.size(68.dp), CircleShape)
        } else {
            Cover(imageUrl, Modifier.size(68.dp))
        }
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Text(name, color = AppText, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = AppMuted, fontSize = 14.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        }
        Box {
            Icon(Icons.Filled.MoreVert, contentDescription = null, tint = AppMuted,
                modifier = Modifier.size(26.dp).clip(CircleShape).clickable { menu = true })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = tone(0xFF282828)) {
                DropdownMenuItem(
                    text = { Text(menuLabel, color = AppText) },
                    onClick = { menu = false; onMenu() },
                )
            }
        }
    }
}

/**
 * The page behind the board's artist and song cards: the account's ranking over the window
 * Spotify sends, each row saying how far it moved since last week and for how long it has been
 * in the top 10.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun ListeningRankedScreen(navController: NavController, tracks: Boolean = false) {
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    val weekStart = remember { ListenHistory.weekStart() }
    val kind = if (tracks) TopRankWeeks.Kind.TRACKS else TopRankWeeks.Kind.ARTISTS
    val state by produceState<Result<TopContent>?>(TopStats.cached(TimeRange.SHORT_TERM)?.let { Result.success(it) }, attempt) {
        value = runCatching { TopStats.get(TimeRange.SHORT_TERM, force = attempt > 0) }
    }
    val top = state?.getOrNull()
    val previous by produceState<List<String>?>(null, weekStart, kind) {
        value = withContext(Dispatchers.IO) { TopRankWeeks.previous(kind, weekStart) }
    }
    LaunchedEffect(top, weekStart) {
        val artists = top?.artists?.take(10)?.map { it.uri }.orEmpty()
        val songs = top?.tracks?.take(10)?.map { it.uri }.orEmpty()
        if (artists.isEmpty() && songs.isEmpty()) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            if (artists.isNotEmpty()) TopRankWeeks.record(TopRankWeeks.Kind.ARTISTS, weekStart, artists)
            if (songs.isNotEmpty()) TopRankWeeks.record(TopRankWeeks.Kind.TRACKS, weekStart, songs)
        }
    }
    // Read once the list is known: a file read per row would be a read per frame.
    val weeksInTop by produceState<Map<String, Int>>(emptyMap(), top, weekStart, kind) {
        val uris = (if (tracks) top?.tracks?.map { it.uri } else top?.artists?.map { it.uri }).orEmpty()
        if (uris.isEmpty()) return@produceState
        value = withContext(Dispatchers.IO) { uris.associateWith { TopRankWeeks.weeksInTop(kind, it, weekStart) } }
    }
    val count = (if (tracks) top?.trackTotal else top?.artistTotal)
        ?: (if (tracks) top?.tracks?.size else top?.artists?.size) ?: 0
    val names = (if (tracks) top?.tracks?.map { it.name } else top?.artists?.map { it.name }).orEmpty().take(10)
    val shareHeader = stringResource(R.string.stats_share_header)
    val shareText = buildString {
        appendLine(shareHeader)
        names.forEachIndexed { i, n -> appendLine("${i + 1}. $n") }
    }.trim()

    Column(Modifier.fillMaxSize().background(PageFill).statusBarsPadding()) {
        StatsTopBar(
            title = stringResource(if (tracks) R.string.stats_top_songs_title else R.string.stats_top_artists_title),
            onBack = { navController.popBackStack() },
            onShare = { statsShare(context, shareText) },
        )
        LazyColumn(contentPadding = PaddingValues(bottom = bottomBarsSpace())) {
            when {
                state == null -> item(key = "loading") {
                    com.music.spotui.ui.components.SkeletonList(count = 8, round = !tracks)
                }
                top == null -> item(key = "failed") {
                    com.music.spotui.ui.components.ErrorRetry(stringResource(R.string.stats_failed)) { attempt++ }
                }
                else -> {
                    item(key = "headline") { RankedHeadline(count, tracks) }
                    if (tracks) {
                        val list = top.tracks
                        if (list.isEmpty()) item(key = "empty") {
                            Text(stringResource(R.string.stats_empty), color = AppMuted, fontSize = 14.sp,
                                modifier = Modifier.padding(20.dp))
                        }
                        itemsIndexed(list, key = { _, t -> t.uri }) { i, t ->
                            RankRow(
                                rank = i + 1,
                                name = t.name,
                                subtitle = t.artists.joinToString(", ") { it.name },
                                imageUrl = spotifyImageUrl(t.album?.images?.best(320)?.url),
                                round = false,
                                move = moveOf(t.uri, previous, i + 1),
                                menuLabel = stringResource(R.string.stats_play_song),
                                onOpen = { SongPlayer.playSong(t.uri) },
                                onMenu = { SongPlayer.playSong(t.uri) },
                            )
                        }
                    } else {
                        val list = top.artists
                        if (list.isEmpty()) item(key = "empty") {
                            Text(stringResource(R.string.stats_empty), color = AppMuted, fontSize = 14.sp,
                                modifier = Modifier.padding(20.dp))
                        }
                        itemsIndexed(list, key = { _, a -> a.uri }) { i, a ->
                            val weeks = weeksInTop[a.uri] ?: 0
                            RankRow(
                                rank = i + 1,
                                name = a.name,
                                subtitle = if (weeks > 0) pluralStringResource(R.plurals.stats_weeks_in_top, weeks, weeks)
                                else stringResource(R.string.stats_new_this_week),
                                imageUrl = spotifyImageUrl(a.images.best(320)?.url),
                                round = true,
                                move = moveOf(a.uri, previous, i + 1),
                                menuLabel = stringResource(R.string.stats_open_artist),
                                onOpen = { navController.navigate(artistRoute(a.name, a.uri.substringAfterLast(':'))) },
                                onMenu = { navController.navigate(artistRoute(a.name, a.uri.substringAfterLast(':'))) },
                            )
                        }
                    }
                    item(key = "note") {
                        Text(stringResource(R.string.stats_listening_note), color = AppMuted, fontSize = 12.sp,
                            lineHeight = 16.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
                    }
                }
            }
        }
    }
}

// --- The minutes page ------------------------------------------------------------------------

/**
 * The page behind the minutes card: this week's count, the weeks before it, and what this phone
 * played (the old recap's own counters), all of it counted here and never sent anywhere.
 */
@OptIn(ExperimentalGlideComposeApi::class)
@Composable
fun ListeningMinutesScreen(navController: NavController) {
    val context = LocalContext.current
    val weekStart = remember { ListenHistory.weekStart() }
    val week by produceState<WeekRecap?>(null, weekStart) {
        value = withContext(Dispatchers.IO) { weekRecap(weekStart, System.currentTimeMillis()) }
    }
    val recap = week?.recap
    val minutesShare = listOfNotNull(
        stringResource(R.string.stats_share_header),
        week?.let { stringResource(R.string.stats_share_minutes, it.minutes) },
    ).joinToString("\n")
    Column(Modifier.fillMaxSize().background(PageFill).statusBarsPadding()) {
        StatsTopBar(
            title = stringResource(R.string.stats_minutes_listened),
            onBack = { navController.popBackStack() },
            onShare = { statsShare(context, minutesShare) },
        )
        LazyColumn(contentPadding = PaddingValues(bottom = bottomBarsSpace())) {
            item(key = "headline") {
                val before = stringResource(R.string.stats_headline_you_listened)
                val after = stringResource(R.string.stats_headline_minutes, week?.minutes ?: 0L)
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = AppText)) { append(before); append(" ") }
                            withStyle(SpanStyle(color = StatsBlue)) { append(after) }
                        },
                        color = AppText, fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp,
                    )
                    val src = recap?.bySource.orEmpty()
                    Text(
                        stringResource(
                            R.string.recap_sources,
                            src[ListenHistory.Source.SPOTIFY] ?: 0,
                            src[ListenHistory.Source.DOWNLOAD] ?: 0,
                            src[ListenHistory.Source.LOCAL] ?: 0,
                        ),
                        color = AppMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp),
                    )
                }
            }
            item(key = "weekly") { WeeklyMinutesChart() }
            fun ranked(key: String, title: Int, list: List<ListenHistory.Ranked>) {
                if (list.isEmpty()) return
                item(key = "$key:title") { StatsSectionTitle(stringResource(title)) }
                itemsIndexed(list, key = { i, _ -> "$key:$i" }) { i, r ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        Text("${i + 1}", color = AppMuted, fontSize = 16.sp, modifier = Modifier.width(28.dp))
                        Cover(r.cover, Modifier.size(48.dp), RoundedCornerShape(4.dp))
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(r.name, color = AppText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOf(r.subtitle, stringResource(R.string.recap_plays, r.count))
                                    .filter { it.isNotBlank() }.joinToString(" \u2022 "),
                                color = AppMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            if (recap != null) {
                if (recap.listens == 0) item(key = "empty") {
                    Text(stringResource(R.string.recap_empty), color = AppMuted, fontSize = 14.sp,
                        modifier = Modifier.padding(20.dp))
                }
                ranked("tracks", R.string.recap_top_tracks, recap.topTracks)
                ranked("artists", R.string.recap_top_artists, recap.topArtists)
                ranked("albums", R.string.recap_top_albums, recap.topAlbums)
            }
            item(key = "note") {
                Text(stringResource(R.string.stats_local_note), color = AppMuted, fontSize = 12.sp, lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp))
            }
        }
    }
}
