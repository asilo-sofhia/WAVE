package com.example.wave.ui.screens.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.wave.R
import com.example.wave.ui.theme.VerifiedBg
import com.example.wave.ui.theme.UnknownBg
import com.example.wave.ui.theme.Slate600
import com.example.wave.ui.theme.BlueTint
import com.example.wave.ui.theme.Blue700
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import com.example.wave.ui.theme.Danger
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.layout.Box
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.UnknownFg
import com.example.wave.ui.theme.VerifiedFg

/**
 * The saved places as cards: a tinted status tile, the place in bold with who requested it, and pills for its status
 * and "Logged in" (words and icons, never color alone). The logged-in card has a blue outline.
 * [onDelete] adds a ⋮ menu to each card: "Delete request" (waiting) or "Remove place" (has an ID card).
 *
 * Without [onOpen], tapping a card logs in to it ([onSelect]). With [onOpen], tapping never switches the login:
 * the logged-in card opens ([onOpen]); any other card opens its ⋮ menu, where "Log in" calls [onSelect].
 */
@Composable
fun PlaceList(
    places: List<PlaceRow>,
    onSelect: (placeId: String) -> Unit,
    onDelete: ((PlaceRow) -> Unit)? = null,
    onOpen: ((placeId: String) -> Unit)? = null,
    /** false: leave out the status pill (e.g. in a "Pending" list, where every card is waiting). */
    showStatus: Boolean = true,
    /** true: leave out "Ready" too (an "Approved" list); problems such as "Expired" still show. */
    hideReady: Boolean = false,
) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        places.forEach { place ->
            val fg = if (place.ready) VerifiedFg else UnknownFg
            val bg = if (place.ready) VerifiedBg else UnknownBg
            // placeRows writes the title as "<admin name> · <place>".
            val admin = place.title.substringBefore(" · ")
            val placeName = place.title.substringAfter(" · ", place.title)
            val shape = RoundedCornerShape(18.dp)
            val withMenu = onDelete != null || (onOpen != null && !place.loggedIn)
            var menu by remember { mutableStateOf(false) }
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp)
                    .clip(shape)
                    .background(Color.White.copy(alpha = 0.85f), shape)
                    .then(if (place.loggedIn) Modifier.border(1.5.dp, Blue700.copy(alpha = 0.5f), shape) else Modifier)
                    .selectable(
                        selected = place.loggedIn,
                        role = Role.RadioButton,
                        onClick = {
                            when {
                                onOpen == null -> onSelect(place.placeId)
                                place.loggedIn -> onOpen(place.placeId)
                                else -> menu = true // switching is a deliberate "Log in" in the menu
                            }
                        },
                    )
                    .padding(start = Spacing.m, top = Spacing.m, bottom = Spacing.m, end = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(44.dp).background(bg, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(
                        painterResource(if (place.ready) R.drawable.ic_shield_check else R.drawable.ic_schedule),
                        contentDescription = null, // the status pill says the same
                        tint = fg,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(Spacing.m))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        placeName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                        color = Navy900,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("Admin: $admin", style = MaterialTheme.typography.bodySmall, color = Slate600, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val statusPill = showStatus && !(hideReady && place.ready)
                    if (statusPill || place.loggedIn) {
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (statusPill) Pill(place.statusText, fg, bg)
                            if (place.loggedIn) Pill("Logged in", Blue700, BlueTint, R.drawable.ic_check)
                        }
                    }
                }
                if (withMenu) {
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "More options for $placeName", tint = Navy900)
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (onOpen != null && !place.loggedIn) {
                                DropdownMenuItem(
                                    text = { Text("Log in", color = Navy900) },
                                    onClick = {
                                        menu = false
                                        onSelect(place.placeId)
                                    },
                                )
                            }
                            if (onDelete != null) DropdownMenuItem(
                                text = { Text(if (place.ready) "Remove place" else "Delete request", color = Danger) },
                                onClick = {
                                    menu = false
                                    onDelete(place)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pill(text: String, fg: Color, bg: Color, icon: Int? = null) {
    Row(
        Modifier.background(bg, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(painterResource(icon), contentDescription = null, tint = fg, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(3.dp))
        }
        Text(text, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = fg)
    }
}
