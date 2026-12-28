package com.nanocam.app

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class CoachTab(val label: String) { LESSONS("课程"), RECIPES("场景配方"), PLAN("四周计划") }

@Composable
fun CoachScreen(onBack: () -> Unit) {
    var tab by remember { mutableStateOf(CoachTab.LESSONS) }
    var expandedTopic by remember { mutableStateOf<String?>(CoachContent.topics.first().id) }
    var expandedRecipe by remember { mutableStateOf<String?>(CoachContent.recipes.first().id) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Ink)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                onClick = onBack,
                size = 40.dp,
                container = Panel,
                tint = TextPrimary,
                borderColor = PanelStroke,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "摄影学院",
                    color = TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = "看得懂参数 · 拍得出画面 · 调得出风格",
                    color = TextMuted,
                    fontSize = 11.sp,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(BananaSoft)
                    .border(1.dp, Banana.copy(alpha = 0.3f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text("Coach", color = Banana, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CoachTab.entries.forEach { item ->
                val selected = item == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) Banana else Panel)
                        .border(
                            1.dp,
                            if (selected) Banana else PanelStroke,
                            RoundedCornerShape(14.dp),
                        )
                        .clickable { tab = item }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = item.label,
                        color = if (selected) BananaInk else TextMuted,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (tab) {
                CoachTab.LESSONS -> {
                    item {
                        TipCard(
                            title = "怎么用这套课程",
                            body = "先读一节，再带着一个练习去拍。每次只练一个变量（比如只改曝光补偿），比一次乱调十个参数进步快得多。完成练习后，回到 NanoCam 创作台用暗房调色检验成果。",
                            accent = Banana,
                        )
                    }
                    items(CoachContent.topics, key = { it.id }) { topic ->
                        val expanded = expandedTopic == topic.id
                        CoachExpandableCard(
                            expanded = expanded,
                            onClick = { expandedTopic = if (expanded) null else topic.id },
                            header = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(BananaSoft)
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                    ) {
                                        Text(topic.category, color = Banana, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text("约 ${topic.readMinutes} 分钟", color = TextFaint, fontSize = 11.sp)
                                }
                                Spacer(Modifier.height(7.dp))
                                Text(topic.title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                                Spacer(Modifier.height(3.dp))
                                Text(topic.subtitle, color = TextMuted, fontSize = 12.sp, lineHeight = 18.sp)
                            },
                        ) {
                            Text(
                                text = topic.body,
                                color = TextPrimary.copy(alpha = 0.92f),
                                fontSize = 13.sp,
                                lineHeight = 22.sp,
                            )
                            Spacer(Modifier.height(12.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Banana.copy(alpha = 0.08f))
                                    .border(1.dp, Banana.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
                                    .padding(12.dp),
                            ) {
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Rounded.School,
                                            contentDescription = null,
                                            tint = Banana,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("今天就去练", color = Banana, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    Text(topic.practice, color = TextPrimary, fontSize = 12.sp, lineHeight = 19.sp)
                                }
                            }
                        }
                    }
                }

                CoachTab.RECIPES -> {
                    items(CoachContent.recipes, key = { it.id }) { recipe ->
                        val expanded = expandedRecipe == recipe.id
                        CoachExpandableCard(
                            expanded = expanded,
                            onClick = { expandedRecipe = if (expanded) null else recipe.id },
                            header = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(BananaSoft)
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                    ) {
                                        Text(recipe.scene, color = Banana, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Spacer(Modifier.height(7.dp))
                                Text(recipe.title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                                Spacer(Modifier.height(3.dp))
                                Text(recipe.summary, color = TextMuted, fontSize = 12.sp, lineHeight = 18.sp)
                            },
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                recipe.settings.forEach { (label, value) ->
                                    Row(verticalAlignment = Alignment.Top) {
                                        Text(
                                            text = label,
                                            color = Banana,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.width(88.dp),
                                        )
                                        Text(value, color = TextPrimary, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("拍摄步骤", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(5.dp))
                            recipe.steps.forEachIndexed { index, step ->
                                Row(Modifier.padding(bottom = 5.dp), verticalAlignment = Alignment.Top) {
                                    Text(
                                        text = "${index + 1}.",
                                        color = Banana,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.width(20.dp),
                                    )
                                    Text(step, color = TextPrimary.copy(alpha = 0.9f), fontSize = 12.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
                                }
                            }
                            recipe.warning?.let { warning ->
                                Spacer(Modifier.height(6.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Warning.copy(alpha = 0.10f))
                                        .border(1.dp, Warning.copy(alpha = 0.26f), RoundedCornerShape(12.dp))
                                        .padding(10.dp),
                                ) {
                                    Text("⚠ $warning", color = Warning, fontSize = 12.sp, lineHeight = 18.sp)
                                }
                            }
                        }
                    }
                }

                CoachTab.PLAN -> {
                    item {
                        TipCard(
                            title = "四周入门训练",
                            body = "每天 15 分钟，一周一个主题。拍完先自己挑片，再对照课程里的标准复盘。想要系统课程和导师反馈，可以在 README 里找到免费的 Focal Point Photoclass 2027 入口。",
                            accent = Banana,
                        )
                    }
                    items(CoachContent.plan, key = { it.week }) { week ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(Panel)
                                .border(1.dp, PanelStroke, RoundedCornerShape(20.dp))
                                .padding(14.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(Banana),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("W${week.week}", color = BananaInk, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(week.title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(week.goal, color = TextMuted, fontSize = 11.sp)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            week.exercises.forEach { exercise ->
                                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = Banana,
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .size(12.dp),
                                    )
                                    Spacer(Modifier.width(7.dp))
                                    Text(exercise, color = TextPrimary.copy(alpha = 0.9f), fontSize = 12.sp, lineHeight = 18.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TipCard(title: String, body: String, accent: Color) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(accent.copy(alpha = 0.09f))
            .border(1.dp, accent.copy(alpha = 0.26f), RoundedCornerShape(20.dp))
            .padding(14.dp),
    ) {
        Text(title, color = accent, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(5.dp))
        Text(body, color = TextPrimary.copy(alpha = 0.9f), fontSize = 12.sp, lineHeight = 19.sp)
    }
}

@Composable
private fun CoachExpandableCard(
    expanded: Boolean,
    onClick: () -> Unit,
    header: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Panel)
            .border(1.dp, PanelStroke, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(14.dp)
            .animateContentSize(),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) { header() }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = if (expanded) "收起" else "展开",
                tint = TextMuted,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp),
            )
        }
        if (expanded) {
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}
