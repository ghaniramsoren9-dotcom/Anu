package com.ghaniram.zoya.settings

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghaniram.zoya.AnuSettingsStore
import com.ghaniram.zoya.ui.theme.LocalAnuColors

/**
 * Dedicated Settings screen for managing Anu's Room-persisted long-term memories.
 */
@Composable
fun AnuMemorySettingsScreen(
    store: AnuSettingsStore,
    memories: List<String>,
    listState: LazyListState = rememberLazyListState(),
    onAddMemory: (String) -> Unit,
    onRemoveMemory: (String) -> Unit,
    onClearAll: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAnuColors.current
    val assistantName = store.rememberAssistantName()

    var newMemoryText by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }

    val filtered = remember(memories, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) memories else memories.filter { it.contains(q, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        SettingsTopBar(
            title = "Memories",
            onBack = onBack
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 10.dp, bottom = 32.dp)
        ) {
            item {
                SettingsCardContainer {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.Psychology, null, tint = colors.accentPrimary, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "${memories.size} Saved ${if (memories.size == 1) "Memory" else "Memories"}",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = "$assistantName remembers these across Voice, Chat & Browser",
                                    fontSize = 11.5.sp,
                                    color = colors.textSecondary
                                )
                            }
                        }
                        if (memories.isNotEmpty()) {
                            IconButton(onClick = { confirmClear = true }) {
                                Icon(Icons.Outlined.DeleteSweep, "Clear all memories", tint = Color(0xFFEF4444))
                            }
                        }
                    }
                }
            }

            item {
                SettingsCardContainer {
                    Text(
                        text = "Teach $assistantName something new",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    BasicInputField(
                        value = newMemoryText,
                        onValueChange = { newMemoryText = it },
                        placeholder = "e.g. Call me at 7 PM for temple editing..."
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val clean = newMemoryText.trim()
                            if (clean.isBlank()) {
                                Toast.makeText(context, "Write a memory first", Toast.LENGTH_SHORT).show()
                            } else {
                                onAddMemory(clean)
                                newMemoryText = ""
                                Toast.makeText(context, "Memory saved!", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accentPrimary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(40.dp)
                    ) {
                        Icon(Icons.Outlined.Add, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Memory", fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (memories.isNotEmpty()) {
                item {
                    BasicInputField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "Search saved memories..."
                    )
                }
            }

            if (filtered.isEmpty()) {
                item {
                    SettingsTipBanner(
                        text = if (memories.isEmpty()) {
                            "No memories saved yet. Add a note above or tell $assistantName 'remember that...' during Chat or Voice."
                        } else {
                            "No saved memories match \"$searchQuery\"."
                        }
                    )
                }
            } else {
                items(filtered) { memoryFact ->
                    Surface(
                        shape = RoundedCornerShape(colors.cardCornerDp.dp),
                        color = colors.cardBackground,
                        border = BorderStroke(colors.cardBorderWidthDp.dp, colors.cardBorder),
                        shadowElevation = colors.cardElevationDp.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = memoryFact,
                                fontSize = 13.sp,
                                color = colors.textPrimary,
                                lineHeight = 18.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            IconButton(
                                onClick = {
                                    onRemoveMemory(memoryFact)
                                    Toast.makeText(context, "Memory removed", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    "Delete memory",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear All Memories?", fontWeight = FontWeight.Bold, color = colors.textPrimary) },
            text = {
                Text(
                    "This removes all ${memories.size} stored memories from $assistantName's local database.",
                    color = colors.textSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAll()
                        confirmClear = false
                        Toast.makeText(context, "All memories cleared", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Clear All", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            },
            containerColor = colors.cardBackground
        )
    }
}
