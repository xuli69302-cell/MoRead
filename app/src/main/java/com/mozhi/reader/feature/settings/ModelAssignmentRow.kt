package com.mozhi.reader.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DataArray
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mozhi.reader.core.database.entity.AiModelEntity
import com.mozhi.reader.core.database.entity.AiProviderEntity
import com.mozhi.reader.core.database.entity.ModelRole

/** 模型绑定行：阅读翻译等入口复用，展示当前生效模型并允许改选。 */
@Composable
internal fun ModelAssignmentRow(
    role: ModelRole,
    models: List<AiModelEntity>,
    providersById: Map<Long, AiProviderEntity>,
    selectedModelId: Long?,
    fallback: AiModelEntity?,
    enabled: Boolean = true,
    onSelect: (Long?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = models.firstOrNull { it.id == selectedModelId }
    val invalidAssignment = selectedModelId != null && selected == null
    val effective = if (selectedModelId == null) fallback else selected
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClickLabel = "选择${role.label()}模型") { expanded = true }
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (effective != null) ModelIdentityIcon(effective.modelName, effective.type)
        else AiIdentityIcon(null, role.icon())
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(role.label(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                effective?.modelName ?: if (invalidAssignment) "已分配模型不可用" else role.unassignedLabel(),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (effective != null) "${if (selected == null) "跟随默认 · " else ""}${providersById[effective.providerId]?.name.orEmpty()}"
                else if (invalidAssignment) "请重新选择模型或检查供应商配置" else role.purpose(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (expanded) {
        val choices = listOf(SettingChoice("", role.unassignedLabel(), role.purpose(), role.icon())) + models.map { model ->
            SettingChoice(
                model.id.toString(),
                model.modelName,
                providersById[model.providerId]?.name.orEmpty(),
                model.type.icon(),
                modelBrand(model.modelName)
            )
        }
        SettingChoiceDialog("选择${role.label()}模型", choices, selectedModelId?.toString().orEmpty(), { expanded = false }) {
            expanded = false
            onSelect(it.toLongOrNull())
        }
    }
}

internal fun ModelRole.label(): String = when (this) {
    ModelRole.TRANSLATION -> "阅读翻译"
    ModelRole.CHAT -> "主对话"
    ModelRole.CHEAP -> "批量任务"
    ModelRole.SUGGESTION -> "建议回复"
    ModelRole.PROACTIVE_ANNOTATION -> "主动段评"
    ModelRole.EMBEDDING -> "Embedding"
    ModelRole.RERANK -> "Rerank（可选）"
    ModelRole.TTS -> "语音朗读"
    ModelRole.IMAGE -> "生图"
}

private fun ModelRole.unassignedLabel(): String = when (this) {
    ModelRole.TRANSLATION -> "跟随主对话模型"
    ModelRole.PROACTIVE_ANNOTATION -> "跟随批量任务（cheap）"
    ModelRole.SUGGESTION -> "跟随默认模型"
    ModelRole.RERANK -> "使用本地排序"
    else -> "选择模型"
}

private fun ModelRole.icon(): ImageVector = when (this) {
    ModelRole.TRANSLATION -> Icons.Outlined.Translate
    ModelRole.CHAT -> Icons.Outlined.ChatBubbleOutline
    ModelRole.CHEAP -> Icons.Outlined.Bolt
    ModelRole.PROACTIVE_ANNOTATION -> Icons.Outlined.EditNote
    ModelRole.SUGGESTION -> Icons.Outlined.Lightbulb
    ModelRole.EMBEDDING -> Icons.Outlined.DataArray
    ModelRole.RERANK -> Icons.Outlined.Sort
    ModelRole.TTS -> Icons.Outlined.GraphicEq
    ModelRole.IMAGE -> Icons.Outlined.Image
}

private fun ModelRole.purpose(): String = when (this) {
    ModelRole.TRANSLATION -> "中英对照与选文翻译；未分配时使用主对话模型"
    ModelRole.CHAT -> "角色对话与问答"
    ModelRole.CHEAP -> "摘要、索引等后台任务"
    ModelRole.SUGGESTION -> "输入框上方的快捷回复，不选就用批量任务模型"
    ModelRole.PROACTIVE_ANNOTATION -> "自动随读批注，未分配时使用 cheap"
    ModelRole.EMBEDDING -> "全文与想法检索"
    ModelRole.RERANK -> "书内检索候选重排"
    ModelRole.TTS -> "听书语音合成"
    ModelRole.IMAGE -> "角色头像与插图"
}
