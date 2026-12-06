package com.nuvio.app.features.recommendations

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import com.nuvio.app.features.personalization.MatchLabel
import com.nuvio.app.features.personalization.PreferenceReaction
import com.nuvio.app.features.personalization.ReasonEvidence
import com.nuvio.app.features.personalization.ReasonKind
import com.nuvio.app.features.profiles.ProfileRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.insight_match_percent
import nuvio.composeapp.generated.resources.insight_match_recommended
import nuvio.composeapp.generated.resources.insight_match_strong
import nuvio.composeapp.generated.resources.insight_reason_genre
import nuvio.composeapp.generated.resources.poster_action_interested_again
import nuvio.composeapp.generated.resources.poster_action_not_interested
import nuvio.composeapp.generated.resources.post_play_reason_because
import nuvio.composeapp.generated.resources.reaction_like
import nuvio.composeapp.generated.resources.reaction_like_undo
import nuvio.composeapp.generated.resources.reaction_love
import nuvio.composeapp.generated.resources.reaction_love_undo
import nuvio.composeapp.generated.resources.reaction_not_for_me
import nuvio.composeapp.generated.resources.reaction_not_for_me_undo
import org.jetbrains.compose.resources.stringResource

/** Toggles a reaction: choosing the one already made takes it back. */
private fun toggleReaction(profileId: Int, type: String, id: String, target: PreferenceReaction) {
    val current = PreferenceFeedbackRepository.reactionFor(profileId, type, id)
    PreferenceFeedbackRepository.setReaction(profileId, type, id, if (current == target) null else target)
}

/** The reaction actions of a poster's long-press sheet: like, love and not for me, each undoing itself when chosen again. */
@Composable
internal fun reactionActions(profileId: Int, type: String, id: String): List<PosterZoomOverlayAction> {
    val current = PreferenceFeedbackRepository.reactionFor(profileId, type, id)
    return listOf(
        PosterZoomOverlayAction(
            icon = if (current == PreferenceReaction.LIKE) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
            label = stringResource(if (current == PreferenceReaction.LIKE) Res.string.reaction_like_undo else Res.string.reaction_like),
            onSelected = { toggleReaction(profileId, type, id, PreferenceReaction.LIKE) },
        ),
        PosterZoomOverlayAction(
            icon = if (current == PreferenceReaction.LOVE) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            label = stringResource(if (current == PreferenceReaction.LOVE) Res.string.reaction_love_undo else Res.string.reaction_love),
            onSelected = { toggleReaction(profileId, type, id, PreferenceReaction.LOVE) },
        ),
        PosterZoomOverlayAction(
            icon = if (current == PreferenceReaction.NOT_FOR_ME) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
            label = stringResource(if (current == PreferenceReaction.NOT_FOR_ME) Res.string.reaction_not_for_me_undo else Res.string.reaction_not_for_me),
            onSelected = { toggleReaction(profileId, type, id, PreferenceReaction.NOT_FOR_ME) },
        ),
    )
}

/**
 * What a title's page says about the viewer and the title: how strong a match it is and why, from the recommendation engine's own
 * output (nothing is shown when the engine did not pick it for this profile or has too little history), and the profile's own
 * feedback: like, love, not for me, and not interested. Both are kept per profile and change the recommendations at once.
 */
@Composable
internal fun TitleFeedbackSection(
    type: String,
    id: String,
    name: String,
    year: Int?,
    modifier: Modifier = Modifier,
    imdbId: String? = null,
    posterUrl: String? = null,
) {
    val profileId = ProfileRepository.activeProfileId
    val insight = rememberTitleInsight(profileId, id, name, year)
    val version by PreferenceFeedbackRepository.version.collectAsStateWithLifecycle()
    val reaction = remember(version, profileId, type, id) { PreferenceFeedbackRepository.reactionFor(profileId, type, id) }
    Column(modifier = modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        insight?.let { TitleInsightLine(it) }
        TitleFeedbackRow(profileId, type, id)
        // Once the title has a reaction, a quiet way to log it: films on Letterboxd, shows on Serializd (with an account connected).
        com.nuvio.app.features.letterboxd.LetterboxdLogLink(
            type = type, metaId = id, imdbId = imdbId, title = name, posterUrl = posterUrl,
            reacted = reaction != null, loved = reaction == PreferenceReaction.LOVE,
            modifier = Modifier.padding(top = 0.dp),
        )
        com.nuvio.app.features.serializd.SerializdLogLink(
            type = type, metaId = id, imdbId = imdbId, title = name, posterUrl = posterUrl,
            reacted = reaction != null,
        )
    }
}

/** The profile's insight for a title, or null. Only the engine's result for this profile is ever read. */
@Composable
internal fun rememberTitleInsight(profileId: Int, id: String, name: String, year: Int?): TitleInsight? {
    val state by RecommendationEngine.state.collectAsStateWithLifecycle()
    return remember(state, profileId, id, name, year) {
        if (state.profileId == profileId) RecommendationInsights.forTitle(state, id, name, year) else null
    }
}

@Composable
internal fun TitleInsightLine(insight: TitleInsight, modifier: Modifier = Modifier) {
    val text = listOfNotNull(matchSentence(insight), insight.reason?.let { reasonSentence(it) }).joinToString("  ·  ")
    if (text.isBlank()) return
    Text(
        text = text,
        modifier = modifier,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
    )
}

/** "92% match" when the evidence supports a percentage, a plain label when it supports only a standing, nothing otherwise. */
@Composable
internal fun matchSentence(insight: TitleInsight): String? = when {
    insight.percent != null -> stringResource(Res.string.insight_match_percent, insight.percent!!)
    insight.label == MatchLabel.STRONG_MATCH -> stringResource(Res.string.insight_match_strong)
    insight.label == MatchLabel.RECOMMENDED_FOR_YOU -> stringResource(Res.string.insight_match_recommended)
    else -> null
}

/** The sentence for a reason. The ones the engine wrote itself ("With Robert De Niro", "Saved a year ago") are shown as they are. */
@Composable
internal fun reasonSentence(reason: ReasonEvidence): String = when (reason.kind) {
    ReasonKind.BECAUSE_YOU_WATCHED -> stringResource(Res.string.post_play_reason_because, reason.subject)
    ReasonKind.SIMILAR_GENRE -> stringResource(Res.string.insight_reason_genre, reason.subject)
    ReasonKind.FAVOURITE_DIRECTOR, ReasonKind.FAVOURITE_ACTOR, ReasonKind.CONTINUE_FRANCHISE, ReasonKind.SAVED_TO_YOUR_LIST -> reason.subject
}

@Composable
private fun TitleFeedbackRow(profileId: Int, type: String, id: String) {
    val version by PreferenceFeedbackRepository.version.collectAsStateWithLifecycle()
    val reaction = remember(version, profileId, type, id) { PreferenceFeedbackRepository.reactionFor(profileId, type, id) }
    val hidden = remember(version, profileId, type, id) { PreferenceFeedbackRepository.isNotInterested(profileId, type, id) }
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FeedbackChip(
            icon = if (reaction == PreferenceReaction.LIKE) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
            label = stringResource(Res.string.reaction_like),
            active = reaction == PreferenceReaction.LIKE,
            onClick = { toggleReaction(profileId, type, id, PreferenceReaction.LIKE) },
        )
        FeedbackChip(
            icon = if (reaction == PreferenceReaction.LOVE) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            label = stringResource(Res.string.reaction_love),
            active = reaction == PreferenceReaction.LOVE,
            onClick = { toggleReaction(profileId, type, id, PreferenceReaction.LOVE) },
        )
        FeedbackChip(
            icon = if (reaction == PreferenceReaction.NOT_FOR_ME) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
            label = stringResource(Res.string.reaction_not_for_me),
            active = reaction == PreferenceReaction.NOT_FOR_ME,
            onClick = { toggleReaction(profileId, type, id, PreferenceReaction.NOT_FOR_ME) },
        )
        FeedbackChip(
            icon = Icons.Filled.Block,
            label = stringResource(if (hidden) Res.string.poster_action_interested_again else Res.string.poster_action_not_interested),
            active = hidden,
            onClick = { PreferenceFeedbackRepository.setNotInterested(profileId, type, id, !hidden) },
        )
    }
}

@Composable
private fun FeedbackChip(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val tint = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(shape)
            .background(if (active) tint.copy(alpha = 0.22f) else tint.copy(alpha = 0.08f))
            .border(BorderStroke(1.dp, tint.copy(alpha = if (active) 0.5f else 0.16f)), shape)
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
        Text(text = label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
