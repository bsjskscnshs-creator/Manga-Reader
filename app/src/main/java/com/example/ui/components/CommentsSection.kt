package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.AppLanguage
import com.example.core.AppStrings
import com.example.core.ChapterOrdering
import com.example.data.local.ChapterEntity
import com.example.data.local.CommentEntity
import com.example.data.local.CommentReactionEntity
import com.example.ui.theme.AuroraCyan
import com.example.ui.theme.CardSlate
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.ElevatedObsidian
import com.example.ui.theme.HairlineSlate
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusCrimson
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CommentReactionStats(
    val heartCount: Int = 0,
    val angryCount: Int = 0,
    val myReaction: String? = null // "heart" | "angry" | null
)

fun buildReactionStatsMap(
    reactions: List<CommentReactionEntity>,
    currentUserId: String
): Map<String, CommentReactionStats> {
    if (reactions.isEmpty()) return emptyMap()
    return reactions.groupBy { it.commentId }.mapValues { (_, list) ->
        var hearts = 0
        var angry = 0
        var mine: String? = null
        list.forEach { rx ->
            when (rx.reaction.lowercase()) {
                "heart" -> hearts++
                "angry" -> angry++
            }
            if (rx.userId == currentUserId) {
                mine = rx.reaction.lowercase()
            }
        }
        CommentReactionStats(heartCount = hearts, angryCount = angry, myReaction = mine)
    }
}

fun LazyListScope.nestedCommentsSection(
    comments: List<CommentEntity>,
    reactions: List<CommentReactionEntity>,
    chapters: List<ChapterEntity>,
    currentUserId: String,
    isAdmin: Boolean,
    strings: AppStrings,
    language: AppLanguage,
    commentText: String,
    onCommentTextChange: (String) -> Unit,
    selectedChapterIdFilter: String?,
    onSelectChapterFilter: (String?) -> Unit,
    replyingToCommentId: String?,
    onSetReplyingTo: (String?) -> Unit,
    expandedReplyParentIds: Set<String>,
    onToggleExpandReplies: (String) -> Unit,
    onPostComment: (body: String, chapterId: String?, parentId: String?) -> Unit,
    onToggleReaction: (commentId: String, reaction: String) -> Unit,
    onDeleteComment: (commentId: String) -> Unit,
    onReportComment: (CommentEntity) -> Unit
) {
    val reactionStats = buildReactionStatsMap(reactions, currentUserId)
    val chapterById = chapters.associateBy { it.id }

    // Filter top-level comments by scope (all vs work-level vs specific chapter)
    val topLevelAll = comments.filter { it.parentId.isNullOrBlank() }.sortedByDescending { it.createdAt }
    val filteredTopLevel = when (selectedChapterIdFilter) {
        null -> topLevelAll
        "__work__" -> topLevelAll.filter { it.chapterId.isNullOrBlank() }
        else -> topLevelAll.filter { it.chapterId == selectedChapterIdFilter }
    }
    val repliesByParent = comments
        .filter { !it.parentId.isNullOrBlank() }
        .groupBy { it.parentId!! }
        .mapValues { (_, list) -> list.sortedBy { it.createdAt } }

    item(key = "comments_header_composer") {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionHeader(title = "${strings.comments} (${comments.size})")

            // Optional chapter-level filter strip (works for Manga, Novels, Manhwa, Manhua)
            if (chapters.isNotEmpty()) {
                val recentChapters = chapters.take(8)
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item(key = "filter_all") {
                        FilterChip(
                            selected = selectedChapterIdFilter == null,
                            onClick = { onSelectChapterFilter(null) },
                            label = {
                                Text(
                                    text = when (language) {
                                        AppLanguage.AR -> "الكل"
                                        AppLanguage.FR -> "Tout"
                                        AppLanguage.EN -> "All"
                                    },
                                    maxLines = 1,
                                    softWrap = false
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                    item(key = "filter_work") {
                        FilterChip(
                            selected = selectedChapterIdFilter == "__work__",
                            onClick = { onSelectChapterFilter("__work__") },
                            label = {
                                Text(
                                    text = when (language) {
                                        AppLanguage.AR -> "عن العمل"
                                        AppLanguage.FR -> "Œuvre"
                                        AppLanguage.EN -> "Work"
                                    },
                                    maxLines = 1,
                                    softWrap = false
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                    items(recentChapters, key = { it.id }) { ch ->
                        val chNum = ChapterOrdering.formatNumber(ch.chapterNumber)
                        FilterChip(
                            selected = selectedChapterIdFilter == ch.id,
                            onClick = { onSelectChapterFilter(ch.id) },
                            label = {
                                Text(
                                    text = "${strings.chapterDropdownLabel} $chNum",
                                    maxLines = 1,
                                    softWrap = false
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }

            // Top-level comment composer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = commentText,
                    onValueChange = onCommentTextChange,
                    placeholder = {
                        Text(
                            text = if (selectedChapterIdFilter != null && selectedChapterIdFilter != "__work__") {
                                val chNum = chapterById[selectedChapterIdFilter]?.let { ChapterOrdering.formatNumber(it.chapterNumber) }.orEmpty()
                                "${strings.writeComment} (${strings.chapterDropdownLabel} $chNum)"
                            } else {
                                strings.writeComment
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("comment_input")
                )
                Button(
                    onClick = {
                        if (commentText.isNotBlank()) {
                            val targetChapter = selectedChapterIdFilter?.takeUnless { it == "__work__" }
                            onPostComment(commentText.trim(), targetChapter, null)
                            onCommentTextChange("")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("comment_send_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = strings.send)
                }
            }
        }
    }

    if (filteredTopLevel.isEmpty()) {
        item(key = "comments_empty_state") {
            Text(
                text = when (language) {
                    AppLanguage.AR -> "لا توجد تعليقات بعد. كن أول من يشارك رأيه!"
                    AppLanguage.FR -> "Aucun commentaire pour le moment."
                    AppLanguage.EN -> "No comments yet. Be the first to share your thoughts!"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    } else {
        items(filteredTopLevel, key = { it.id }) { comment ->
            val replies = repliesByParent[comment.id].orEmpty()
            val isExpanded = comment.id in expandedReplyParentIds
            val isReplying = replyingToCommentId == comment.id
            val chLabel = comment.chapterId?.let { chapterById[it] }?.let {
                "${strings.chapterDropdownLabel} ${ChapterOrdering.formatNumber(it.chapterNumber)}"
            }

            CommentThreadItem(
                comment = comment,
                chapterLabel = chLabel,
                replies = replies,
                reactionStatsMap = reactionStats,
                currentUserId = currentUserId,
                isAdmin = isAdmin,
                strings = strings,
                language = language,
                isRepliesExpanded = isExpanded,
                isReplyingInline = isReplying,
                onToggleExpandReplies = { onToggleExpandReplies(comment.id) },
                onStartReply = {
                    onSetReplyingTo(if (isReplying) null else comment.id)
                },
                onCancelReply = { onSetReplyingTo(null) },
                onSubmitReply = { replyBody ->
                    onPostComment(replyBody, comment.chapterId, comment.id)
                    onSetReplyingTo(null)
                    if (!isExpanded) onToggleExpandReplies(comment.id)
                },
                onToggleReaction = onToggleReaction,
                onDeleteComment = onDeleteComment,
                onReportComment = onReportComment
            )
        }
    }
}

@Composable
private fun CommentThreadItem(
    comment: CommentEntity,
    chapterLabel: String?,
    replies: List<CommentEntity>,
    reactionStatsMap: Map<String, CommentReactionStats>,
    currentUserId: String,
    isAdmin: Boolean,
    strings: AppStrings,
    language: AppLanguage,
    isRepliesExpanded: Boolean,
    isReplyingInline: Boolean,
    onToggleExpandReplies: () -> Unit,
    onStartReply: () -> Unit,
    onCancelReply: () -> Unit,
    onSubmitReply: (String) -> Unit,
    onToggleReaction: (commentId: String, reaction: String) -> Unit,
    onDeleteComment: (commentId: String) -> Unit,
    onReportComment: (CommentEntity) -> Unit
) {
    var replyDraft by remember(comment.id, isReplyingInline) { mutableStateOf("") }
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SingleCommentCard(
            comment = comment,
            chapterLabel = chapterLabel,
            dateText = if (comment.createdAt > 0L) dateFmt.format(Date(comment.createdAt)) else "",
            stats = reactionStatsMap[comment.id] ?: CommentReactionStats(),
            canDelete = comment.userId == currentUserId || isAdmin,
            isReply = false,
            strings = strings,
            language = language,
            onToggleHeart = { onToggleReaction(comment.id, "heart") },
            onToggleAngry = { onToggleReaction(comment.id, "angry") },
            onReplyClick = onStartReply,
            onDeleteClick = { onDeleteComment(comment.id) },
            onReportClick = { onReportComment(comment) }
        )

        // Expand / Collapse Replies Toggle
        if (replies.isNotEmpty()) {
            TextButton(
                onClick = onToggleExpandReplies,
                modifier = Modifier
                    .padding(start = 12.dp)
                    .heightIn(min = 48.dp)
                    .testTag("toggle_replies_${comment.id}")
            ) {
                Icon(
                    imageVector = if (isRepliesExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = AuroraCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = when (language) {
                        AppLanguage.AR -> if (isRepliesExpanded) "إخفاء الردود (${replies.size})" else "عرض الردود (${replies.size})"
                        AppLanguage.FR -> if (isRepliesExpanded) "Masquer (${replies.size})" else "Voir les réponses (${replies.size})"
                        AppLanguage.EN -> if (isRepliesExpanded) "Hide replies (${replies.size})" else "Show replies (${replies.size})"
                    },
                    color = AuroraCyan,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }

        // Inline Reply Composer
        AnimatedVisibility(visible = isReplyingInline) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = replyDraft,
                    onValueChange = { replyDraft = it },
                    placeholder = {
                        Text(
                            text = when (language) {
                                AppLanguage.AR -> "اكتب رداً على ${comment.authorName}..."
                                AppLanguage.FR -> "Répondre à ${comment.authorName}..."
                                AppLanguage.EN -> "Reply to ${comment.authorName}..."
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reply_input_${comment.id}")
                )
                IconButton(
                    onClick = onCancelReply,
                    modifier = Modifier.testTag("reply_cancel_${comment.id}")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = strings.cancel, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(
                    onClick = {
                        if (replyDraft.isNotBlank()) {
                            onSubmitReply(replyDraft.trim())
                            replyDraft = ""
                        }
                    },
                    enabled = replyDraft.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("reply_send_${comment.id}")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = strings.send, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Nested Replies Thread
        AnimatedVisibility(visible = isRepliesExpanded && replies.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(start = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(ElectricViolet.copy(alpha = 0.4f))
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    replies.forEach { reply ->
                        SingleCommentCard(
                            comment = reply,
                            chapterLabel = null,
                            dateText = if (reply.createdAt > 0L) dateFmt.format(Date(reply.createdAt)) else "",
                            stats = reactionStatsMap[reply.id] ?: CommentReactionStats(),
                            canDelete = reply.userId == currentUserId || isAdmin,
                            isReply = true,
                            strings = strings,
                            language = language,
                            onToggleHeart = { onToggleReaction(reply.id, "heart") },
                            onToggleAngry = { onToggleReaction(reply.id, "angry") },
                            onReplyClick = onStartReply,
                            onDeleteClick = { onDeleteComment(reply.id) },
                            onReportClick = { onReportComment(reply) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SingleCommentCard(
    comment: CommentEntity,
    chapterLabel: String?,
    dateText: String,
    stats: CommentReactionStats,
    canDelete: Boolean,
    isReply: Boolean,
    strings: AppStrings,
    language: AppLanguage,
    onToggleHeart: () -> Unit,
    onToggleAngry: () -> Unit,
    onReplyClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onReportClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(if (isReply) 12.dp else 14.dp),
        color = if (isReply) CardSlate else ElevatedObsidian,
        border = BorderStroke(1.dp, HairlineSlate),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("comment_card_${comment.id}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = comment.authorName.ifBlank { "قارئ" },
                        style = MaterialTheme.typography.labelLarge,
                        color = AuroraCyan,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!chapterLabel.isNullOrBlank()) {
                        StatusBadge(label = chapterLabel, color = ElectricViolet)
                    }
                }
                if (dateText.isNotBlank()) {
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            Text(
                text = comment.body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground
            )

            // Reactions + Reply + Report + Delete Row (48dp touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ReactionPill(
                        emoji = "❤️",
                        count = stats.heartCount,
                        selected = stats.myReaction == "heart",
                        selectedColor = StatusCrimson,
                        contentDescription = "Heart reaction",
                        onClick = onToggleHeart,
                        modifier = Modifier.testTag("reaction_heart_${comment.id}")
                    )
                    ReactionPill(
                        emoji = "😡",
                        count = stats.angryCount,
                        selected = stats.myReaction == "angry",
                        selectedColor = StatusAmber,
                        contentDescription = "Angry reaction",
                        onClick = onToggleAngry,
                        modifier = Modifier.testTag("reaction_angry_${comment.id}")
                    )
                    TextButton(
                        onClick = onReplyClick,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("reply_btn_${comment.id}")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Reply,
                            contentDescription = null,
                            tint = AuroraCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = when (language) {
                                AppLanguage.AR -> "رد"
                                AppLanguage.FR -> "Répondre"
                                AppLanguage.EN -> "Reply"
                            },
                            color = AuroraCyan,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onReportClick,
                        modifier = Modifier.testTag("report_comment_${comment.id}")
                    ) {
                        Icon(
                            Icons.Rounded.Flag,
                            contentDescription = strings.reportIssue,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (canDelete) {
                        IconButton(
                            onClick = onDeleteClick,
                            modifier = Modifier.testTag("delete_comment_${comment.id}")
                        ) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = strings.delete,
                                tint = StatusCrimson,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionPill(
    emoji: String,
    count: Int,
    selected: Boolean,
    selectedColor: Color,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) selectedColor.copy(alpha = 0.22f) else Color.Transparent,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) selectedColor else HairlineSlate
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(text = emoji, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
