package com.clover.app.ui.dates

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.clover.app.data.local.CloverSettings
import com.clover.app.data.places.PlaceDiscoveryService
import com.clover.app.domain.DateCategory
import com.clover.app.domain.DateIdea
import com.clover.app.domain.DateMatchEngine
import com.clover.app.domain.SwipeVote
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun DateMatchScreen(
    settings: CloverSettings,
    ideas: List<DateIdea>,
    isDiscovering: Boolean,
    onSwipe: (DateIdea, Boolean) -> Unit,
    onAddCustomIdea: (title: String, category: DateCategory, city: String, notes: String) -> Unit,
    onDiscoverPlaces: (cityQuery: String?, lat: Double?, lon: Double?, category: DateCategory) -> Unit,
    onEnrichIdea: (DateIdea) -> Unit = {},
    onToggleCompleted: (DateIdea) -> Unit,
    onScheduleMatch: (DateIdea) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var subTab by remember { mutableIntStateOf(0) } // 0 = Swipe Deck, 1 = Matches
    var cityInput by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var randomPicked by remember { mutableStateOf<DateIdea?>(null) }

    val deck = remember(ideas, settings.activeRole) {
        DateMatchEngine.swipeDeckFor(ideas, settings.activeRole, null)
    }
    val matches = remember(ideas) {
        DateMatchEngine.matchedCollection(ideas, null, includeCompleted = true)
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            val loc = getLastKnownLocation(context)
            if (loc != null) {
                onDiscoverPlaces(null, loc.first, loc.second, DateCategory.RESTAURANT)
            } else {
                onShowMessage("Couldn't get GPS fix yet — enter a city or zip above!")
            }
        } else {
            onShowMessage("Location denied — type any city or zip to discover places!")
        }
    }

    val triggerCitySearch = {
        val cat = if (cityInput.isNotBlank()) DateCategory.OUT_OF_TOWN else DateCategory.RESTAURANT
        if (cityInput.isNotBlank()) {
            onDiscoverPlaces(cityInput.trim(), null, null, cat)
        } else {
            onShowMessage("Type a city/zip or tap the GPS pin for nearby spots")
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = subTab, containerColor = MaterialTheme.colorScheme.background) {
            Tab(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                text = { Text("Swipe Deck (${deck.size})") }
            )
            Tab(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                text = { Text("Matches (${matches.count { !it.completed }})") }
            )
        }

        if (subTab == 0) {
            // Compact single-row search + GPS + Add bar so the card gets maximum vertical room
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (cityInput.isEmpty()) {
                                Text(
                                    text = "City or zip...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = cityInput,
                                onValueChange = { cityInput = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { if (!isDiscovering) triggerCitySearch() }),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        IconButton(
                            onClick = triggerCitySearch,
                            enabled = !isDiscovering,
                            modifier = Modifier.size(32.dp)
                        ) {
                            if (isDiscovering) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    Icons.Rounded.Search,
                                    contentDescription = "Search city",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                FilledIconButton(
                    onClick = {
                        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (hasFine || hasCoarse) {
                            val loc = getLastKnownLocation(context)
                            if (loc != null) {
                                onDiscoverPlaces(null, loc.first, loc.second, DateCategory.RESTAURANT)
                            } else {
                                onShowMessage("No GPS fix yet — type a city or zip instead!")
                            }
                        } else {
                            locationPermissionLauncher.launch(
                                arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
                            )
                        }
                    },
                    enabled = !isDiscovering,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = "Find near me", modifier = Modifier.size(18.dp))
                }
                FilledIconButton(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.size(36.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add custom date idea", modifier = Modifier.size(18.dp))
                }
            }

            // Swipe Deck Area
            if (deck.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("You've swiped everything here!", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Tap the GPS pin for nearby spots, search any out-of-town city above, or add your own date idea.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = { showAddDialog = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add Custom Idea")
                        }
                    }
                }
            } else {
                val topCard = deck.first()
                val nextCard = deck.getOrNull(1)
                LaunchedEffect(topCard.id, topCard.imageUrl) {
                    if (topCard.imageUrl.isBlank()) {
                        onEnrichIdea(topCard)
                    }
                }
                LaunchedEffect(nextCard?.id, nextCard?.imageUrl) {
                    if (nextCard != null && nextCard.imageUrl.isBlank()) {
                        onEnrichIdea(nextCard)
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        if (nextCard != null) {
                            DateCardVisual(
                                idea = nextCard,
                                partnerAlreadyLiked = nextCard.voteFor(settings.activeRole.other()) == SwipeVote.YES,
                                partnerName = settings.otherPartnerName,
                                onOpenMaps = {},
                                modifier = Modifier
                                    .fillMaxSize()
                                    .scale(0.96f)
                                    .offset(y = 8.dp)
                                    .alpha(0.65f)
                            )
                        }
                        key(topCard.id) {
                            SwipeableDateCard(
                                idea = topCard,
                                partnerAlreadyLiked = topCard.voteFor(settings.activeRole.other()) == SwipeVote.YES,
                                partnerName = settings.otherPartnerName,
                                onOpenMaps = { url ->
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    }
                                },
                                onSwiped = { liked -> onSwipe(topCard, liked) },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledIconButton(
                            onClick = { onSwipe(topCard, false) },
                            modifier = Modifier.size(52.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Pass", modifier = Modifier.size(26.dp))
                        }

                        FilledIconButton(
                            onClick = { onSwipe(topCard, true) },
                            modifier = Modifier.size(58.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            )
                        ) {
                            Icon(Icons.Rounded.Favorite, contentDescription = "Swipe Yes", modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }
        } else {
            // Matched Collection Tab
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Button(
                        onClick = {
                            val picked = DateMatchEngine.pickRandomMatch(ideas, null)
                            if (picked != null) {
                                randomPicked = picked
                            } else {
                                onShowMessage("No active matches in this category yet — keep swiping!")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                    ) {
                        Icon(Icons.Rounded.Casino, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Pick Tonight's Date For Us!")
                    }
                }

                if (matches.isEmpty()) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        ) {
                            Text(
                                text = "When you and ${settings.otherPartnerName} both swipe right on a place, it lands here!",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(matches, key = { it.id }) { idea ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (PlaceDiscoveryService.isTrustedImageUrl(idea.imageUrl)) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(idea.imageUrl)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = idea.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(MaterialTheme.colorScheme.primaryContainer)
                                        )
                                    }
                                    Text(
                                        text = idea.title,
                                        style = MaterialTheme.typography.titleLarge,
                                        textDecoration = if (idea.completed) TextDecoration.LineThrough else TextDecoration.None,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(onClick = { onToggleCompleted(idea) }) {
                                        Icon(
                                            Icons.Rounded.CheckCircle,
                                            contentDescription = "Mark done",
                                            tint = if (idea.completed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        idea.category.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (idea.rating != null) {
                                        Text(
                                            "★ ${idea.rating}${idea.reviewCount?.let { " ($it)" } ?: ""}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }
                                    if (idea.priceLevel.isNotBlank()) {
                                        Text(
                                            idea.priceLevel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (idea.address.isNotBlank()) {
                                    Text(
                                        idea.address,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (idea.notes.isNotBlank()) {
                                    Text(idea.notes, style = MaterialTheme.typography.bodyMedium)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (idea.mapsUrl.isNotBlank()) {
                                        OutlinedButton(
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(idea.mapsUrl)))
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Maps")
                                        }
                                    }
                                    Button(
                                        onClick = { onScheduleMatch(idea) },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Schedule")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddDateIdeaDialog(
            onAdd = { title, category, city, notes ->
                onAddCustomIdea(title, category, city, notes)
                showAddDialog = false
            },
            onDismiss = { showAddDialog = false }
        )
    }

    randomPicked?.let { picked ->
        AlertDialog(
            onDismissRequest = { randomPicked = null },
            title = { Text("Clover Picked For You!") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(picked.title, style = MaterialTheme.typography.headlineSmall)
                    if (picked.address.isNotBlank()) Text(picked.address, style = MaterialTheme.typography.bodySmall)
                    if (picked.notes.isNotBlank()) Text(picked.notes, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onScheduleMatch(picked)
                    randomPicked = null
                }) { Text("Add to Calendar") }
            },
            dismissButton = {
                TextButton(onClick = { randomPicked = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun SwipeableDateCard(
    idea: DateIdea,
    partnerAlreadyLiked: Boolean,
    partnerName: String,
    onOpenMaps: (String) -> Unit,
    onSwiped: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }

    Box(
        modifier = modifier
            .offset { IntOffset(offsetX.value.roundToInt(), 0) }
            .rotate(offsetX.value / 35f)
            .pointerInput(idea.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            when {
                                offsetX.value > 220f -> {
                                    offsetX.animateTo(900f)
                                    onSwiped(true)
                                }
                                offsetX.value < -220f -> {
                                    offsetX.animateTo(-900f)
                                    onSwiped(false)
                                }
                                else -> offsetX.animateTo(0f, spring())
                            }
                        }
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        scope.launch { offsetX.snapTo(offsetX.value + dragAmount) }
                    }
                )
            }
    ) {
        DateCardVisual(
            idea = idea,
            partnerAlreadyLiked = partnerAlreadyLiked,
            partnerName = partnerName,
            onOpenMaps = onOpenMaps,
            swipeOffset = offsetX.value,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun DateCardVisual(
    idea: DateIdea,
    partnerAlreadyLiked: Boolean,
    partnerName: String,
    onOpenMaps: (String) -> Unit,
    swipeOffset: Float = 0f,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val fallbackGradient = when (idea.category) {
        DateCategory.RESTAURANT -> listOf(Color(0xFF4A5D4E), Color(0xFF2B382E))
        DateCategory.ACTIVITY -> listOf(Color(0xFF3E605B), Color(0xFF1F3331))
        DateCategory.OUT_OF_TOWN -> listOf(Color(0xFF6B5B45), Color(0xFF2F281E))
        DateCategory.DATE_NIGHT -> listOf(Color(0xFF6E473B), Color(0xFF2C1B16))
    }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        colors = CardDefaults.cardColors(containerColor = fallbackGradient.last()),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(fallbackGradient))
        ) {
            // Full-bleed venue photo or crisp street-map preview background (allowlisted hosts only)
            if (PlaceDiscoveryService.isTrustedImageUrl(idea.imageUrl)) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(idea.imageUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = idea.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Light top vignette + smooth bottom dark scrim so the business photo shines through
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0x55000000),
                                0.18f to Color.Transparent,
                                0.45f to Color.Transparent,
                                0.68f to Color(0xBF0C120E),
                                1.0f to Color(0xF20A0F0C)
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top frosted badges
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xB3121A14),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
                    ) {
                        Text(
                            text = idea.category.label.uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    if (idea.rating != null) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xD9C66B4E)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "${idea.rating}${idea.reviewCount?.let { " ($it)" } ?: ""}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                            }
                        }
                    } else if (idea.city.isNotBlank()) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xB3121A14),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
                        ) {
                            Text(
                                text = idea.city,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // Bottom info overlay
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (partnerAlreadyLiked) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xE6C66B4E)
                        ) {
                            Text(
                                text = "$partnerName already swiped yes! ❤️",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Text(
                        text = idea.title,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (idea.address.isNotBlank() || idea.city.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = Color(0xFFA8C6A8),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = idea.address.ifBlank { idea.city },
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.9f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Metadata chips row (price level + venue tags)
                    val noteLines = idea.notes.split("\n").map { it.trim() }.filter { it.isNotBlank() }
                    val tagsLine = noteLines.lastOrNull().orEmpty()
                    val summaryLine = if (noteLines.size > 1) noteLines.dropLast(1).joinToString("\n") else ""

                    if (idea.priceLevel.isNotBlank() || tagsLine.isNotBlank()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (idea.priceLevel.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color.White.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = idea.priceLevel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (tagsLine.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color.White.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = tagsLine,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White.copy(alpha = 0.95f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (summaryLine.isNotBlank()) {
                        Text(
                            text = summaryLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.9f),
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // One-tap Google Maps photos & reviews pill right on the card
                    if (idea.mapsUrl.isNotBlank()) {
                        Surface(
                            onClick = { onOpenMaps(idea.mapsUrl) },
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.18f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.Map,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Photos & Reviews on Google",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }

            // Live swipe stamp overlay
            if (swipeOffset > 60f) {
                val stampAlpha = ((swipeOffset - 60f) / 140f).coerceIn(0f, 1f)
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(24.dp)
                        .rotate(-14f)
                        .alpha(stampAlpha),
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xE65F7A61),
                    border = BorderStroke(2.dp, Color.White)
                ) {
                    Text(
                        "YES ❤️",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            } else if (swipeOffset < -60f) {
                val stampAlpha = ((-swipeOffset - 60f) / 140f).coerceIn(0f, 1f)
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(24.dp)
                        .rotate(14f)
                        .alpha(stampAlpha),
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xE6B33A3A),
                    border = BorderStroke(2.dp, Color.White)
                ) {
                    Text(
                        "PASS",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddDateIdeaDialog(
    onAdd: (title: String, category: DateCategory, city: String, notes: String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(DateCategory.DATE_NIGHT) }
    var city by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Date Idea") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Place or idea") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(DateCategory.entries) { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = city,
                    onValueChange = { city = it },
                    label = { Text("City / area (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Why it sounds fun") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { if (title.isNotBlank()) onAdd(title, category, city, notes) }) {
                Text("Add to Deck")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@SuppressLint("MissingPermission")
private fun getLastKnownLocation(context: Context): Pair<Double, Double>? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
    for (p in providers) {
        val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull()
        if (loc != null) return loc.latitude to loc.longitude
    }
    return null
}
