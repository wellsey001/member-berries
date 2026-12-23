@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.wellsey.memberberries

import android.app.DatePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

object Berry {
    val Bg = Color(0xFF1C0E24)
    val Bg2 = Color(0xFF341642)
    val Card = Color(0x1FFFFFFF)
    val Edge = Color(0x33FFFFFF)
    val Pink = Color(0xFFE8508F)
    val Purple = Color(0xFF8E5BD9)
    val Leaf = Color(0xFF7BD389)
    val Text = Color(0xFFFFF4FA)
    val Dim = Color(0xBFFFF4FA)
    val Faint = Color(0x80FFF4FA)
}

class MainActivity : ComponentActivity() {
    private val vm: Berries by viewModels()

    override fun onResume() {
        super.onResume()
        Transfer.onScreen = true
        // Finished while you were away: on to Snippy now you're back
        if (Transfer.state.value is Transfer.Ready) vm.deliver()
    }

    override fun onPause() {
        Transfer.onScreen = false
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        setContent {
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
            MaterialTheme(colorScheme = darkColorScheme(primary = Berry.Pink, secondary = Berry.Leaf, background = Berry.Bg, surface = Berry.Bg2)) {
com.wellsey.memberberries.SeasonalTheme {
                Box(
                    Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Berry.Bg2, Berry.Bg, Color(0xFF120818))))
                        .statusBarsPadding().navigationBarsPadding()
                ) {
                    when (val s = vm.stage) {
                        Stage.Setup -> SetupScreen(vm)
                        Stage.Choose -> ChooseScreen(vm)
                        is Stage.Working -> WorkingScreen(s, vm)
                        Stage.Results -> ResultsScreen(vm)
                    }
                }
            }
}
        
            com.wellsey.memberberries.SeasonalLayer()
        }
    }
    }
}

@Composable
private fun Logo(size: Int) {
    androidx.compose.foundation.layout.Box(Modifier.size(size.dp)) {
        Image(painterResource(R.drawable.berries), contentDescription = null, modifier = Modifier.size(size.dp))
        val ctx = androidx.compose.ui.platform.LocalContext.current
        androidx.compose.runtime.remember { Seasonal.load(ctx) }
        if (Seasonal.christmas) Image(painterResource(R.drawable.berries_xmas), contentDescription = null, modifier = Modifier.size(size.dp))
    }
}

@Composable
private fun Problem(vm: Berries) {
    vm.problem?.let {
        Text(
            it, color = Color(0xFFFFB4C8), fontSize = 14.sp,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x33E8508F)).padding(12.dp)
        )
    }
}

@Composable
private fun SetupScreen(vm: Berries) {
    var server by rememberSaveable { mutableStateOf("") }
    var key by rememberSaveable { mutableStateOf("") }
    val colours = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Berry.Pink, unfocusedBorderColor = Berry.Edge, focusedTextColor = Berry.Text, unfocusedTextColor = Berry.Text,
        focusedLabelColor = Berry.Pink, unfocusedLabelColor = Berry.Dim, cursorColor = Berry.Pink,
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(24.dp))
        Logo(120)
        Text("'Member Berries", color = Berry.Text, fontSize = 32.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 12.dp))
        Text("Your day, month or year, picked from Immich and cut into a video by Snippy.", color = Berry.Dim, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(28.dp))
        OutlinedTextField(server, { server = it }, Modifier.fillMaxWidth(), label = { Text("Immich address") }, placeholder = { Text("http://192.168.1.10:2283") },
            singleLine = true, colors = colours, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text("API key") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), colors = colours)
        Text(
            "Make one in Immich: your profile picture → Account Settings → API Keys → New API Key. It needs to view and download your photos (asset.read, asset.view, asset.download), or give it all permissions.",
            color = Berry.Faint, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)
        )
        Problem(vm)
        Button(
            onClick = { vm.connect(server, key) }, enabled = server.isNotBlank() && key.isNotBlank(),
            modifier = Modifier.fillMaxWidth().padding(top = 20.dp).height(54.dp), shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Berry.Pink, contentColor = Color.White),
        ) { Text("Connect", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(50)).background(if (on) Berry.Pink else Berry.Card)
            .border(1.dp, if (on) Berry.Pink else Berry.Edge, RoundedCornerShape(50))
            .combinedClickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (on) Color.White else Berry.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
}

private fun pickDate(ctx: android.content.Context, start: LocalDate, set: (LocalDate) -> Unit) {
    DatePickerDialog(ctx, { _, y, m, d -> set(LocalDate.of(y, m + 1, d)) }, start.year, start.monthValue - 1, start.dayOfMonth).show()
}

@Composable
private fun ChooseScreen(vm: Berries) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(44)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("'Member Berries", color = Berry.Text, fontSize = 24.sp, fontWeight = FontWeight.Black)
                Text("Ooh, 'member this?", color = Berry.Dim, fontSize = 14.sp)
            }
            IconButton(onClick = { vm.signOut() }) { Icon(Icons.Rounded.Logout, "Change Immich server", tint = Berry.Dim) }
        }
        Text("LOOK BACK AT", color = Berry.Faint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(top = 28.dp, bottom = 10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Scope.entries.forEach { s -> Chip(s.label, vm.scope == s, Modifier.weight(1f)) { vm.scope = s } }
        }
        // Which one
        Box(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(22.dp)).background(Berry.Card).border(1.dp, Berry.Edge, RoundedCornerShape(22.dp)).padding(8.dp)) {
            if (vm.scope == Scope.DATES) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { pickDate(ctx, vm.customFrom) { vm.customFrom = it } }, Modifier.weight(1f)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("From", color = Berry.Faint, fontSize = 12.sp)
                            Text(vm.customFrom.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")), color = Berry.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text("→", color = Berry.Dim, fontSize = 20.sp)
                    TextButton(onClick = { pickDate(ctx, vm.customUntil) { vm.customUntil = it } }, Modifier.weight(1f)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("To", color = Berry.Faint, fontSize = 12.sp)
                            Text(vm.customUntil.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")), color = Berry.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.step(-1) }) { Icon(Icons.Rounded.ChevronLeft, "Earlier", tint = Berry.Text) }
                    val (from, until) = vm.range
                    TextButton(onClick = { if (vm.scope == Scope.DAY) pickDate(ctx, vm.anchor) { vm.anchor = it } }, Modifier.weight(1f)) {
                        Text(Picker.label(vm.scope, from, until), color = Berry.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    }
                    IconButton(onClick = { vm.step(1) }, enabled = vm.range.second.isBefore(LocalDate.now())) {
                        Icon(Icons.Rounded.ChevronRight, "Later", tint = if (vm.range.second.isBefore(LocalDate.now())) Berry.Text else Berry.Faint)
                    }
                }
            }
        }
        Text("HOW MANY", color = Berry.Faint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(top = 24.dp, bottom = 10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(15 to "A taste", 30 to "A bowl", 60 to "A punnet", 100 to "The lot").forEach { (n, name) ->
                Chip(name, vm.length == n, Modifier.weight(1f)) { vm.length = n }
            }
        }
        Text(
            "About ${vm.length} photos and videos, spread across ${when (vm.scope) { Scope.DAY -> "the day"; Scope.MONTH -> "the month"; Scope.YEAR -> "the year"; Scope.DATES -> "those dates" }}. Near-duplicates, screenshots, blurry and dark shots are left out.",
            color = Berry.Faint, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp)
        )
        Problem(vm)
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { vm.find() }, modifier = Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(20.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Berry.Pink, contentColor = Color.White),
        ) {
            Icon(Icons.Rounded.AutoAwesome, null)
            Spacer(Modifier.width(8.dp))
            Text("Find the good bits", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(20.dp))
        SeasonalSetting()
    }
}

@Composable
private fun WorkingScreen(s: Stage.Working, vm: Berries) {
    BackHandler { vm.cancel() }
    val t = rememberInfiniteTransition(label = "bob")
    val bob by t.animateFloat(0.92f, 1.08f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "bob")
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.scale(bob)) { Logo(130) }
        Text(s.text, color = Berry.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 20.dp))
        if (s.sub.isNotEmpty()) Text(s.sub, color = Berry.Dim, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
        TextButton(onClick = { vm.cancel() }, Modifier.padding(top = 20.dp)) { Text("Cancel", color = Berry.Dim) }
    }
}

@Composable
private fun Thumb(vm: Berries, p: Pick, i: Int) {
    val im = vm.immich ?: return
    val haptic = LocalHapticFeedback.current
    val ctx = LocalContext.current
    val img by produceState(Thumbs.cached(p.asset.id), p.asset.id) { value = Thumbs.load(im, p.asset.id) }
    val out = vm.leftOut[p.asset.id] == true
    Box(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(Berry.Card)
            .combinedClickable(
                onClick = {
                    if (out) vm.toggle(p)
                    else if (!vm.swap(i)) android.widget.Toast.makeText(ctx, "Nothing else left to swap in. Hold to leave it out.", android.widget.Toast.LENGTH_SHORT).show()
                },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    vm.toggle(p)
                },
            )
    ) {
        img?.let { Image(it, null, Modifier.fillMaxSize().alpha(if (out) 0.25f else 1f), contentScale = ContentScale.Crop) }
        if (p.asset.video) {
            Row(
                Modifier.align(Alignment.BottomStart).padding(5.dp).clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(12.dp))
                val sec = p.asset.duration.toInt()
                Text("%d:%02d".format(sec / 60, sec % 60), color = Color.White, fontSize = 11.sp)
            }
        }
        if (p.asset.favourite) Icon(Icons.Rounded.Favorite, "Favourite", tint = Berry.Pink, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(16.dp))
        if (out) Text("Left out", color = Berry.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
    }
}

@Composable
private fun ResultsScreen(vm: Berries) {
    val ctx = LocalContext.current
    BackHandler { vm.stage = Stage.Choose }
    val installed = remember(vm.stage) { Handoff.snippyInstalled(ctx) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.stage = Stage.Choose }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Berry.Text) }
            Column(Modifier.weight(1f)) {
                Text(vm.title, color = Berry.Text, fontSize = 22.sp, fontWeight = FontWeight.Black)
                Text("${vm.kept.size} picked from %,d".format(vm.total), color = Berry.Dim, fontSize = 14.sp)
            }
        }
        Text(
            "Tap to swap one for another from the same moment. Hold to leave it out altogether.",
            color = Berry.Faint, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp)
        )
        LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.weight(1f).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 12.dp),
        ) {
            itemsIndexed(vm.picks, key = { _, p -> p.asset.id }) { i, p -> Thumb(vm, p, i) }
            item(span = { GridItemSpan(3) }) { Problem(vm) }
        }
        Column(Modifier.fillMaxWidth().background(Color(0xCC1C0E24)).padding(16.dp)) {
            vm.saved?.let {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x337BD389)).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { Text(it, color = Berry.Text, fontSize = 14.sp, modifier = Modifier.weight(1f)) }
            }
            vm.lastSwap?.let {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp)).background(Berry.Card).padding(start = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Swapped for another", color = Berry.Text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.undoSwap() }) { Text("Undo", color = Berry.Pink, fontWeight = FontWeight.Bold) }
                }
            }
            if (installed) {
                Button(
                    onClick = { vm.send(autoCut = true) }, enabled = vm.kept.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Berry.Pink, contentColor = Color.White),
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Auto-cut in Snippy", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { vm.send(autoCut = false) }, enabled = vm.kept.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(50.dp), shape = RoundedCornerShape(18.dp),
                ) {
                    Icon(Icons.Rounded.MovieCreation, null, tint = Berry.Text)
                    Spacer(Modifier.width(8.dp))
                    Text("Just import into Snippy", color = Berry.Text, fontSize = 16.sp)
                }
            }
            TextButton(
                onClick = { vm.saveToPhone() }, enabled = vm.kept.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            ) {
                Icon(Icons.Rounded.Download, null, tint = Berry.Dim)
                Spacer(Modifier.width(8.dp))
                Text("Save to phone (Member Berries folder)", color = Berry.Dim, fontSize = 15.sp)
            }
            if (!installed) {
                Text("Snippy isn't on this phone yet. Get it, then come back here.", color = Berry.Dim, fontSize = 14.sp, modifier = Modifier.padding(bottom = 10.dp))
                Button(
                    onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Handoff.SNIPPY_PAGE))) },
                    modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Berry.Purple, contentColor = Color.White),
                ) { Text("Get Snippy", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
