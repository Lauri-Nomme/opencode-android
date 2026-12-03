package ai.opencode.feature.session.git

import ai.opencode.core.R as CoreR
import ai.opencode.core.store.Store
import ai.opencode.core.store.collectState
import ai.opencode.core.ui.OpenCodeIcon
import ai.opencode.core.ui.OpenCodeIconButton
import ai.opencode.core.ui.OpenCodeIconButtonStyle
import ai.opencode.core.ui.OpenCodeTextField
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.feature.session.R
import ai.opencode.server.OpenCodeServer
import ai.opencode.server.model.OpenCodeVcsFileStatus
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.opencode.core.ui.SFSymbol
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The session's repository: uncommitted changes from the VCS routes, and history read through
 * the session shell. A page, not a sheet, so a diff gets the whole screen.
 */
@Composable
fun SessionGitView(server: OpenCodeServer, directory: String, onClose: () -> Unit) {
    val store = remember(server, directory) { Store(SessionGitFeature.State(server, directory), SessionGitFeature()) }
    LaunchedEffect(store) { store.send(SessionGitFeature.Action.Loaded) }
    val state by store.collectState()
    val colors = OpenCodeTheme.colors
    BackHandler {
        if (state.detail != null) store.send(SessionGitFeature.Action.DetailClosed) else onClose()
    }
    Column(Modifier.fillMaxSize().background(colors.canvas).windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OpenCodeIconButton(
                symbol = SFSymbol.ChevronBackward,
                contentDescription = stringResource(CoreR.string.common_back),
                onClick = {
                    if (state.detail != null) store.send(SessionGitFeature.Action.DetailClosed) else onClose()
                },
                size = 44.dp,
                style = OpenCodeIconButtonStyle.Standard,
            )
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                val title = when (val detail = state.detail) {
                    is SessionGitFeature.Detail.File -> detail.title.substringAfterLast('/')
                    is SessionGitFeature.Detail.CommitDetail -> detail.commit.subject
                    null -> state.branch ?: stringResource(R.string.session_git_title)
                }
                Text(
                    title,
                    style = OpenCodeTextStyles.headline,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = when (val detail = state.detail) {
                    is SessionGitFeature.Detail.File -> detail.title
                    is SessionGitFeature.Detail.CommitDetail -> detail.commit.shortID
                    null -> state.root.trimEnd('/').substringAfterLast('/')
                }
                Text(
                    subtitle,
                    style = OpenCodeTextStyles.footnote,
                    color = colors.tertiaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OpenCodeIconButton(
                symbol = SFSymbol.ArrowClockwise,
                contentDescription = stringResource(R.string.session_git_refresh),
                onClick = { store.send(SessionGitFeature.Action.Refresh) },
                size = 44.dp,
                style = OpenCodeIconButtonStyle.Standard,
            )
        }
        when (val detail = state.detail) {
            null -> {
                Tabs(state.tab) { store.send(SessionGitFeature.Action.TabChanged(it)) }
                if (state.roots.size > 1) RootChips(state.root, state.roots) { store.send(SessionGitFeature.Action.RootSelected(it)) }
                when (state.tab) {
                    SessionGitFeature.Tab.Changes -> ChangesView(
                        state,
                        onFile = { store.send(SessionGitFeature.Action.FileTapped(it)) },
                        onRetry = { store.send(SessionGitFeature.Action.Refresh) },
                    )
                    SessionGitFeature.Tab.History -> HistoryView(
                        state,
                        onCommit = { store.send(SessionGitFeature.Action.CommitTapped(it)) },
                        onMore = { store.send(SessionGitFeature.Action.LoadMore) },
                        onQuery = { store.send(SessionGitFeature.Action.QueryChanged(it)) },
                        onRetry = { store.send(SessionGitFeature.Action.Refresh) },
                    )
                }
            }
            is SessionGitFeature.Detail.File -> DiffView(detail)
            is SessionGitFeature.Detail.CommitDetail -> CommitView(detail) { file ->
                store.send(SessionGitFeature.Action.CommitFileTapped(detail.commit, file))
            }
        }
    }
}

@Composable
private fun Tabs(selected: SessionGitFeature.Tab, onSelect: (SessionGitFeature.Tab) -> Unit) {
    val colors = OpenCodeTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TabLabel(stringResource(R.string.session_git_changes), selected == SessionGitFeature.Tab.Changes) { onSelect(SessionGitFeature.Tab.Changes) }
        TabLabel(stringResource(R.string.session_git_history), selected == SessionGitFeature.Tab.History) { onSelect(SessionGitFeature.Tab.History) }
        Spacer(Modifier.weight(1f))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
}

@Composable
private fun RootChips(selected: String, roots: List<String>, onSelect: (String) -> Unit) {
    val colors = OpenCodeTheme.colors
    LazyRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(roots, key = { it }) { root ->
            val isSelected = root == selected
            Text(
                root.trimEnd('/').substringAfterLast('/'),
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) colors.userBubble else Color.Transparent)
                    .clickable { onSelect(root) }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                style = OpenCodeTextStyles.footnote,
                color = if (isSelected) colors.text else colors.secondaryText,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TabLabel(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = OpenCodeTheme.colors
    Column(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text,
            style = OpenCodeTextStyles.subheadline.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) colors.text else colors.secondaryText,
        )
    }
}

@Composable
private fun Centered(text: String, error: Boolean = false, onRetry: (() -> Unit)? = null) {
    val colors = OpenCodeTheme.colors
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text,
                style = OpenCodeTextStyles.body,
                color = if (error) colors.danger else colors.secondaryText,
            )
            if (onRetry != null) {
                Text(
                    stringResource(R.string.session_git_retry),
                    Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onRetry).padding(horizontal = 14.dp, vertical = 8.dp),
                    style = OpenCodeTextStyles.subheadline,
                    color = colors.accent,
                )
            }
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
    }
}

@Composable
private fun ChangesView(state: SessionGitFeature.State, onFile: (String) -> Unit, onRetry: () -> Unit) {
    when {
        state.loading -> Loading()
        state.error != null -> Centered(state.error, error = true, onRetry = onRetry)
        state.changes.isEmpty() -> Centered(stringResource(R.string.session_git_no_changes))
        else -> LazyColumn(Modifier.fillMaxSize()) {
            items(state.changes, key = { it.file }) { file ->
                ChangeRow(file) { onFile(file.file) }
            }
        }
    }
}

@Composable
private fun ChangeRow(file: OpenCodeVcsFileStatus, onClick: () -> Unit) {
    val colors = OpenCodeTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val letter = when {
            file.isAdded -> "A"
            file.isDeleted -> "D"
            else -> "M"
        }
        val tint = when {
            file.isAdded -> colors.diffAddedText
            file.isDeleted -> colors.diffRemovedText
            else -> colors.warning
        }
        Text(letter, style = OpenCodeTextStyles.footnote.copy(fontWeight = FontWeight.Bold), color = tint, modifier = Modifier.width(12.dp))
        Text(
            file.file,
            Modifier.weight(1f),
            style = OpenCodeTextStyles.subheadline.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            color = colors.text,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
        )
        Text(
            "+${file.additions} −${file.deletions}",
            style = OpenCodeTextStyles.footnote.copy(fontFeatureSettings = "tnum"),
            color = colors.tertiaryText,
        )
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = 0.4f)))
}

@Composable
private fun HistoryView(
    state: SessionGitFeature.State,
    onCommit: (SessionGitFeature.Commit) -> Unit,
    onMore: () -> Unit,
    onQuery: (String) -> Unit,
    onRetry: () -> Unit,
) {
    when {
        state.historyLoading && state.commits.isEmpty() -> Loading()
        state.historyError != null && state.commits.isEmpty() -> Centered(state.historyError, error = true, onRetry = onRetry)
        state.commits.isEmpty() -> Column(Modifier.fillMaxSize()) {
            SearchField(state.query, onQuery)
            Centered(if (state.query.isBlank()) stringResource(R.string.session_git_no_commits) else stringResource(R.string.session_git_no_matches))
        }
        else -> LazyColumn(Modifier.fillMaxSize()) {
            item(key = "search") { SearchField(state.query, onQuery) }
            items(state.commits, key = { it.id }) { commit ->
                CommitRow(commit) { onCommit(commit) }
            }
            if (state.hasMoreCommits) {
                item {
                    Box(
                        Modifier.fillMaxWidth().clickable(enabled = !state.loadingMore, onClick = onMore).padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (state.loadingMore) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.session_git_load_more), style = OpenCodeTextStyles.subheadline, color = OpenCodeTheme.colors.accent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    val colors = OpenCodeTheme.colors
    OpenCodeTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = stringResource(R.string.session_git_search_placeholder),
        leadingIcon = { OpenCodeIcon(SFSymbol.Magnifyingglass, contentDescription = null, size = 18.dp, tint = colors.secondaryText) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun CommitRow(commit: SessionGitFeature.Commit, onClick: () -> Unit) {
    val colors = OpenCodeTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                commit.shortID,
                style = OpenCodeTextStyles.footnote.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                color = colors.accent,
            )
            Text(
                commit.subject,
                Modifier.weight(1f),
                style = OpenCodeTextStyles.subheadline,
                color = colors.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${commit.author} · ${relative(commit.date)}",
                Modifier.weight(1f),
                style = OpenCodeTextStyles.footnote,
                color = colors.tertiaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${commit.files}f  +${commit.additions} −${commit.deletions}",
                style = OpenCodeTextStyles.footnote.copy(fontFeatureSettings = "tnum"),
                color = colors.tertiaryText,
            )
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = 0.4f)))
}

@Composable
private fun CommitView(detail: SessionGitFeature.Detail.CommitDetail, onFile: (String) -> Unit) {
    val colors = OpenCodeTheme.colors
    when {
        detail.loading -> Loading()
        detail.error != null -> Centered(detail.error, error = true)
        else -> LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val body = detail.message.lineSequence().drop(1).joinToString("\n").trim()
                    if (body.isNotEmpty()) {
                        Text(body, style = OpenCodeTextStyles.body, color = colors.text)
                    }
                    Text(detail.commit.author + " · " + relative(detail.commit.date), style = OpenCodeTextStyles.footnote, color = colors.secondaryText)
                    Text(
                        "${detail.commit.files} files  +${detail.commit.additions} −${detail.commit.deletions}",
                        style = OpenCodeTextStyles.footnote.copy(fontFeatureSettings = "tnum"),
                        color = colors.tertiaryText,
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border))
            }
            items(detail.files, key = { it.file }) { file ->
                Row(
                    Modifier.fillMaxWidth().clickable { onFile(file.file) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        file.file,
                        Modifier.weight(1f),
                        style = OpenCodeTextStyles.subheadline.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                    Text(
                        "+${file.additions} −${file.deletions}",
                        style = OpenCodeTextStyles.footnote.copy(fontFeatureSettings = "tnum"),
                        color = colors.tertiaryText,
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.border.copy(alpha = 0.4f)))
            }
        }
    }
}

@Composable
private fun DiffView(detail: SessionGitFeature.Detail.File) {
    val colors = OpenCodeTheme.colors
    when {
        detail.loading -> Loading()
        detail.error != null -> Centered(detail.error, error = true)
        detail.lines.isEmpty() -> Centered(stringResource(R.string.session_git_binary))
        else -> LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(detail.lines) { _, line ->
                DiffRow(line)
            }
        }
    }
}

@Composable
private fun DiffRow(line: SessionGitFeature.DiffLine) {
    val colors = OpenCodeTheme.colors
    val fill = when (line.kind) {
        SessionGitFeature.DiffLine.Kind.Add -> colors.diffAddedFill
        SessionGitFeature.DiffLine.Kind.Remove -> colors.diffRemovedFill
        SessionGitFeature.DiffLine.Kind.Hunk -> colors.userBubble
        else -> Color.Transparent
    }
    val tint = when (line.kind) {
        SessionGitFeature.DiffLine.Kind.Add -> colors.diffAddedText
        SessionGitFeature.DiffLine.Kind.Remove -> colors.diffRemovedText
        SessionGitFeature.DiffLine.Kind.Hunk -> colors.secondaryText
        SessionGitFeature.DiffLine.Kind.Meta -> colors.tertiaryText
        else -> colors.text
    }
    Row(Modifier.fillMaxWidth().background(fill)) {
        Text(
            line.oldLine?.toString() ?: "",
            Modifier.width(38.dp).padding(end = 6.dp),
            style = OpenCodeTextStyles.footnote.copy(fontFamily = FontFamily.Monospace, fontSize = 10.sp),
            color = colors.tertiaryText,
            maxLines = 1,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
        Text(
            line.newLine?.toString() ?: "",
            Modifier.width(38.dp).padding(end = 8.dp),
            style = OpenCodeTextStyles.footnote.copy(fontFamily = FontFamily.Monospace, fontSize = 10.sp),
            color = colors.tertiaryText,
            maxLines = 1,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
        Text(
            line.text,
            Modifier.weight(1f),
            style = OpenCodeTextStyles.footnote.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
            color = tint,
        )
        Spacer(Modifier.width(12.dp))
    }
}

private val DATE = DateTimeFormatter.ofPattern("d MMM")

private fun relative(date: Instant?): String {
    if (date == null) return ""
    val ago = Duration.between(date, Instant.now())
    return when {
        ago.isNegative -> ""
        ago.toMinutes() < 60 -> "${ago.toMinutes()}m"
        ago.toHours() < 24 -> "${ago.toHours()}h"
        ago.toDays() < 7 -> "${ago.toDays()}d"
        else -> DATE.format(date.atZone(ZoneId.systemDefault()))
    }
}
