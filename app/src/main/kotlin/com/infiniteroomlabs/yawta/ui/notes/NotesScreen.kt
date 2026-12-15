package com.infiniteroomlabs.yawta.ui.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.infiniteroomlabs.yawta.R
import com.infiniteroomlabs.yawta.domain.plan.Definition
import com.infiniteroomlabs.yawta.domain.plan.ListEntry
import com.infiniteroomlabs.yawta.domain.plan.NoteBlock
import com.infiniteroomlabs.yawta.domain.plan.NoteSection
import com.infiniteroomlabs.yawta.domain.plan.Plan
import com.infiniteroomlabs.yawta.ui.theme.LocalYawtaColors

/** Test tag of the Notes screen's scrolling list. */
const val NOTES_LIST_TAG = "notes-list"

/**
 * The Notes screen (spec F-12): the plan's note sections in order, one scrolling column, each
 * section under a strong rule.
 */
@Composable
fun NotesScreen(
    plan: Plan,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYawtaColors.current
    if (plan.notes.isEmpty()) {
        Box(modifier.fillMaxSize().padding(16.dp)) {
            Text(stringResource(R.string.notes_empty), style = MaterialTheme.typography.bodyLarge, color = colors.muted)
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxSize().testTag(NOTES_LIST_TAG),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(BLOCK_GAP),
        ) {
            // Every block is an item of its own: one section may hold 1500 texts (50 blocks of 30
            // entries), which took 5 seconds to compose at once on the managed device (Phase 5).
            plan.notes.forEachIndexed { sectionIndex, section ->
                item(key = "section-$sectionIndex") { SectionHeader(section, first = sectionIndex == 0) }
                itemsIndexed(section.blocks, key = { index, _ -> "section-$sectionIndex-block-$index" }) { _, block ->
                    Block(block)
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    section: NoteSection,
    first: Boolean,
) {
    val colors = LocalYawtaColors.current
    // The gap between sections is wider than the one between blocks.
    Column(
        verticalArrangement = Arrangement.spacedBy(BLOCK_GAP),
        modifier = Modifier.padding(top = if (first) 0.dp else SECTION_GAP - BLOCK_GAP),
    ) {
        HorizontalDivider(thickness = 2.dp, color = colors.ink)
        Text(
            section.title,
            style = MaterialTheme.typography.headlineSmall,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
    }
}

@Composable
private fun Block(block: NoteBlock) {
    val colors = LocalYawtaColors.current
    val body = MaterialTheme.typography.bodyLarge
    when (block) {
        is NoteBlock.Subheading -> {
            Text(
                block.text,
                style = MaterialTheme.typography.titleMedium,
                color = colors.ink,
                modifier = Modifier.padding(top = 6.dp).semantics { heading() },
            )
        }

        is NoteBlock.Paragraph -> {
            Text(withLead(block.lead, block.text), style = body, color = colors.ink)
        }

        is NoteBlock.Numbered -> {
            Numbered(block.entries)
        }

        is NoteBlock.Bulleted -> {
            Bulleted(block.entries)
        }

        is NoteBlock.Definitions -> {
            Definitions(block.entries)
        }

        is NoteBlock.Footnote -> {
            Text(block.text, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        }
    }
}

@Composable
private fun Numbered(entries: List<ListEntry>) {
    val colors = LocalYawtaColors.current
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        entries.forEachIndexed { index, entry ->
            Row {
                Text(
                    (index + 1).toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accent,
                    modifier = Modifier.widthIn(min = 28.dp).padding(top = 3.dp),
                )
                Text(withLead(entry.lead, entry.text), style = MaterialTheme.typography.bodyLarge, color = colors.ink)
            }
        }
    }
}

@Composable
private fun Bulleted(entries: List<ListEntry>) {
    val colors = LocalYawtaColors.current
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        entries.forEach { entry ->
            Row {
                Box(Modifier.padding(start = 6.dp, top = 9.dp).size(8.dp).background(colors.muted, CircleShape))
                Spacer(Modifier.width(14.dp))
                Text(withLead(entry.lead, entry.text), style = MaterialTheme.typography.bodyLarge, color = colors.ink)
            }
        }
    }
}

@Composable
private fun Definitions(entries: List<Definition>) {
    val colors = LocalYawtaColors.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        entries.forEach { entry ->
            Row(Modifier.fillMaxWidth()) {
                Text(
                    entry.term,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.ink,
                    modifier = Modifier.weight(TERM_WEIGHT).padding(end = 12.dp),
                )
                Text(
                    entry.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.ink,
                    modifier = Modifier.weight(1f - TERM_WEIGHT),
                )
            }
        }
    }
}

/** [text] led by [lead] in bold, as plan notes write paragraphs and list entries (spec F-12). */
private fun withLead(
    lead: String?,
    text: String,
): AnnotatedString =
    buildAnnotatedString {
        if (lead != null) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(lead) }
            append(' ')
        }
        append(text)
    }

/** The share of a definition row the term takes. */
private const val TERM_WEIGHT = 0.35f

/** The space between two blocks and between a section's rule, title, and first block. */
private val BLOCK_GAP = 12.dp

/** The space before a section's rule. */
private val SECTION_GAP = 28.dp
