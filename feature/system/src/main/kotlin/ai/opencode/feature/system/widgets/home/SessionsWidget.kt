package ai.opencode.feature.system.widgets.home

import ai.opencode.core.R as CoreR
import ai.opencode.core.strings.localized
import ai.opencode.core.strings.localizedPlural
import ai.opencode.feature.system.R
import ai.opencode.feature.system.ScopedID
import ai.opencode.feature.system.intents.OpenCodeControlKind
import ai.opencode.feature.system.widgets.OpenCodeControls
import ai.opencode.feature.system.widgets.home.HomeWidgetData.Session
import ai.opencode.feature.system.widgets.home.HomeWidgetData.Status
import android.appwidget.AppWidgetManager
import android.content.Context
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.Text

private val NARROW = 170.dp
private val WIDE = 220.dp
private val TIME_WIDTH = 280.dp
private val LIST_HEIGHT = 240.dp
private val HEADER_HEIGHT = 44.dp
private val ROW_HEIGHT = 48.dp
private val MORE_HEIGHT = 20.dp

/** The current server's sessions, needs you first, each row opening its session. */
class SessionsWidget : HomeWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    @Composable
    override fun Content(data: HomeWidgetData) {
        val key = data.currentServerKey
        val server = data.current
        if (key == null || server == null) return HomeWidgetNotPaired()
        val size = LocalSize.current
        val sessions = server.listed
        val now = System.currentTimeMillis()
        HomeWidgetCard {
            if (size.width < NARROW || (size.width < WIDE && size.height < LIST_HEIGHT)) {
                Compact(key, server, sessions, now, size.height)
            } else {
                Column(GlanceModifier.fillMaxSize().padding(start = 12.dp, end = 4.dp, bottom = 8.dp)) {
                    Header(server, sessions, now, size.width)
                    if (sessions.isEmpty()) {
                        Empty()
                    } else if (size.height >= LIST_HEIGHT) {
                        LazyColumn(GlanceModifier.fillMaxWidth().defaultWeight()) {
                            items(sessions, itemId = { it.id.hashCode().toLong() }) { session ->
                                SessionRow(key, server, session, now, divider = session != sessions.first(), showTime = size.width >= TIME_WIDTH)
                            }
                        }
                    } else {
                        Rows(key, server, sessions, now, size)
                    }
                }
            }
        }
    }

    companion object {
        /** A session reads as working for this long after the app or a push last saw it so. */
        const val WORKING_FRESH_MILLIS = 2 * 60_000L
    }
}

class SessionsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SessionsWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        SessionsRefresh.schedule(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        SessionsRefresh.cancel(context)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        SessionsRefresh.redrawWhenWorkingGoesStale(context)
    }
}

class SessionsRefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        SessionsRefresh.now(context)
    }
}

/** As many rows as fit, then a count of the rest. */
@Composable
private fun Rows(key: String, server: HomeWidgetData.Server, sessions: List<Session>, now: Long, size: DpSize) {
    val room = size.height - HEADER_HEIGHT - 10.dp
    var count = (room / (ROW_HEIGHT + 1.dp)).toInt()
    if (count < sessions.size) count = ((room - MORE_HEIGHT) / (ROW_HEIGHT + 1.dp)).toInt()
    count = count.coerceIn(1, sessions.size)
    for (index in 0 until count) SessionRow(key, server, sessions[index], now, divider = index > 0, showTime = size.width >= TIME_WIDTH)
    val more = sessions.size - count
    if (more > 0 && room >= (ROW_HEIGHT + 1.dp) * count + MORE_HEIGHT) {
        Text(
            localizedPlural(R.plurals.system_home_widget_sessions_more, more, more),
            modifier = GlanceModifier.height(MORE_HEIGHT).padding(top = 4.dp),
            style = HomeWidgetText.caption(homeWidgetColors.tertiaryText),
            maxLines = 1,
        )
    }
}

/** The 2x2 layout: the top session, with what needs you and what's working counted around it. */
@Composable
private fun Compact(key: String, server: HomeWidgetData.Server, sessions: List<Session>, now: Long, height: Dp) {
    val context = LocalContext.current
    val colors = homeWidgetColors
    val top = sessions.firstOrNull()
    val open = if (top == null) newSession(context) else openSession(context, key, top.id)
    Column(GlanceModifier.fillMaxSize().clickable(open).padding(12.dp)) {
        Row(GlanceModifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Mark()
            Spacer(GlanceModifier.defaultWeight())
            val waiting = sessions.count { it.status == Status.NeedsInput }
            if (server.refreshFailedAt != 0L) {
                Text(localized(R.string.system_home_widget_sessions_offline_short), style = HomeWidgetText.caption(colors.warning), maxLines = 1)
            } else if (waiting > 0) {
                HomeWidgetDot(colors.warning)
                Spacer(GlanceModifier.width(6.dp))
                Text(waiting.toString(), style = HomeWidgetText.caption(colors.text), maxLines = 1)
            }
        }
        Spacer(GlanceModifier.height(10.dp))
        if (top == null) {
            Text(localized(R.string.system_home_widget_sessions_empty), style = HomeWidgetText.body(colors.secondaryText), maxLines = 2)
            return@Column
        }
        HomeWidgetProjectBadge(top)
        Spacer(GlanceModifier.height(6.dp))
        Text(top.title, style = HomeWidgetText.title(), maxLines = if (height >= 160.dp) 2 else 1)
        StatusLine(server, top, now)
        if (height < 150.dp) return@Column
        Spacer(GlanceModifier.defaultWeight())
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val working = sessions.count { workingNow(server, it, now) }
            val text = if (working > 0) localizedPlural(R.plurals.system_home_widget_sessions_working, working, working) else ""
            Text(text, modifier = GlanceModifier.defaultWeight(), style = HomeWidgetText.caption(), maxLines = 1)
            if (sessions.size > 1) {
                Text(localized(R.string.system_home_widget_sessions_others, sessions.size - 1), style = HomeWidgetText.caption(colors.tertiaryText), maxLines = 1)
            }
        }
    }
}

@Composable
private fun Header(server: HomeWidgetData.Server, sessions: List<Session>, now: Long, width: Dp) {
    val context = LocalContext.current
    val colors = homeWidgetColors
    val offline = server.refreshFailedAt != 0L
    val detail = if (offline) localized(R.string.system_home_widget_sessions_offline, clock(context, server.syncedAt)) else summary(server, sessions, now)
    HomeWidgetHeader(
        localized(R.string.system_home_widget_sessions_title),
        modifier = GlanceModifier.height(HEADER_HEIGHT),
        detail = detail,
        detailColor = if (offline) colors.warning else colors.secondaryText,
    ) {
        if (width >= 260.dp) {
            IconControl(CoreR.drawable.ms_refresh, localized(R.string.system_home_widget_sessions_refresh), actionRunCallback<SessionsRefreshAction>())
        }
        if (width >= 300.dp) {
            IconControl(CoreR.drawable.ms_edit_square, localized(R.string.system_new_session), newSession(context))
        }
    }
}

private fun summary(server: HomeWidgetData.Server, sessions: List<Session>, now: Long): String {
    val waiting = sessions.count { it.status == Status.NeedsInput }
    val working = sessions.count { workingNow(server, it, now) }
    val needsYou = localizedPlural(R.plurals.system_home_widget_sessions_needs_you, waiting, waiting)
    val busy = localizedPlural(R.plurals.system_home_widget_sessions_working, working, working)
    return when {
        waiting > 0 && working > 0 -> localized(R.string.system_home_widget_sessions_summary, needsYou, busy)
        waiting > 0 -> needsYou
        working > 0 -> busy
        else -> ""
    }
}

@Composable
private fun Empty() {
    val context = LocalContext.current
    Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(localized(R.string.system_home_widget_sessions_empty), style = HomeWidgetText.body(homeWidgetColors.secondaryText), maxLines = 1)
        Spacer(GlanceModifier.height(10.dp))
        HomeWidgetButton(localized(R.string.system_new_session), newSession(context), primary = true)
    }
}

@Composable
private fun SessionRow(key: String, server: HomeWidgetData.Server, session: Session, now: Long, divider: Boolean, showTime: Boolean) {
    val context = LocalContext.current
    val colors = homeWidgetColors
    Column(GlanceModifier.fillMaxWidth().padding(end = 8.dp)) {
        if (divider) Box(GlanceModifier.fillMaxWidth().height(1.dp).background(colors.border)) {}
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(ROW_HEIGHT).clickable(openSession(context, key, session.id)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HomeWidgetProjectBadge(session)
            Spacer(GlanceModifier.width(10.dp))
            Column(GlanceModifier.defaultWeight()) {
                Text(session.title, style = HomeWidgetText.title(), maxLines = 1)
                StatusLine(server, session, now)
            }
            Spacer(GlanceModifier.width(8.dp))
            when (session.status) {
                Status.NeedsInput -> HomeWidgetDot(colors.warning)
                Status.Unread -> HomeWidgetDot(colors.accent)
                else -> {}
            }
            if (showTime) {
                Spacer(GlanceModifier.width(6.dp))
                Text(clock(context, session.updatedAt), style = HomeWidgetText.caption(colors.tertiaryText), maxLines = 1)
            }
        }
    }
}

/** The status word and the project, or just the project for an idle session. */
@Composable
private fun StatusLine(server: HomeWidgetData.Server, session: Session, now: Long) {
    val colors = homeWidgetColors
    val (word, color) = when (session.status) {
        Status.NeedsInput -> localized(R.string.system_home_widget_sessions_needs_input) to colors.warning
        Status.Working -> if (workingNow(server, session, now)) {
            localized(R.string.system_home_widget_sessions_working_now) to colors.secondaryText
        } else {
            localized(R.string.system_home_widget_sessions_last_seen_working) to colors.tertiaryText
        }
        Status.Unread -> localized(R.string.system_home_widget_sessions_done) to colors.secondaryText
        Status.Failed -> localized(R.string.system_home_widget_sessions_failed) to colors.danger
        Status.Idle -> null to colors.secondaryText
    }
    val project = session.projectName
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (word != null) Text(word, style = HomeWidgetText.caption(color), maxLines = 1)
        if (project != null) {
            val text = if (word == null) project else " · $project"
            Text(text, modifier = GlanceModifier.defaultWeight(), style = HomeWidgetText.caption(colors.tertiaryText), maxLines = 1)
        }
    }
}

private fun workingNow(server: HomeWidgetData.Server, session: Session, now: Long): Boolean =
    session.status == Status.Working && now - server.workingSeenAt(session) <= SessionsWidget.WORKING_FRESH_MILLIS

@Composable
private fun Mark() {
    Image(
        provider = ImageProvider(R.drawable.ic_opencode_mark),
        contentDescription = null,
        modifier = GlanceModifier.size(18.dp),
        colorFilter = ColorFilter.tint(homeWidgetColors.text),
    )
}

@Composable
private fun IconControl(icon: Int, label: String, onClick: Action) {
    Box(GlanceModifier.size(40.dp, 48.dp).clickable(onClick), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(icon),
            contentDescription = label,
            modifier = GlanceModifier.size(18.dp),
            colorFilter = ColorFilter.tint(homeWidgetColors.secondaryText),
        )
    }
}

private fun openSession(context: Context, key: String, id: String): Action =
    actionStartActivity(OpenCodeControls.intent(context, OpenCodeControlKind.OPEN_SESSION, ScopedID(key, id).rawValue))

private fun newSession(context: Context): Action =
    actionStartActivity(OpenCodeControls.intent(context, OpenCodeControlKind.NEW_SESSION, null))

/** A clock time today, otherwise a date: a widget can't tick, so never "2m ago". */
private fun clock(context: Context, millis: Long): String {
    val flags = if (DateUtils.isToday(millis)) {
        DateUtils.FORMAT_SHOW_TIME
    } else {
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR
    }
    return DateUtils.formatDateTime(context, millis, flags)
}
