package com.shimul.smartdialer

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.app.KeyguardManager
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.WindowManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import android.provider.ContactsContract
import android.net.Uri

class InCallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val locked = (getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.statusBarColor = AndroidColor.TRANSPARENT
        window.navigationBarColor = AndroidColor.BLACK
        if (locked) {
            window.setBackgroundDrawable(ColorDrawable(AndroidColor.BLACK))
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT)
        } else {
            window.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.attributes = window.attributes.apply {
                width=(resources.displayMetrics.widthPixels*0.94f).toInt()
                height=(resources.displayMetrics.heightPixels*0.78f).toInt()
                gravity=Gravity.CENTER
                dimAmount=0.58f
            }
        }
        setContent { InCallScreen(onFinish = { finish() }) }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}

@Composable
private fun InCallScreen(onFinish: () -> Unit) {
    val context = LocalContext.current
    val call = SmartCallState.currentCall
    val state = SmartCallState.state
    val prefs = remember { context.getSharedPreferences("dialer_features", Context.MODE_PRIVATE) }
    val neon = remember { prefs.getString("call_theme", "neon") != "amoled" }
    val number = call?.details?.handle?.schemeSpecificPart ?: "Unknown number"
    val contactName = remember(number) { findCallContactName(context, number) }
    val title = contactName ?: number
    var showKeypad by remember { mutableStateOf(false) }
    var elapsed by remember { mutableIntStateOf(0) }
    var showAudioChoices by remember { mutableStateOf(false) }

    LaunchedEffect(call, state) {
        if (state == Call.STATE_ACTIVE || state == Call.STATE_HOLDING) {
            while (true) { delay(1000); elapsed++ }
        } else elapsed = 0
    }
    LaunchedEffect(state) {
        if (state == Call.STATE_DISCONNECTED) { delay(1100); onFinish() }
    }
    BackHandler(enabled = true) { (context as? Activity)?.moveTaskToBack(true) }

    val background = if (neon) Brush.linearGradient(listOf(Color(0xFF09051B), Color(0xFF321044), Color(0xFF8B075D), Color(0xFF08051C))) else Brush.linearGradient(listOf(Color.Black, Color.Black))
    val glass = if (neon) Color.White.copy(alpha = 0.17f) else Color(0xFF1B1B1F)
    val foreground = Color.White
    val accent = if (neon) Color(0xFFFF3D9A) else Color(0xFF3A3A3E)

    MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = Color.Black, surface = glass)) {
        Box(Modifier.fillMaxSize().background(background)) {
            if (neon) {
                Box(Modifier.fillMaxWidth().height(330.dp).align(Alignment.TopEnd).background(Brush.radialGradient(listOf(Color(0xFFB3137B).copy(alpha=.42f), Color.Transparent))))
                Box(Modifier.fillMaxWidth().height(360.dp).align(Alignment.BottomStart).background(Brush.radialGradient(listOf(Color(0xFF2A3BCE).copy(alpha=.35f), Color.Transparent))))
            }
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal=24.dp, vertical=18.dp),
                horizontalAlignment=Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(10.dp))
                Text(
                    when(state) {
                        Call.STATE_RINGING -> "Incoming call"
                        Call.STATE_DIALING, Call.STATE_CONNECTING -> "Calling…"
                        Call.STATE_HOLDING -> "Call on hold"
                        Call.STATE_ACTIVE -> "Ongoing call"
                        else -> "Call"
                    },
                    color=foreground.copy(alpha=.76f), fontSize=14.sp
                )
                Spacer(Modifier.height(18.dp))
                Box(Modifier.size(92.dp).background(glass, CircleShape), contentAlignment=Alignment.Center) {
                    Icon(Icons.Default.Person, null, tint=Color.White, modifier=Modifier.size(48.dp))
                }
                Text(title, color=foreground, fontSize=25.sp, fontWeight=FontWeight.SemiBold, modifier=Modifier.padding(top=16.dp))
                if (contactName != null) Text(number, color=foreground.copy(alpha=.72f), fontSize=14.sp, modifier=Modifier.padding(top=5.dp))
                Text(formatCallTime(elapsed), color=foreground.copy(alpha=.8f), fontSize=15.sp, modifier=Modifier.padding(top=8.dp))
                if (RecordingUiState.isRecording) {
                    Text(if (RecordingUiState.isPaused) "● Recording paused" else "● Recording active", color=Color(0xFFFF7777), fontSize=12.sp, modifier=Modifier.padding(top=10.dp))
                } else if (!RecordingUiState.status.isNullOrBlank()) {
                    Text(RecordingUiState.status ?: "", color=foreground.copy(alpha=.65f), fontSize=11.sp, modifier=Modifier.padding(top=8.dp))
                }

                Spacer(Modifier.height(34.dp))
                if (state == Call.STATE_RINGING) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceEvenly, verticalAlignment=Alignment.CenterVertically) {
                        BigCallButton(Icons.Default.CallEnd, "Decline", Color(0xFFE53935)) { runCatching { call?.reject(false, null) } }
                        BigCallButton(Icons.Default.Call, "Answer", Color(0xFF25B85A)) { runCatching { call?.answer(VideoProfile.STATE_AUDIO_ONLY) } }
                    }
                } else if (state == Call.STATE_ACTIVE || state == Call.STATE_HOLDING) {
                    if (showKeypad) {
                        Column(Modifier.fillMaxWidth().background(glass, RoundedCornerShape(24.dp)).padding(12.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
                                Text("Keypad", color=foreground, fontWeight=FontWeight.SemiBold, modifier=Modifier.weight(1f))
                                TextButton(onClick={showKeypad=false}) { Text("Done", color=foreground) }
                            }
                            listOf(listOf("1","2","3"),listOf("4","5","6"),listOf("7","8","9"),listOf("*","0","#")).forEach { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceEvenly) {
                                    row.forEach { digit ->
                                        TextButton(onClick={
                                            val c = digit.first()
                                            runCatching { call?.playDtmfTone(c) }
                                            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ runCatching { call?.stopDtmfTone() } }, 180)
                                        }, modifier=Modifier.weight(1f)) { Text(digit, color=foreground, fontSize=24.sp) }
                                    }
                                }
                            }
                        }
                    } else {
                        val muted = SmartCallState.isMuted
                        val route = SmartCallState.audioRoute
                        Column(verticalArrangement=Arrangement.spacedBy(22.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceEvenly) {
                                CallControl(Icons.Default.MicOff, if(muted) "Unmute" else "Mute", muted, glass, foreground) {
                                    SmartInCallService.instance?.setMuted(!muted)
                                }
                                CallControl(Icons.Default.Dialpad, "Keypad", false, glass, foreground) { showKeypad = true }
                                CallControl(Icons.Default.VolumeUp, "Speaker", route == CallAudioState.ROUTE_SPEAKER, glass, foreground) {
                                    SmartInCallService.instance?.setAudioRoute(if(route == CallAudioState.ROUTE_SPEAKER) CallAudioState.ROUTE_EARPIECE else CallAudioState.ROUTE_SPEAKER)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceEvenly) {
                                CallControl(if(state==Call.STATE_HOLDING) Icons.Default.PlayArrow else Icons.Default.Pause, if(state==Call.STATE_HOLDING) "Resume" else "Hold", state==Call.STATE_HOLDING, glass, foreground) {
                                    runCatching { if(state==Call.STATE_HOLDING) call?.unhold() else call?.hold() }
                                }
                                CallControl(if(RecordingUiState.isRecording) Icons.Default.StopCircle else Icons.Default.FiberManualRecord, if(RecordingUiState.isRecording) "Stop Rec" else "Record", RecordingUiState.isRecording, glass, foreground) {
                                    if (RecordingUiState.isRecording) CallRecordingService.stop(context) else CallRecordingService.start(context, number)
                                }
                                CallControl(if(RecordingUiState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause, if(RecordingUiState.isPaused) "Resume Rec" else "Pause Rec", RecordingUiState.isPaused, glass, foreground) {
                                    if (RecordingUiState.isRecording) {
                                        if (RecordingUiState.isPaused) CallRecordingService.resume(context) else CallRecordingService.pause(context)
                                    } else Toast.makeText(context, "Start recording first", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.Center) {
                        TextButton(onClick={showAudioChoices=!showAudioChoices}) {
                            Icon(Icons.Default.Bluetooth, null, tint=foreground)
                            Spacer(Modifier.width(6.dp))
                            Text("Audio options", color=foreground)
                        }
                    }
                    if (showAudioChoices) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceEvenly) {
                            TextButton(onClick={
                                val supported=SmartCallState.supportedAudioRoutes
                                if ((supported and CallAudioState.ROUTE_BLUETOOTH) != 0) SmartInCallService.instance?.setAudioRoute(CallAudioState.ROUTE_BLUETOOTH)
                                else Toast.makeText(context,"Bluetooth audio is not connected",Toast.LENGTH_SHORT).show()
                                showAudioChoices=false
                            }) { Text("Bluetooth", color=foreground) }
                            TextButton(onClick={SmartInCallService.instance?.setAudioRoute(CallAudioState.ROUTE_EARPIECE);showAudioChoices=false}) { Text("Earpiece", color=foreground) }
                            TextButton(onClick={SmartInCallService.instance?.setAudioRoute(CallAudioState.ROUTE_SPEAKER);showAudioChoices=false}) { Text("Speaker", color=foreground) }
                        }
                    }
                } else {
                    Text("Connecting…", color=foreground.copy(alpha=.7f), fontSize=14.sp)
                }

                Spacer(Modifier.height(34.dp))
                if (state != Call.STATE_RINGING) {
                    BigCallButton(Icons.Default.CallEnd, "End call", Color(0xFFD92836)) { runCatching { call?.disconnect() } }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun CallControl(icon: ImageVector, label: String, selected: Boolean, surface: Color, foreground: Color, onClick: () -> Unit) {
    Column(horizontalAlignment=Alignment.CenterHorizontally, modifier=Modifier.width(92.dp)) {
        Box(Modifier.size(68.dp).background(if(selected) Color(0xFF77777F).copy(alpha=.75f) else surface, CircleShape).clickable(onClick=onClick), contentAlignment=Alignment.Center) {
            Icon(icon, contentDescription=label, tint=foreground, modifier=Modifier.size(26.dp))
        }
        Text(label, color=foreground, fontSize=12.sp, modifier=Modifier.padding(top=8.dp))
    }
}

@Composable
private fun BigCallButton(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Column(horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.size(76.dp).background(color, CircleShape).clickable(onClick=onClick), contentAlignment=Alignment.Center) {
            Icon(icon, contentDescription=label, tint=Color.White, modifier=Modifier.size(32.dp))
        }
        Text(label, color=Color.White, fontSize=13.sp, modifier=Modifier.padding(top=8.dp))
    }
}

private fun findCallContactName(context: Context, number: String): String? {
    if (number.isBlank()) return null
    return runCatching {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}

private fun formatCallTime(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return String.format(java.util.Locale.getDefault(), "%02d:%02d", safe / 60, safe % 60)
}
