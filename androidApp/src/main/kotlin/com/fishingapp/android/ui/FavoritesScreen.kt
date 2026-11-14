package com.fishingapp.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fishingapp.android.FishingViewModel
import com.fishingapp.android.data.StationCard
import com.fishingapp.domain.UnitSystem
import java.time.Instant

@Composable
fun FavoritesScreen(
    favorites: List<StationCard>,
    viewModel: FishingViewModel,
    now: Instant,
    unitSystem: UnitSystem,
    onStationClick: (StationCard) -> Unit,
    onExplore: () -> Unit,
) {
    if (favorites.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Your saved waters", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Save stations to keep their details and last-loaded readings available offline. Favorites stay on this device; no account is needed.",
                modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            androidx.compose.material3.Button(onClick = onExplore) { Text("Explore stations") }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text("Saved waters", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Stored locally · uninstalling or clearing app data may remove favorites",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(favorites, key = { it.snapshot.station.id }) { card ->
                StationCardRow(
                    card = card,
                    now = now,
                    unitSystem = unitSystem,
                    onClick = { onStationClick(card) },
                    onFavoriteClick = {
                        viewModel.toggleFavorite(card)
                    },
                )
            }
            item {
                Text(
                    "Removing a favorite does not delete separately configured alerts. Manage those in Alerts.",
                    modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
