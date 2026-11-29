package ai.opencode.feature.system.widgets.home

import ai.opencode.core.R as CoreR
import ai.opencode.core.strings.localized
import ai.opencode.feature.system.R
import ai.opencode.feature.system.SystemAction
import ai.opencode.feature.system.intents.AskOpenCodeActivity
import ai.opencode.feature.system.intents.OpenCodeControlKind
import ai.opencode.feature.system.intents.SystemActionActivity
import ai.opencode.feature.system.widgets.OpenCodeControls
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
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
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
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
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.unit.ColorProvider

/**
 * A shortcut for sending a prompt: the field opens Ask OpenCode, the mic starts a call, + opens a
 * new session, and each project chip opens a new session in that project.
 */
class AskWidget : HomeWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(ONE_ROW, MARKED, ONE_ROW_WIDE, TWO_ROWS, FULL, FULL_WIDE))

    @Composable
    override fun Content(data: HomeWidgetData) {
        val server = data.current
        val size = LocalSize.current
        when {
            server == null && size.height < FULL.height -> NotPairedRow(wide = size.width >= ONE_ROW_WIDE.width)
            server == null -> HomeWidgetNotPaired()
            size.width < ONE_ROW_WIDE.width -> OneRow(wide = false, mark = size.width >= MARKED.width)
            size.height < TWO_ROWS.height -> OneRow(wide = true)
            size.height < FULL.height -> TwoRows()
            else -> Full(data.currentServerKey, projects(server), slots = (size.width.value / CHIP_WIDTH).toInt())
        }
    }

    private companion object {
        val ONE_ROW = DpSize(110.dp, 40.dp)
        val MARKED = DpSize(140.dp, 40.dp)
        val ONE_ROW_WIDE = DpSize(250.dp, 40.dp)
        val TWO_ROWS = DpSize(250.dp, 96.dp)
        val FULL = DpSize(250.dp, 180.dp)
        val FULL_WIDE = DpSize(330.dp, 180.dp)
        const val CHIP_WIDTH = 105
    }
}

class AskWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AskWidget()
}

/** One session per project, newest first. */
private fun projects(server: HomeWidgetData.Server): List<HomeWidgetData.Session> {
    val seen = mutableSetOf<String>()
    val result = mutableListOf<HomeWidgetData.Session>()
    for (session in server.sessions.sortedByDescending { it.updatedAt }) {
        val id = session.projectID ?: continue
        if (seen.add(id)) result += session
    }
    return result
}

@Composable
private fun askAction(): Action = actionStartActivity(Intent(LocalContext.current, AskOpenCodeActivity::class.java))

@Composable
private fun controlAction(kind: String): Action = actionStartActivity(OpenCodeControls.intent(LocalContext.current, kind, null))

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
private fun Placeholder(text: String, modifier: GlanceModifier = GlanceModifier) {
    Text(text, modifier = modifier, style = HomeWidgetText.body(homeWidgetColors.secondaryText), maxLines = 1)
}

/** An icon in a 48 dp target; [primary] is the widget's one filled button. */
@Composable
private fun IconButton(drawable: Int, description: String, onClick: Action, primary: Boolean = false) {
    val colors = homeWidgetColors
    Box(
        modifier = GlanceModifier.size(48.dp).cornerRadius(8.dp).clickable(onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val icon = @Composable { tint: ColorProvider ->
            Image(ImageProvider(drawable), contentDescription = null, modifier = GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(tint))
        }
        if (primary) {
            HomeWidgetSurface(modifier = GlanceModifier.size(40.dp), fill = colors.primary, border = colors.primary) { icon(colors.onPrimary) }
        } else {
            icon(colors.secondaryText)
        }
    }
}

@Composable
private fun MicButton() {
    IconButton(CoreR.drawable.ms_mic, localized(R.string.system_start_call), controlAction(OpenCodeControlKind.START_CALL), primary = true)
}

@Composable
private fun NewSessionButton() {
    IconButton(CoreR.drawable.ms_add, localized(R.string.system_new_session), controlAction(OpenCodeControlKind.NEW_SESSION))
}

/** 2x1 and 4x1 at their shortest: the whole widget is the field. */
@Composable
private fun OneRow(wide: Boolean, mark: Boolean = true) {
    HomeWidgetCard(GlanceModifier.clickable(askAction())) {
        Row(modifier = GlanceModifier.fillMaxSize().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (mark) {
                Mark()
                Spacer(GlanceModifier.width(10.dp))
            }
            val text = if (wide) R.string.system_home_widget_ask_placeholder else R.string.system_home_widget_ask_placeholder_short
            Placeholder(localized(text), GlanceModifier.defaultWeight())
            if (wide) NewSessionButton()
            MicButton()
        }
    }
}

/** The field's text over its controls, as the desktop composer draws them. */
@Composable
private fun FieldContent() {
    Column(modifier = GlanceModifier.fillMaxSize().padding(4.dp)) {
        Placeholder(
            localized(R.string.system_home_widget_ask_placeholder),
            GlanceModifier.fillMaxWidth().defaultWeight().padding(start = 12.dp, end = 12.dp, top = 10.dp),
        )
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            NewSessionButton()
            Spacer(GlanceModifier.defaultWeight())
            MicButton()
        }
    }
}

/** 4x1: the whole widget is the field. */
@Composable
private fun TwoRows() {
    HomeWidgetCard(GlanceModifier.clickable(askAction())) { FieldContent() }
}

/** 4x2: a header, the field, and the newest projects. */
@Composable
private fun Full(serverKey: String?, projects: List<HomeWidgetData.Session>, slots: Int) {
    HomeWidgetCard {
        Column(modifier = GlanceModifier.fillMaxSize().padding(12.dp)) {
            HomeWidgetHeader(localized(R.string.system_ask_title), modifier = GlanceModifier.padding(horizontal = 4.dp))
            Spacer(GlanceModifier.height(10.dp))
            HomeWidgetSurface(
                modifier = GlanceModifier.fillMaxWidth().defaultWeight().clickable(askAction()),
                contentAlignment = Alignment.TopStart,
            ) { FieldContent() }
            if (projects.isNotEmpty()) {
                Spacer(GlanceModifier.height(8.dp))
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    for (index in 0 until maxOf(slots, 1)) {
                        val session = projects.getOrNull(index)
                        if (session == null) {
                            Spacer(GlanceModifier.defaultWeight())
                        } else {
                            ProjectChip(serverKey, session, GlanceModifier.defaultWeight())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectChip(serverKey: String?, session: HomeWidgetData.Session, modifier: GlanceModifier) {
    val name = session.projectName.orEmpty()
    val action = SystemAction(serverKey, SystemAction.Destination.Draft(session.projectID))
    Row(
        modifier = modifier.height(36.dp).cornerRadius(8.dp)
            .clickable(actionStartActivity(SystemActionActivity.intent(LocalContext.current, action)))
            .padding(horizontal = 6.dp)
            .semantics { contentDescription = localized(R.string.system_home_widget_ask_new_session_in, name) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HomeWidgetProjectBadge(session, size = 18.dp)
        Spacer(GlanceModifier.width(6.dp))
        Text(name, style = HomeWidgetText.body(), maxLines = 1)
    }
}

/** Not paired, too short for [HomeWidgetNotPaired]: the whole widget opens the app to pair. */
@Composable
private fun NotPairedRow(wide: Boolean) {
    val context = LocalContext.current
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return HomeWidgetCard {}
    val open = actionStartActivity(launch)
    HomeWidgetCard(GlanceModifier.clickable(open)) {
        if (!wide) {
            Box(modifier = GlanceModifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(localized(R.string.system_home_widget_pair), style = HomeWidgetText.title().copy(textAlign = TextAlign.Center), maxLines = 2)
            }
            return@HomeWidgetCard
        }
        Row(modifier = GlanceModifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Mark()
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(localized(R.string.system_home_widget_pair), style = HomeWidgetText.title(), maxLines = 1)
                Text(localized(R.string.system_home_widget_not_paired), style = HomeWidgetText.caption(), maxLines = 1)
            }
        }
    }
}
