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
import com.example.wave.ui.theme.Navy900
import com.example.wave.ui.theme.NeutralBg
import com.example.wave.ui.theme.Spacing
import com.example.wave.ui.theme.UnknownFg
import com.example.wave.ui.theme.VerifiedFg

/** The saved places, one tappable row each. The logged-in one says so with a check and words, not color alone. */
@Composable
fun PlaceList(places: List<PlaceRow>, onSelect: (placeId: String) -> Unit) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        places.forEach { place ->
            val fg = if (place.ready) VerifiedFg else UnknownFg
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .background(if (place.loggedIn) NeutralBg else Color.Transparent, RoundedCornerShape(12.dp))
                    .selectable(selected = place.loggedIn, role = Role.RadioButton, onClick = { onSelect(place.placeId) })
                    .padding(Spacing.m),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                Icon(
                    painterResource(if (place.ready) R.drawable.ic_shield_check else R.drawable.ic_schedule),
                    contentDescription = null, // the status text beside it says the same
                    tint = fg,
                    modifier = Modifier.size(24.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(place.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Navy900)
                    Text(place.statusText, style = MaterialTheme.typography.bodySmall, color = fg)
                }
                if (place.loggedIn) {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = Navy900, modifier = Modifier.size(18.dp))
                    Text("Logged in", style = MaterialTheme.typography.labelLarge, color = Navy900)
                }
            }
        }
    }
}
