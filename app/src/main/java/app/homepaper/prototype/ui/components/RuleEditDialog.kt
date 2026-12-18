package app.homepaper.prototype.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.homepaper.prototype.data.local.ScheduleExceptionEntity
import app.homepaper.prototype.data.local.ScheduleRuleEntity
import app.homepaper.prototype.domain.AppDate
import app.homepaper.prototype.domain.AppWeekday
import app.homepaper.prototype.domain.RecurrenceType
import app.homepaper.prototype.domain.RuleCategory
import app.homepaper.prototype.domain.ScheduleDateCalculator

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RuleEditDialog(
    initialRule: ScheduleRuleEntity,
    onDismiss: () -> Unit,
    onSave: (ScheduleRuleEntity) -> Unit,
) {
    var name by remember { mutableStateOf(initialRule.name) }
    var category by remember { mutableStateOf(RuleCategory.fromNameOrDefault(initialRule.category)) }
    var recurrence by remember { mutableStateOf(RecurrenceType.fromNameOrDefault(initialRule.recurrenceType)) }
    var selectedWeekdays by remember { mutableStateOf(AppWeekday.parseCsv(initialRule.weekdaysCsv).toSet()) }
    var selectedNthWeeks by remember { mutableStateOf(ScheduleDateCalculator.parseNthWeeks(initialRule.nthWeeksCsv).toSet()) }
    var selectedNthWeekday by remember { mutableStateOf(AppWeekday.fromCode(initialRule.nthWeekday) ?: AppWeekday.WED) }
    var selectedMonthParity by remember { mutableStateOf(initialRule.monthParity.trim().uppercase()) }
    var monthText by remember { mutableStateOf(initialRule.monthOfYear?.toString().orEmpty()) }
    var dayText by remember { mutableStateOf(if (initialRule.dayOfMonth == -1) "" else initialRule.dayOfMonth?.toString().orEmpty()) }
    var isEndOfMonth by remember { mutableStateOf(initialRule.dayOfMonth == -1) }
    var oneOffIso by remember { mutableStateOf(initialRule.oneOffDateIso.orEmpty()) }
    var timeWindow by remember { mutableStateOf(initialRule.timeWindow) }
    var notifyHourText by remember { mutableStateOf(initialRule.notifyHour.toString()) }
    var notifyMinuteText by remember { mutableStateOf(initialRule.notifyMinute.toString()) }
    var notifyDayBefore by remember { mutableStateOf(initialRule.notifyDayBefore) }
    var enabled by remember { mutableStateOf(initialRule.enabled) }
    var validationError by remember { mutableStateOf<String?>(null) }

    SharpDialog(
        onDismissRequest = onDismiss,
        title = "ルールの編集",
        buttons = {
            SharpTonalButton(text = "キャンセル", onClick = onDismiss)
            SharpPrimaryButton(
                text = "保存",
                onClick = {
                    val trimmedName = name.trim()
                    if (trimmedName.isEmpty()) {
                        validationError = "名称を入力してください。"
                        return@SharpPrimaryButton
                    }
                    val hour = notifyHourText.toIntOrNull()?.coerceIn(0, 23) ?: 7
                    val minute = notifyMinuteText.toIntOrNull()?.coerceIn(0, 59) ?: 30
                    val parsedMonth = monthText.toIntOrNull()?.takeIf { it in 1..12 }
                    val parsedDay = if (isEndOfMonth) -1 else dayText.toIntOrNull()?.takeIf { it in 1..31 }

                    if (recurrence == RecurrenceType.ONE_OFF && oneOffIso.isNotBlank() && AppDate.parseIso(oneOffIso) == null) {
                        validationError = "単発日付は YYYY-MM-DD 形式で入力してください。"
                        return@SharpPrimaryButton
                    }

                    onSave(
                        initialRule.copy(
                            name = trimmedName,
                            category = category.name,
                            recurrenceType = recurrence.name,
                            weekdaysCsv = if (recurrence == RecurrenceType.WEEKLY) AppWeekday.toCsv(selectedWeekdays) else "",
                            nthWeeksCsv = if (recurrence == RecurrenceType.NTH_WEEKDAY) ScheduleDateCalculator.formatNthWeeksCsv(selectedNthWeeks) else "",
                            nthWeekday = if (recurrence == RecurrenceType.NTH_WEEKDAY) selectedNthWeekday.code else "",
                            monthParity = if (recurrence == RecurrenceType.NTH_WEEKDAY) selectedMonthParity else "",
                            monthOfYear = if (recurrence == RecurrenceType.ANNUAL) parsedMonth else null,
                            dayOfMonth = if (recurrence == RecurrenceType.MONTHLY_DAY || recurrence == RecurrenceType.ANNUAL) parsedDay else null,
                            oneOffDateIso = if (recurrence == RecurrenceType.ONE_OFF) AppDate.parseIso(oneOffIso)?.toIsoString() else null,
                            timeWindow = timeWindow.trim(),
                            notifyHour = hour,
                            notifyMinute = minute,
                            notifyDayBefore = notifyDayBefore,
                            enabled = enabled,
                            needsReview = false,
                        )
                    )
                },
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SharpTextField(
                value = name,
                onValueChange = { name = it },
                label = "名称（例: 燃えるごみ、家賃確認）",
                singleLine = true,
            )

            Text("カテゴリ", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RuleCategory.entries.forEach { cat ->
                    SharpChoiceChip(
                        label = cat.labelJa,
                        selected = category == cat,
                        onClick = { category = cat },
                    )
                }
            }

            Text("繰り返し種別", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RecurrenceType.entries.forEach { type ->
                    SharpChoiceChip(
                        label = type.labelJa,
                        selected = recurrence == type,
                        onClick = { recurrence = type },
                    )
                }
            }

            when (recurrence) {
                RecurrenceType.WEEKLY -> {
                    Text("曜日を選択（複数選択可）", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppWeekday.entries.forEach { wd ->
                            SharpChoiceChip(
                                label = wd.shortJa,
                                selected = wd in selectedWeekdays,
                                onClick = {
                                    selectedWeekdays = if (wd in selectedWeekdays) {
                                        selectedWeekdays - wd
                                    } else {
                                        selectedWeekdays + wd
                                    }
                                },
                            )
                        }
                    }
                }

                RecurrenceType.NTH_WEEKDAY -> {
                    Text("第n週（複数・最終可）", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1 to "第1", 2 to "第2", 3 to "第3", 4 to "第4", 5 to "第5", -1 to "最終").forEach { (num, label) ->
                            SharpChoiceChip(
                                label = label,
                                selected = num in selectedNthWeeks,
                                onClick = {
                                    selectedNthWeeks = if (num in selectedNthWeeks) {
                                        selectedNthWeeks - num
                                    } else {
                                        selectedNthWeeks + num
                                    }
                                },
                            )
                        }
                    }
                    Text("曜日", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppWeekday.entries.forEach { wd ->
                            SharpChoiceChip(
                                label = wd.shortJa,
                                selected = selectedNthWeekday == wd,
                                onClick = { selectedNthWeekday = wd },
                            )
                        }
                    }
                    Text("対象月", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("" to "毎月", "ODD" to "奇数月", "EVEN" to "偶数月").forEach { (code, label) ->
                            SharpChoiceChip(
                                label = label,
                                selected = selectedMonthParity == code,
                                onClick = { selectedMonthParity = code },
                            )
                        }
                    }
                }

                RecurrenceType.MONTHLY_DAY -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("月末にする")
                        Switch(checked = isEndOfMonth, onCheckedChange = { isEndOfMonth = it })
                    }
                    if (!isEndOfMonth) {
                        SharpTextField(
                            value = dayText,
                            onValueChange = { dayText = it.filter(Char::isDigit).take(2) },
                            label = "日（1〜31）",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                        )
                    }
                }

                RecurrenceType.ANNUAL -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SharpTextField(
                            value = monthText,
                            onValueChange = { monthText = it.filter(Char::isDigit).take(2) },
                            label = "月（1〜12）",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        SharpTextField(
                            value = dayText,
                            onValueChange = { dayText = it.filter(Char::isDigit).take(2) },
                            label = "日（1〜31）",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                RecurrenceType.ONE_OFF -> {
                    SharpTextField(
                        value = oneOffIso,
                        onValueChange = { oneOffIso = it },
                        label = "予定日（YYYY-MM-DD）",
                        placeholder = AppDate.today().plusDays(7).toIsoString(),
                        singleLine = true,
                    )
                }
            }

            SharpTextField(
                value = timeWindow,
                onValueChange = { timeWindow = it },
                label = "時間帯・目安（例: 朝8:30まで）",
                singleLine = true,
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RectangleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("通知設定", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SharpTextField(
                            value = notifyHourText,
                            onValueChange = { notifyHourText = it.filter(Char::isDigit).take(2) },
                            label = "通知 時 (0-23)",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        SharpTextField(
                            value = notifyMinuteText,
                            onValueChange = { notifyMinuteText = it.filter(Char::isDigit).take(2) },
                            label = "通知 分 (0-59)",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("前日に通知する", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = notifyDayBefore, onCheckedChange = { notifyDayBefore = it })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("通知を有効にする", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = enabled, onCheckedChange = { enabled = it })
                    }
                }
            }

            if (validationError != null) {
                SharpFeedbackBlock(text = validationError!!, isError = true)
            }
        }
    }
}

@Composable
fun ExceptionsManageDialog(
    rule: ScheduleRuleEntity,
    exceptions: List<ScheduleExceptionEntity>,
    onDismiss: () -> Unit,
    onAddException: (ScheduleExceptionEntity) -> Unit,
    onDeleteException: (Long) -> Unit,
) {
    var skipDateIso by remember { mutableStateOf("") }
    var substituteDateIso by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    SharpDialog(
        onDismissRequest = onDismiss,
        title = "休止・振替日の設定（${rule.name}）",
        buttons = {
            SharpPrimaryButton(text = "閉じる", onClick = onDismiss)
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 440.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (exceptions.isEmpty()) {
                Text(
                    text = "登録済みの例外・振替はありません。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                exceptions.forEach { ex ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RectangleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = buildString {
                                        append("休止: ${ex.skipDateIso}")
                                        if (!ex.substituteDateIso.isNullOrBlank()) {
                                            append(" → 振替: ${ex.substituteDateIso}")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                if (ex.reason.isNotBlank()) {
                                    Text(
                                        text = ex.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(onClick = { onDeleteException(ex.id) }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "例外を削除",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            Text("新しい例外を追加", style = MaterialTheme.typography.labelLarge)
            SharpTextField(
                value = skipDateIso,
                onValueChange = { skipDateIso = it },
                label = "休止日（YYYY-MM-DD・必須）",
                placeholder = AppDate.today().plusDays(7).toIsoString(),
                singleLine = true,
            )
            SharpTextField(
                value = substituteDateIso,
                onValueChange = { substituteDateIso = it },
                label = "振替日（YYYY-MM-DD・任意）",
                placeholder = "休止のみなら空欄",
                singleLine = true,
            )
            SharpTextField(
                value = reason,
                onValueChange = { reason = it },
                label = "理由（例: 年末年始休止、祝日振替）",
                singleLine = true,
            )

            if (errorMsg != null) {
                SharpFeedbackBlock(text = errorMsg!!, isError = true)
            }

            SharpTonalButton(
                text = "この休止・振替を追加",
                onClick = {
                    val parsedSkip = AppDate.parseIso(skipDateIso)
                    if (parsedSkip == null) {
                        errorMsg = "休止日を YYYY-MM-DD 形式で入力してください。"
                        return@SharpTonalButton
                    }
                    val parsedSub = if (substituteDateIso.isBlank()) {
                        null
                    } else {
                        AppDate.parseIso(substituteDateIso) ?: run {
                            errorMsg = "振替日は YYYY-MM-DD 形式で入力してください。"
                            return@SharpTonalButton
                        }
                    }
                    errorMsg = null
                    onAddException(
                        ScheduleExceptionEntity(
                            ruleId = rule.id,
                            skipDateIso = parsedSkip.toIsoString(),
                            substituteDateIso = parsedSub?.toIsoString(),
                            reason = reason.trim(),
                        )
                    )
                    skipDateIso = ""
                    substituteDateIso = ""
                    reason = ""
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
