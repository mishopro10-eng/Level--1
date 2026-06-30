package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.TimeUnit

// --- DATA CLASSES ---

data class Amenity(
    val id: String,
    val title: String,
    val subtitle: String,
    val description: String,
    val highlights: List<String>,
    val hours: String,
    val price: String,
    val imageResId: Int
)

data class ItineraryActivity(
    val id: String = UUID.randomUUID().toString(),
    val time: String,
    val title: String,
    val category: String, // "Dining", "Wellness", "Adventure", "Leisure"
    val notes: String = ""
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val isUser: Boolean,
    val timestamp: String,
    val isError: Boolean = false,
    val isSending: Boolean = false
)

// --- VIEWMODEL ---

class LopotaViewModel : ViewModel() {
    private val _currentTab = MutableStateFlow(0) // 0: Explore, 1: Itinerary, 2: Concierge
    val currentTab: StateFlow<Int> = _currentTab.asStateFlow()

    private val _selectedAmenity = MutableStateFlow<Amenity?>(null)
    val selectedAmenity: StateFlow<Amenity?> = _selectedAmenity.asStateFlow()

    private val _customApiKey = MutableStateFlow("")
    val customApiKey: StateFlow<String> = _customApiKey.asStateFlow()

    // Default preloaded itinerary for the ultimate Lopota day
    private val _itinerary = MutableStateFlow(listOf(
        ItineraryActivity(time = "09:00", title = "Check-in & Morning Walk by Lopota Lake", category = "Leisure", notes = "Watch the fog lift over the Caucasus Mountains"),
        ItineraryActivity(time = "11:00", title = "Guided Horseback riding in the forest", category = "Adventure", notes = "Meet at the professional Stable"),
        ItineraryActivity(time = "13:30", title = "Traditional Kakhetian Lunch", category = "Dining", notes = "Savor Khachapuri at Kakhetian Corner"),
        ItineraryActivity(time = "16:00", title = "Grape Seed Scrub & Forest Spa massage", category = "Wellness", notes = "Relaxing thermal therapy session"),
        ItineraryActivity(time = "19:30", title = "Saperavi Tasting & Dinner at Chateau Buera", category = "Dining", notes = "Ancient Georgian wine tasting")
    ).sortedBy { it.time })
    val itinerary: StateFlow<List<ItineraryActivity>> = _itinerary.asStateFlow()

    private val _chatMessages = MutableStateFlow(listOf(
        ChatMessage(
            text = "Welcome to Lopota Lake Resort & Spa! 🍷\nI am your AI Concierge from Château Buera. Ask me anything about wine tasting, Kakheti region, spa bookings, or resort activities!",
            isUser = false,
            timestamp = getCurrentTimeString()
        )
    ))
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    fun setTab(index: Int) {
        _currentTab.value = index
    }

    fun selectAmenity(amenity: Amenity?) {
        _selectedAmenity.value = amenity
    }

    fun setCustomApiKey(key: String) {
        _customApiKey.value = key
    }

    fun addItineraryActivity(time: String, title: String, category: String, notes: String) {
        val newActivity = ItineraryActivity(
            time = time,
            title = title,
            category = category,
            notes = notes
        )
        _itinerary.value = (_itinerary.value + newActivity).sortedBy { it.time }
    }

    fun removeItineraryActivity(id: String) {
        _itinerary.value = _itinerary.value.filter { it.id != id }
    }

    // Call Gemini API via Direct REST call
    fun sendChatMessage(text: String, viewModelScope: kotlinx.coroutines.CoroutineScope) {
        if (text.isBlank()) return

        val userMsg = ChatMessage(text = text, isUser = true, timestamp = getCurrentTimeString())
        _chatMessages.value = _chatMessages.value + userMsg

        val systemInstruction = """
            You are a sophisticated, warm, and highly professional AI Concierge & Sommelier representing Château Buera and the ultra-luxury Lopota Lake Resort & Spa in Kakheti, Georgia.
            Your goals:
            1. Welcome guests with traditional Georgian hospitality (e.g., using 'Gamarjoba' or warm references to Georgian culture).
            2. Share deep, poetic knowledge about Chateau Buera's unique wines, emphasizing Kakhetian clay-amphora (Qvevri) winemaking, Saperavi grapes, Kisi, and Mtsvane.
            3. Enthusiastically guide guests on resort features: Lopota Lake, the luxurious Forest Spa, horse stables, swimming pools, hiking, quad biking, and diverse restaurants (Kakhetian Corner, Chateau Buera Restaurant, Oval).
            4. Offer helpful advice on exploring the Kakheti wine region: recommend visiting Gremi Castle, Alaverdi Monastery, or the cobblestoned city of love, Signagi.
            5. Keep answers elegant, concise, and structured. Always speak with grace and luxury. Never break character.
        """.trimIndent()

        val sendingMsg = ChatMessage(text = "Thinking...", isUser = false, timestamp = getCurrentTimeString(), isSending = true)
        _chatMessages.value = _chatMessages.value + sendingMsg

        viewModelScope.launch {
            val responseText = callGeminiRest(text, systemInstruction)
            // Remove the sending placeholder
            _chatMessages.value = _chatMessages.value.filter { !it.isSending }

            if (responseText.startsWith("Error:")) {
                _chatMessages.value = _chatMessages.value + ChatMessage(
                    text = responseText,
                    isUser = false,
                    timestamp = getCurrentTimeString(),
                    isError = true
                )
            } else {
                _chatMessages.value = _chatMessages.value + ChatMessage(
                    text = responseText,
                    isUser = false,
                    timestamp = getCurrentTimeString()
                )
            }
        }
    }

    private suspend fun callGeminiRest(prompt: String, systemInstruction: String): String = withContext(Dispatchers.IO) {
        // Evaluate API Key: check system BuildConfig, then check user custom key fallback
        var apiKey = BuildConfig.GEMINI_API_KEY
        if (apiKey.isEmpty() || apiKey == "MY_GEMINI_API_KEY") {
            apiKey = _customApiKey.value
        }

        if (apiKey.isBlank()) {
            return@withContext "Error: Gemini API key is missing. Please enter your API key in the 'AI Settings' panel at the top of this tab to activate your personal Chateau Buera concierge assistant!"
        }

        val client = OkHttpClient.Builder()
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()

        val mediaType = "application/json; charset=utf-8".toMediaType()

        // Build the request JSON manually using Android's native robust platform JSON classes
        try {
            val jsonRequest = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply {
                                put("text", prompt)
                            })
                        })
                    })
                })
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply {
                            put("text", systemInstruction)
                        })
                    })
                })
                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.7)
                })
            }

            val body = RequestBody.create(mediaType, jsonRequest.toString())
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent?key=$apiKey")
                .post(body)
                .build()

            val response = client.newCall(request).execute()
            val responseBody = response.body?.string()

            if (!response.isSuccessful || responseBody == null) {
                val errorMsg = responseBody?.let {
                    try {
                        JSONObject(it).getJSONObject("error").getString("message")
                    } catch (e: Exception) {
                        "HTTP ${response.code}"
                    }
                } ?: "HTTP ${response.code}"
                return@withContext "Error: API call failed. $errorMsg"
            }

            val jsonResponse = JSONObject(responseBody)
            val candidates = jsonResponse.optJSONArray("candidates")
            if (candidates != null && candidates.length() > 0) {
                val firstCandidate = candidates.getJSONObject(0)
                val content = firstCandidate.optJSONObject("content")
                if (content != null) {
                    val parts = content.optJSONArray("parts")
                    if (parts != null && parts.length() > 0) {
                        return@withContext parts.getJSONObject(0).optString("text", "No response text.")
                    }
                }
            }
            "Error: Could not parse response from Gemini."
        } catch (e: IOException) {
            "Error: Network issue. Check your internet connection. (${e.localizedMessage})"
        } catch (e: Exception) {
            "Error: ${e.localizedMessage}"
        }
    }
}

fun getCurrentTimeString(): String {
    val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
    return sdf.format(Date())
}

// --- MAIN ACTIVITY ---

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                MainScreen()
            }
        }
    }
}

@Composable
fun MainScreen(viewModel: LopotaViewModel = viewModel()) {
    val currentTab by viewModel.currentTab.collectAsState()
    val selectedAmenity by viewModel.selectedAmenity.collectAsState()

    // Amenities data
    val amenities = remember {
        listOf(
            Amenity(
                id = "lake",
                title = "Lopota Lake & Gardens",
                subtitle = "The Heart of Kakheti's Paradise",
                description = "A pristine alpine lake cradled by the breathtaking Caucasus Mountains. Surrounded by lush manicured botanical gardens, beautiful woodland walkways, and tranquil relaxation zones, the lake is the peaceful spiritual center of the entire resort. Perfect for stunning sunrise walks, photography, or sunset relaxation.",
                highlights = listOf("Water bikes & pedal boating", "Scenic lakeside running track", "Evening garden illuminations", "Tranquil fishing piers"),
                hours = "Open 24/7",
                price = "Complimentary for guests",
                imageResId = R.drawable.img_lopota_lake_real_1782815450858
            ),
            Amenity(
                id = "chateau",
                title = "Château Buera Winery",
                subtitle = "Royal Georgian Wine Heritage",
                description = "An iconic luxury castle winery handcrafted with elegant white limestone, Chateau Buera is a landmark of premium wine-making in Georgia's historic Kakheti region. Blending ancient clay Qvevri fermentation vessels buried deep in the ground with modern European aging in French oak, the estate offers exquisite guided tastings, cellar tours, and fine terrace dining looking out over vineyard valleys and snowy mountain ranges.",
                highlights = listOf("Ancient subterranean Qvevri wine cellar", "Premium Saperavi, Kisi & Mtsvane tastings", "Handcrafted vineyard-to-table terrace restaurant", "Private sommelier-led masterclasses"),
                hours = "11:00 AM - 11:00 PM",
                price = "Tastings from $25 / person",
                imageResId = R.drawable.img_chateau_buera_real_1782815471325
            ),
            Amenity(
                id = "spa",
                title = "Lopota Forest Spa",
                subtitle = "Tranquil Woodland Sanctuary",
                description = "Tucked away in the serene, whispering pine forest of the resort, the Forest Spa provides a fully organic wellness sanctuary. Our signatures rely on Kakheti's natural treasures: warm therapeutic baths, deep skin scrubs infused with pressed local grape seed oil, mineral-rich mountain clays, and massage methods customized to restore balance.",
                highlights = listOf("Signature Wine & Grape Seed Body Treatment", "Outdoor forest-facing thermal hot tubs", "Sauna & herbal steam sanctuary", "Personalized organic wellness sessions"),
                hours = "09:00 AM - 09:00 PM",
                price = "Treatments from $45",
                imageResId = R.drawable.img_forest_spa_real_1782815483095
            ),
            Amenity(
                id = "stable",
                title = "Adventure Stable & Trails",
                subtitle = "Explore Kakheti on Horseback",
                description = "Lopota's professional horse breeding estate and stable are home to majestic, well-trained horses. Whether you are an absolute beginner or an advanced rider, explore scenic woodland paths, ride through flowing Kakheti rivers, or scale foothill trails with our friendly professional horse masters.",
                highlights = listOf("Scenic guided trail rides through rivers", "Private riding masterclasses for all ages", "Beautiful local stable tour & horse feeding", "Premium quad-biking and rental cycles"),
                hours = "08:00 AM - 06:00 PM",
                price = "Rides from $30 / hour",
                imageResId = R.drawable.img_stable_real_1782815500619
            )
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar(
                modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                containerColor = MaterialTheme.colorScheme.background,
                tonalElevation = 8.dp
            ) {
                NavigationBarItem(
                    selected = currentTab == 0,
                    onClick = { viewModel.setTab(0) },
                    icon = { Icon(Icons.Default.Search, contentDescription = "Explore") },
                    label = { Text("Explore", fontWeight = FontWeight.Bold) },
                    modifier = Modifier.testTag("nav_explore")
                )
                NavigationBarItem(
                    selected = currentTab == 1,
                    onClick = { viewModel.setTab(1) },
                    icon = { Icon(Icons.Default.List, contentDescription = "Itinerary") },
                    label = { Text("Itinerary", fontWeight = FontWeight.Bold) },
                    modifier = Modifier.testTag("nav_itinerary")
                )
                NavigationBarItem(
                    selected = currentTab == 2,
                    onClick = { viewModel.setTab(2) },
                    icon = { Icon(Icons.Default.Person, contentDescription = "Concierge AI") },
                    label = { Text("Concierge", fontWeight = FontWeight.Bold) },
                    modifier = Modifier.testTag("nav_concierge")
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Main content based on Tab
            when (currentTab) {
                0 -> ExploreScreen(
                    amenities = amenities,
                    onAmenityClick = { viewModel.selectAmenity(it) }
                )
                1 -> ItineraryScreen(viewModel)
                2 -> ConciergeScreen(viewModel)
            }

            // Slide-up Detail Overlay for Selected Amenity
            AnimatedVisibility(
                visible = selectedAmenity != null,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                selectedAmenity?.let { amenity ->
                    AmenityDetailSheet(
                        amenity = amenity,
                        onClose = { viewModel.selectAmenity(null) },
                        onAddToItinerary = { cat, title, note ->
                            viewModel.addItineraryActivity("12:00", title, cat, note)
                            viewModel.selectAmenity(null)
                            viewModel.setTab(1) // switch to Itinerary to view it!
                        }
                    )
                }
            }
        }
    }
}

// --- EXPLORE SCREEN ---

@Composable
fun ExploreScreen(
    amenities: List<Amenity>,
    onAmenityClick: (Amenity) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        // Hero Visual Section
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_lopota_lake_real_1782815450858),
                contentDescription = "Lopota Lake Header",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            // Premium Darkened Vignette for title contrast
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.3f), Color.Black.copy(alpha = 0.7f)),
                            startY = 100f
                        )
                    )
            )

            // Header labels
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(24.dp)
            ) {
                Text(
                    text = "LOPOTA",
                    color = Color(0xFFE5B942), // Rich gold
                    fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 6.sp,
                    fontFamily = FontFamily.Serif
                )
                Text(
                    text = "LAKE RESORT & SPA • GEORGIA",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 2.sp
                )
            }

            // Quick Georgian Greeting badge
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .border(1.dp, Color(0xFFC59B27).copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Favorite,
                        contentDescription = "Welcome",
                        tint = Color(0xFFE5B942),
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Gamarjoba!",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Quick Facts Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(vertical = 12.dp, horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FactItem(icon = Icons.Default.Star, value = "26°C", label = "Kakheti Sky")
            Box(modifier = Modifier.height(24.dp).width(1.dp).background(Color.Gray.copy(alpha = 0.3f)))
            FactItem(icon = Icons.Default.Home, value = "Telavi", label = "Location")
            Box(modifier = Modifier.height(24.dp).width(1.dp).background(Color.Gray.copy(alpha = 0.3f)))
            FactItem(icon = Icons.Default.Info, value = "12:17 PM", label = "Local Time")
        }

        // Welcome Text
        Column(
            modifier = Modifier.padding(horizontal = 24.dp).padding(top = 24.dp)
        ) {
            Text(
                text = "Welcome to Paradise",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Serif
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Discover Chateau Buera's royal Saperavi wines, ride pristine horses through Caucasus valleys, and restore your senses in our deep-forest spa sanctuary. Tap any amenity below to explore in detail.",
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                fontSize = 14.sp,
                lineHeight = 22.sp
            )
        }

        // Luxury Booking.com CTA Card
        val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)),
            modifier = Modifier
                .padding(24.dp)
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF003580)) // Booking.com Brand Blue
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "Booking.com",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "9.1 Superb",
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Lopota Lake Resort & Spa",
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Plan your luxury Georgian escape",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    )
                }
                Button(
                    onClick = {
                        uriHandler.openUri("https://www.booking.com/hotel/ge/lopota-resort.html")
                    },
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Book Stay",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Open Booking link",
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        // Vertical List of Styled Cards
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            amenities.forEach { amenity ->
                AmenityCard(amenity = amenity, onClick = { onAmenityClick(amenity) })
            }
        }
    }
}

@Composable
fun FactItem(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 8.dp)
    ) {
        Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(text = value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            Text(text = label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AmenityCard(amenity: Amenity, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("amenity_card_${amenity.id}")
    ) {
        Column {
            // Image
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
            ) {
                Image(
                    painter = painterResource(id = amenity.imageResId),
                    contentDescription = amenity.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                // Cost badge
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = amenity.price,
                        color = Color(0xFFE5B942), // gold
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Info
            Column(
                modifier = Modifier.padding(16.dp)
            ) {
                Text(
                    text = amenity.title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = amenity.subtitle,
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = amenity.description,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    fontSize = 13.sp,
                    maxLines = 2,
                    lineHeight = 18.sp
                )

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = "Hours",
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = amenity.hours,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            fontSize = 11.sp
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Explore Details",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = "Go",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

// --- AMENITY DETAIL SHEET ---

@Composable
fun AmenityDetailSheet(
    amenity: Amenity,
    onClose: () -> Unit,
    onAddToItinerary: (category: String, title: String, note: String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
    ) {
        // Full visual banner with back button
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
        ) {
            Image(
                painter = painterResource(id = amenity.imageResId),
                contentDescription = amenity.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)),
                            startY = 300f
                        )
                    )
            )

            // Back floating button
            FilledIconButton(
                onClick = onClose,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f)),
                modifier = Modifier
                    .padding(24.dp)
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
            ) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Close", tint = Color.White)
            }

            // Info pinned over banner
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(24.dp)
            ) {
                Text(
                    text = amenity.title.uppercase(),
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = amenity.subtitle,
                    color = Color(0xFFE5B942), // Luxury gold
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Details content
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Stats Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("PRICING", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), fontWeight = FontWeight.Bold)
                    Text(amenity.price, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                Column {
                    Text("HOURS", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f), fontWeight = FontWeight.Bold)
                    Text(amenity.hours, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                }
            }

            // Description
            Column {
                Text(
                    text = "About",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = amenity.description,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)
                )
            }

            // Highlights
            Column {
                Text(
                    text = "Experiences & Highlights",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(8.dp))
                amenity.highlights.forEach { highlight ->
                    Row(
                        modifier = Modifier.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = "Check",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = highlight,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            // Interactive action: Add to custom Itinerary!
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = {
                    val category = when (amenity.id) {
                        "chateau" -> "Dining"
                        "spa" -> "Wellness"
                        "stable" -> "Adventure"
                        else -> "Leisure"
                    }
                    onAddToItinerary(category, amenity.title, "Visit the ${amenity.title} - planned from Explore screen.")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("btn_add_to_itinerary"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.List, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Add to My Day's Itinerary", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
    }
}

// --- ITINERARY SCREEN ---

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItineraryScreen(viewModel: LopotaViewModel) {
    val itinerary by viewModel.itinerary.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // Screen Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "My Perfect Day",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Schedule your bespoke activities",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )
            }

            // Add activity button
            Button(
                onClick = { showAddDialog = true },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("add_activity_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add")
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add", fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (itinerary.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.DateRange,
                        contentDescription = "Empty calendar",
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Your itinerary is empty",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                    Text(
                        text = "Tap 'Add' to map out your luxury Kakheti experiences.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(itinerary, key = { it.id }) { activity ->
                    ItineraryItemCard(
                        activity = activity,
                        onDeleteClick = { viewModel.removeItineraryActivity(activity.id) }
                    )
                }
            }
        }
    }

    // Add Activity Dialog
    if (showAddDialog) {
        AddActivityDialog(
            onDismiss = { showAddDialog = false },
            onConfirm = { time, title, category, notes ->
                viewModel.addItineraryActivity(time, title, category, notes)
                showAddDialog = false
            }
        )
    }
}

@Composable
fun ItineraryItemCard(activity: ItineraryActivity, onDeleteClick: () -> Unit) {
    val categoryColor = when (activity.category) {
        "Dining" -> Color(0xFF8B1E2E) // Wine burgundy
        "Wellness" -> Color(0xFF2C5E43) // Pine green
        "Adventure" -> Color(0xFFC59B27) // Kakheti gold
        else -> Color(0xFF4A5568) // Charcoal slate
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Time bubble with category badge coloring
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(categoryColor.copy(alpha = 0.15f))
                    .border(1.dp, categoryColor.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = activity.time,
                    color = categoryColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            // Text info
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(categoryColor)
                            .size(6.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = activity.category.uppercase(),
                        color = categoryColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = activity.title,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp
                )
                if (activity.notes.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = activity.notes,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }

            // Delete option
            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier.testTag("delete_activity_${activity.time}")
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete",
                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                )
            }
        }
    }
}

@Composable
fun AddActivityDialog(
    onDismiss: () -> Unit,
    onConfirm: (time: String, title: String, category: String, notes: String) -> Unit
) {
    var time by remember { mutableStateOf("12:00") }
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Dining") }
    var notes by remember { mutableStateOf("") }

    val categories = listOf("Dining", "Wellness", "Adventure", "Leisure")

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Add Resort Experience",
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                // Time Input
                OutlinedTextField(
                    value = time,
                    onValueChange = { time = it },
                    label = { Text("Time (HH:MM)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                // Title Input
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Experience Title") },
                    placeholder = { Text("e.g. Saperavi Cellar Tour") },
                    modifier = Modifier.fillMaxWidth().testTag("add_dialog_title"),
                    singleLine = true
                )

                // Category selection
                Column {
                    Text(
                        "Category",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        categories.forEach { cat ->
                            val isSelected = category == cat
                            FilterChip(
                                selected = isSelected,
                                onClick = { category = cat },
                                label = { Text(cat) }
                            )
                        }
                    }
                }

                // Notes input
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Personal Notes") },
                    placeholder = { Text("e.g. Booked via Sommelier") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )

                // Action buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = {
                            if (title.isNotBlank()) {
                                onConfirm(time, title, category, notes)
                            }
                        },
                        enabled = title.isNotBlank(),
                        modifier = Modifier.testTag("add_dialog_confirm")
                    ) {
                        Text("Add to Day")
                    }
                }
            }
        }
    }
}

// --- CONCIERGE CHAT SCREEN (GEMINI AI) ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConciergeScreen(viewModel: LopotaViewModel) {
    val chatMessages by viewModel.chatMessages.collectAsState()
    val customApiKey by viewModel.customApiKey.collectAsState()
    var inputText by remember { mutableStateOf("") }
    val coroutineScope = rememberCoroutineScope()
    var showApiKeyInput by remember { mutableStateOf(false) }

    // Evaluation for Warning display
    val isKeyEmpty = BuildConfig.GEMINI_API_KEY.isEmpty() || BuildConfig.GEMINI_API_KEY == "MY_GEMINI_API_KEY"
    val isCustomKeyEmpty = customApiKey.isBlank()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        // Title Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Buera Concierge",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "AI Sommelier & Resort Assistant",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                )
            }

            // Key settings trigger
            IconButton(
                onClick = { showApiKeyInput = !showApiKeyInput },
                modifier = Modifier.testTag("btn_api_settings")
            ) {
                Icon(
                    Icons.Default.Settings,
                    contentDescription = "AI Settings",
                    tint = if (isKeyEmpty && isCustomKeyEmpty) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
        }

        // Expanded/collapsed Custom API Key Settings Drawer
        AnimatedVisibility(visible = showApiKeyInput || (isKeyEmpty && isCustomKeyEmpty)) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "🔑 AI Key Settings",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "No runtime secret found. To enable the AI Sommelier, paste your Gemini API key below. It remains local to your app session.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                        lineHeight = 15.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = customApiKey,
                        onValueChange = { viewModel.setCustomApiKey(it) },
                        label = { Text("Paste Gemini API Key", fontSize = 12.sp) },
                        placeholder = { Text("AIzaSy...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_custom_api_key"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
                        )
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Chat conversation history
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            reverseLayout = false,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(chatMessages, key = { it.id }) { message ->
                ChatBubble(message)
            }
        }

        // Quick Suggestion Prompt Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val suggestions = listOf(
                "Tell me about Château Buera winery",
                "What organic therapies are at Forest Spa?",
                "How do they make Georgian wine in Qvevri?",
                "What Kakheti day-trips do you recommend?"
            )
            suggestions.forEach { prompt ->
                SuggestionChip(
                    onClick = {
                        inputText = ""
                        viewModel.sendChatMessage(prompt, coroutineScope)
                    },
                    label = { Text(prompt, fontSize = 11.sp) }
                )
            }
        }

        // Input message bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.ime),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("Ask your Chateau Buera concierge...") },
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_input_text"),
                shape = RoundedCornerShape(24.dp),
                maxLines = 3,
                keyboardOptions = KeyboardOptions(
                    imeAction = ImeAction.Send
                ),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (inputText.isNotBlank()) {
                            val temp = inputText
                            inputText = ""
                            viewModel.sendChatMessage(temp, coroutineScope)
                        }
                    }
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            FloatingActionButton(
                onClick = {
                    if (inputText.isNotBlank()) {
                        val temp = inputText
                        inputText = ""
                        viewModel.sendChatMessage(temp, coroutineScope)
                    }
                },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("chat_send_button")
            ) {
                Icon(Icons.Default.Send, contentDescription = "Send", modifier = Modifier.size(18.dp))
            }
        }

        // Required AI Prototype Safety Notice
        Text(
            text = "Notice: Buera Concierge utilizes an AI large language model prototype. Review important reservation or wine facts directly with resort management.",
            fontSize = 9.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
        )
    }
}

@Composable
fun ChatBubble(message: ChatMessage) {
    val alignment = if (message.isUser) Alignment.End else Alignment.Start
    val containerColor = if (message.isUser) {
        MaterialTheme.colorScheme.primary
    } else if (message.isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surface
    }

    val contentColor = if (message.isUser) {
        MaterialTheme.colorScheme.onPrimary
    } else if (message.isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    val bubbleShape = if (message.isUser) {
        RoundedCornerShape(16.dp, 16.dp, 0.dp, 16.dp)
    } else {
        RoundedCornerShape(16.dp, 16.dp, 16.dp, 0.dp)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalAlignment = alignment
    ) {
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = if (message.isUser) Arrangement.End else Arrangement.Start,
            modifier = Modifier.fillMaxWidth(0.85f)
        ) {
            if (!message.isUser) {
                // Chateau Buera custom avatar icon
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.AccountCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
            }

            Surface(
                shape = bubbleShape,
                color = containerColor,
                contentColor = contentColor,
                tonalElevation = if (message.isUser) 0.dp else 1.dp,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = message.text,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = message.timestamp,
                        fontSize = 9.sp,
                        color = contentColor.copy(alpha = 0.6f),
                        textAlign = TextAlign.End,
                        modifier = Modifier.align(Alignment.End)
                    )
                }
            }
        }
    }
}
