package ai.opencode.feature.system.widgets.home

import ai.opencode.core.strings.localized
import ai.opencode.core.strings.localizedPlural
import ai.opencode.feature.system.R
import ai.opencode.feature.system.intents.SystemActionActivity
import ai.opencode.feature.system.notifications.PushNotifications
import ai.opencode.feature.system.notifications.PushShown
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionSendBroadcast
import androidx.glance.appwidget.action.actionStartActivity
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
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider

/** The oldest permission or question waiting for the person, with the buttons that answer it. */
class NeedsYouWidget : HomeWidget() {
    override val sizeMode = SizeMode.Exact

    @Composable
    override fun Content(data: HomeWidgetData) {
        val server = data.current
        if (server == null) {
            HomeWidgetNotPaired()
            return
        }
        val size = LocalSize.current
        val request = server.requests.firstOrNull()
        val scale = LocalContext.current.resources.configuration.fontScale
        val shown = request?.let { PushShown.from(it.message, codeColumns(size.width.value, scale)) }
        val sessionID = request?.message?.sessionID
        HomeWidgetCard {
            if (size.width.value < WIDE_WIDTH) {
                Count(server, size)
            } else if (request == null || shown == null || sessionID == null) {
                CaughtUp(server)
            } else {
                Waiting(server, request, shown, sessionID, size)
            }
        }
    }
}

class NeedsYouWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NeedsYouWidget()
}

/** The small size: how many requests wait, and from which projects. */
@Composable
private fun Count(server: HomeWidgetData.Server, size: DpSize) {
    val context = LocalContext.current
    val colors = homeWidgetColors
    val scale = context.resources.configuration.fontScale
    val first = server.requests.firstOrNull()
    val sessionID = first?.message?.sessionID
    val open = if (first != null && sessionID != null) openSession(context, first.ref, sessionID) else openApp(context)
    Column(modifier = GlanceModifier.fillMaxSize().padding(PADDING.dp).clickable(open)) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Mark(18)
            Spacer(GlanceModifier.defaultWeight())
            if (sessionID != null) HomeWidgetDot(colors.warning)
        }
        Spacer(GlanceModifier.defaultWeight())
        if (sessionID == null) {
            CaughtUpText(server, Alignment.Horizontal.Start)
            return@Column
        }
        val count = server.requests.size
        Text("$count", style = TextStyle(color = colors.text, fontSize = 40.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        Text(localized(R.string.system_home_widget_needs_you_waiting), style = HomeWidgetText.caption(), maxLines = 1)
        // The badges are the first thing to go when the mark, the count and its label fill the height.
        val room = size.height.value - 2 * PADDING - 18 - 66 * scale
        val fit = ((size.width.value - 2 * PADDING + 4) / 24).toInt()
        val badges = projects(server).take(fit)
        if (room < 30 || badges.isEmpty()) return@Column
        Spacer(GlanceModifier.height(8.dp))
        Row {
            for (session in badges) {
                Box(modifier = GlanceModifier.padding(end = 4.dp)) { HomeWidgetProjectBadge(session) }
            }
        }
    }
}

/** One session for each project with a request waiting, oldest request first. */
private fun projects(server: HomeWidgetData.Server): List<HomeWidgetData.Session> {
    val result = mutableListOf<HomeWidgetData.Session>()
    for (request in server.requests) {
        val session = server.sessions.firstOrNull { it.id == request.message.sessionID } ?: continue
        if (result.any { it.projectName == session.projectName }) continue
        result += session
    }
    return result.take(MAXIMUM_BADGES)
}

@Composable
private fun CaughtUp(server: HomeWidgetData.Server) {
    val context = LocalContext.current
    Column(
        modifier = GlanceModifier.fillMaxSize().padding(PADDING.dp).clickable(openApp(context)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Mark(28, homeWidgetColors.tertiaryText)
        Spacer(GlanceModifier.height(10.dp))
        CaughtUpText(server, Alignment.Horizontal.CenterHorizontally)
    }
}

@Composable
private fun CaughtUpText(server: HomeWidgetData.Server, alignment: Alignment.Horizontal) {
    val working = server.sessions.count { it.status == HomeWidgetData.Status.Working }
    Column(horizontalAlignment = alignment) {
        Text(localized(R.string.system_home_widget_needs_you_caught_up), style = HomeWidgetText.title(), maxLines = 2)
        if (working > 0) {
            Text(localizedPlural(R.plurals.system_home_widget_needs_you_working, working, working), style = HomeWidgetText.caption(), maxLines = 1)
        }
    }
}

/** The wide sizes: the oldest request with the buttons that answer it. */
@Composable
private fun Waiting(server: HomeWidgetData.Server, request: HomeWidgetData.Request, shown: PushShown, sessionID: String, size: DpSize) {
    val context = LocalContext.current
    val colors = homeWidgetColors
    val scale = context.resources.configuration.fontScale
    val width = size.width.value - 2 * PADDING
    val message = request.message
    val target = PushNotifications.Target(request.ref, request.key, sessionID, shown.title)
    val open = openSession(context, request.ref, sessionID)
    val session = server.sessions.firstOrNull { it.id == sessionID }
    // The height left for the request once the padding, the header and the gaps around the body are taken.
    val body = size.height.value - 2 * PADDING - maxOf(20f, 19 * scale) - 6 - 10
    val summary = 17 * scale + 6 + CODE_INSET

    val buttons = mutableListOf<Pair<String, Action>>()
    var primary = -1
    val footer = mutableListOf<Pair<String, Action>>()
    var codeLines = 0
    // Wrapped here, so the system's own break points (after "/", before ".") never apply.
    val code = mutableListOf<String>()
    for (line in shown.code) {
        for (wrapped in PushShown.wrapped(line, codeColumns(size.width.value, scale))) code += wrapped.replace(' ', '\u00A0')
    }
    val permission = message.permission
    val form = message.form
    val field = form?.fields?.firstOrNull()
    val canAnswer = PushShown.Action.Open !in shown.actions
    if (shown.kind == PushShown.Kind.Permission && permission != null && canAnswer) {
        for (action in shown.actions) {
            val label: Int
            val decision: String
            when (action) {
                PushShown.Action.Deny -> { label = R.string.system_push_action_deny; decision = "reject" }
                PushShown.Action.AlwaysAllow -> { label = R.string.system_push_action_always_allow; decision = "always" }
                PushShown.Action.Allow -> { label = R.string.system_home_widget_needs_you_allow_once; decision = "once" }
                else -> continue
            }
            if (decision == "once") primary = buttons.size
            buttons += localized(label) to actionSendBroadcast(PushNotifications.permissionIntent(context, target, permission, decision))
        }
        codeLines = ((body - summary - buttonsHeight(buttons, primary, width, scale)) / (CODE_LINE * scale)).toInt()
        // Nothing is allowed without the whole command in view.
        if (code.size > codeLines) buttons.clear()
    } else if (shown.kind == PushShown.Kind.Question && form != null && field != null && canAnswer) {
        for ((index, row) in shown.rows.withIndex()) {
            buttons += row.label to actionSendBroadcast(PushNotifications.answerIntent(context, target, form, field, row.value, "row$index"))
        }
        if (shown.more > 0) footer += localizedPlural(R.plurals.system_push_question_more_options, shown.more, shown.more) to open
        if (PushShown.Action.AnswerTyped in shown.actions) footer += localized(R.string.system_home_widget_needs_you_type_reply) to open
        // The footer only opens the session, as the question itself does, so it goes first.
        val text = textLines(shown.text, width, scale) * BODY_LINE * scale
        if (text > body - buttonsHeight(buttons, primary, width, scale) - BUTTON - 6) footer.clear()
        if (text > body - buttonsHeight(buttons, primary, width, scale)) buttons.clear()
    }
    if (buttons.isEmpty() && footer.isEmpty()) {
        buttons += localized(R.string.system_push_action_open) to open
        primary = 0
        codeLines = ((body - summary - BUTTON) / (CODE_LINE * scale)).toInt()
    }

    Column(modifier = GlanceModifier.fillMaxSize().padding(PADDING.dp)) {
        Row(modifier = GlanceModifier.fillMaxWidth().clickable(open), verticalAlignment = Alignment.CenterVertically) {
            if (session != null) {
                HomeWidgetProjectBadge(session)
                Spacer(GlanceModifier.width(8.dp))
            }
            Text(shown.title, modifier = GlanceModifier.defaultWeight(), style = HomeWidgetText.title(), maxLines = 1)
            if (server.requests.size > 1) {
                Spacer(GlanceModifier.width(8.dp))
                val position = localized(R.string.system_home_widget_needs_you_position, 1, server.requests.size)
                Text(position, style = HomeWidgetText.caption(colors.tertiaryText), maxLines = 1)
            }
        }
        Spacer(GlanceModifier.height(6.dp))
        Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight().clickable(open)) {
            if (shown.kind == PushShown.Kind.Permission) {
                Text(shown.expandedText, style = HomeWidgetText.body(colors.secondaryText), maxLines = 1)
                if (code.isNotEmpty() && codeLines > 0) {
                    Spacer(GlanceModifier.height(6.dp))
                    HomeWidgetCode(code.joinToString("\n"), maxLines = codeLines)
                }
            } else {
                val room = (body - buttonsHeight(buttons, primary, width, scale)) / (BODY_LINE * scale)
                Text(shown.text, style = HomeWidgetText.body().copy(fontWeight = FontWeight.Medium), maxLines = maxOf(1, room.toInt()))
            }
        }
        Spacer(GlanceModifier.height(10.dp))
        if (request.answering) {
            Box(modifier = GlanceModifier.fillMaxWidth().height(BUTTON.dp), contentAlignment = Alignment.Center) {
                Text(localized(R.string.system_home_widget_needs_you_sending), style = HomeWidgetText.caption(), maxLines = 1)
            }
            return@Column
        }
        Buttons(buttons, primary, width, scale)
        if (footer.isNotEmpty()) {
            Spacer(GlanceModifier.height(6.dp))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                for ((label, action) in footer) {
                    Box(modifier = GlanceModifier.defaultWeight().height(BUTTON.dp).clickable(action), contentAlignment = Alignment.Center) {
                        Text(label, style = HomeWidgetText.caption(), maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * Side by side in equal widths when every label fits, else at their own widths with the filled one (if any) taking the rest,
 * else the others side by side above the filled one, else one per line.
 */
@Composable
private fun Buttons(buttons: List<Pair<String, Action>>, primary: Int, width: Float, scale: Float) {
    val equal = fitsEqually(buttons, width, scale)
    if (equal || fitsInARow(buttons, width, scale)) {
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            for ((index, button) in buttons.withIndex()) {
                if (index > 0) Spacer(GlanceModifier.width(6.dp))
                val modifier = if (equal || primary < 0 || index == primary) GlanceModifier.defaultWeight() else GlanceModifier.width(buttonWidth(button.first, scale).dp)
                HomeWidgetButton(button.first, button.second, modifier, primary = index == primary)
            }
        }
        return
    }
    val others = buttons.filterIndexed { index, _ -> index != primary }
    if (primary >= 0 && others.size > 1 && fitsEqually(others, width, scale)) {
        Column(modifier = GlanceModifier.fillMaxWidth()) {
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                for ((index, button) in others.withIndex()) {
                    if (index > 0) Spacer(GlanceModifier.width(6.dp))
                    HomeWidgetButton(button.first, button.second, GlanceModifier.defaultWeight())
                }
            }
            Spacer(GlanceModifier.height(6.dp))
            HomeWidgetButton(buttons[primary].first, buttons[primary].second, GlanceModifier.fillMaxWidth(), primary = true)
        }
        return
    }
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        for ((index, button) in buttons.withIndex()) {
            if (index > 0) Spacer(GlanceModifier.height(6.dp))
            HomeWidgetButton(button.first, button.second, GlanceModifier.fillMaxWidth(), primary = index == primary)
        }
    }
}

private fun fitsEqually(buttons: List<Pair<String, Action>>, width: Float, scale: Float): Boolean {
    var widest = 0f
    for ((label, _) in buttons) widest = maxOf(widest, buttonWidth(label, scale))
    return buttons.size * (widest + 6) - 6 <= width
}

private fun fitsInARow(buttons: List<Pair<String, Action>>, width: Float, scale: Float): Boolean {
    var needed = -6f
    for ((label, _) in buttons) needed += buttonWidth(label, scale) + 6
    return needed <= width
}

/** The label at the button text's average character width, with the button's padding and hairline. */
private fun buttonWidth(label: String, scale: Float): Float = label.length * LABEL_CHARACTER * scale + 32

private fun buttonsHeight(buttons: List<Pair<String, Action>>, primary: Int, width: Float, scale: Float): Float {
    if (buttons.isEmpty()) return 0f
    if (fitsEqually(buttons, width, scale) || fitsInARow(buttons, width, scale)) return BUTTON
    val others = buttons.filterIndexed { index, _ -> index != primary }
    if (primary >= 0 && others.size > 1 && fitsEqually(others, width, scale)) return 2 * BUTTON + 6
    return buttons.size * (BUTTON + 6) - 6
}

/** Roughly how many lines [text] wraps to in the body style. */
private fun textLines(text: String, width: Float, scale: Float): Int {
    val perLine = maxOf(1, (width / (BODY_CHARACTER * scale)).toInt())
    return (text.length + perLine - 1) / perLine
}

/** How many monospaced characters fit across the code box at the widget's [width]. */
private fun codeColumns(width: Float, scale: Float): Int = ((width - 2 * PADDING - CODE_INSET) / (CODE_CHARACTER * scale)).toInt()

@Composable
private fun Mark(size: Int, color: ColorProvider = homeWidgetColors.text) {
    Image(
        provider = ImageProvider(R.drawable.ic_opencode_mark),
        contentDescription = null,
        modifier = GlanceModifier.size(size.dp),
        colorFilter = ColorFilter.tint(color),
    )
}

private fun openSession(context: Context, ref: String, sessionID: String): Action =
    actionStartActivity(SystemActionActivity.pushIntent(context, ref, sessionID))

private fun openApp(context: Context): Action =
    actionStartActivity(requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName)))

private const val PADDING = 12
private const val WIDE_WIDTH = 250f
private const val MAXIMUM_BADGES = 6
private const val BUTTON = 40f
private const val BODY_LINE = 18f
private const val BODY_CHARACTER = 7f
private const val LABEL_CHARACTER = 7.2f
private const val CODE_LINE = 16f
// A monospaced 12sp advance is 7.2dp; the margin keeps a wrapped line from wrapping again.
private const val CODE_CHARACTER = 7.6f
private const val CODE_INSET = 16f
