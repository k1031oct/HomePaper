package app.homepaper.prototype.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.homepaper.prototype.MainActivity
import app.homepaper.prototype.data.local.HomePaperDatabase
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.ScheduleDateCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class WidgetDisplaySummary(
    val todayLabel: String,
    val garbageHeadline: String,
    val garbageSubtext: String,
    val isGarbageToday: Boolean,
    val nearestDeadlineTitle: String?,
    val nearestDeadlineSubtext: String?,
    val hasAnyRules: Boolean,
)

class HomePaperGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val summary = loadWidgetSummary(context)
        provideContent {
            GlanceTheme {
                WidgetContent(summary = summary)
            }
        }
    }

    private suspend fun loadWidgetSummary(context: Context): WidgetDisplaySummary =
        withContext(Dispatchers.IO) {
            val today = AppDate.today()
            val dao = HomePaperDatabase.getInstance(context.applicationContext).dao()
            val rules = dao.getConfirmedRulesOnce()
            val exceptionsByRuleId = dao.getAllExceptionsOnce().groupBy { it.ruleId }

            if (rules.isEmpty()) {
                return@withContext WidgetDisplaySummary(
                    todayLabel = today.formatShortJapanese(),
                    garbageHeadline = "登録されたルールがありません",
                    garbageSubtext = "アプリで書類を取り込むかダミーデータでお試しください",
                    isGarbageToday = false,
                    nearestDeadlineTitle = null,
                    nearestDeadlineSubtext = null,
                    hasAnyRules = false,
                )
            }

            val garbageRules = rules.filter { it.category == RuleCategory.GARBAGE.name }
            val otherRules = rules.filter { it.category != RuleCategory.GARBAGE.name }

            val todayGarbage = ScheduleDateCalculator.occurrencesOnDate(
                rules = garbageRules,
                exceptionsByRuleId = exceptionsByRuleId,
                date = today,
                referenceDate = today,
            )

            val garbageHeadline: String
            val garbageSubtext: String
            val isGarbageToday: Boolean

            if (todayGarbage.isNotEmpty()) {
                isGarbageToday = true
                val names = todayGarbage.joinToString("・") { it.rule.name }
                garbageHeadline = "今日は「$names」の日"
                val timeHint = todayGarbage.firstOrNull { it.rule.timeWindow.isNotBlank() }?.rule?.timeWindow
                val subTag = if (todayGarbage.any { it.isSubstitute }) "振替日 " else ""
                garbageSubtext = "${subTag}${timeHint ?: "確定済みごみルール"}".trim()
            } else {
                isGarbageToday = false
                val nextGarbage = ScheduleDateCalculator.upcomingNextForEachRule(
                    rules = garbageRules,
                    exceptionsByRuleId = exceptionsByRuleId,
                    fromDate = today.plusDays(1),
                ).firstOrNull()

                if (nextGarbage != null) {
                    val remain = ScheduleDateCalculator.formatDaysRemaining(
                        today.daysUntil(nextGarbage.date)
                    )
                    garbageHeadline = "次回ごみ：${nextGarbage.rule.name}"
                    garbageSubtext = "${nextGarbage.date.formatShortJapanese()}（$remain）"
                } else {
                    garbageHeadline = "ごみ収集ルール未登録"
                    garbageSubtext = "アプリからごみルールを追加できます"
                }
            }

            val nearestDeadline = ScheduleDateCalculator.upcomingNextForEachRule(
                rules = otherRules,
                exceptionsByRuleId = exceptionsByRuleId,
                fromDate = today,
            ).firstOrNull()

            WidgetDisplaySummary(
                todayLabel = today.formatShortJapanese(),
                garbageHeadline = garbageHeadline,
                garbageSubtext = garbageSubtext,
                isGarbageToday = isGarbageToday,
                nearestDeadlineTitle = nearestDeadline?.rule?.name,
                nearestDeadlineSubtext = nearestDeadline?.let { occ ->
                    val remain = ScheduleDateCalculator.formatDaysRemaining(occ.daysFromReference)
                    "${occ.date.formatShortJapanese()}（$remain）"
                },
                hasAnyRules = true,
            )
        }
}

@Composable
private fun WidgetContent(summary: WidgetDisplaySummary) {
    val bgColor = if (summary.isGarbageToday) Color(0xFF0E5A50) else Color(0xFFF6F8F6)
    val primaryTextColor = if (summary.isGarbageToday) Color(0xFFFFFFFF) else Color(0xFF132420)
    val secondaryTextColor = if (summary.isGarbageToday) Color(0xFFD7EFE9) else Color(0xFF47605A)
    val cardBgColor = if (summary.isGarbageToday) Color(0xFF196E62) else Color(0xFFE7F0EC)

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(bgColor))
            .cornerRadius(16.dp)
            .clickable(actionStartActivity<MainActivity>())
            .padding(12.dp),
        verticalAlignment = Alignment.Vertical.Top,
        horizontalAlignment = Alignment.Horizontal.Start,
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Text(
                text = "HomePaper  ${summary.todayLabel}",
                style = TextStyle(
                    color = ColorProvider(secondaryTextColor),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
            )
        }

        Spacer(modifier = GlanceModifier.height(6.dp))

        Text(
            text = summary.garbageHeadline,
            style = TextStyle(
                color = ColorProvider(primaryTextColor),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 2,
        )

        Spacer(modifier = GlanceModifier.height(2.dp))

        Text(
            text = summary.garbageSubtext,
            style = TextStyle(
                color = ColorProvider(secondaryTextColor),
                fontSize = 12.sp,
            ),
            maxLines = 1,
        )

        if (summary.nearestDeadlineTitle != null && summary.nearestDeadlineSubtext != null) {
            Spacer(modifier = GlanceModifier.height(8.dp))
            Column(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(ColorProvider(cardBgColor))
                    .cornerRadius(10.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "直近の期限：${summary.nearestDeadlineTitle}",
                    style = TextStyle(
                        color = ColorProvider(primaryTextColor),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = summary.nearestDeadlineSubtext,
                    style = TextStyle(
                        color = ColorProvider(secondaryTextColor),
                        fontSize = 11.sp,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}
