package com.shimul.smartdialer

import android.Manifest
import android.app.role.RoleManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.provider.CallLog
import android.provider.Settings
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.VideoProfile
import android.telecom.TelecomManager
import android.telecom.PhoneAccountHandle
import android.telephony.PhoneNumberUtils
import android.telephony.SubscriptionManager
import android.widget.Toast
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.io.File
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    private fun requiredPermissions(): Array<String> {
        val requested = mutableListOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG, Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_PHONE_NUMBERS, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) requested.add(Manifest.permission.POST_NOTIFICATIONS)
        return requested.distinct().toTypedArray()
    }
    private fun requestMissingPermissions() {
        val missing = requiredPermissions().filter { ContextCompat.checkSelfPermission(this,it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
    }
    private fun isDefaultDialer(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_DIALER)
    } else {
        getSystemService(TelecomManager::class.java).defaultDialerPackage == packageName
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SmartDialerApp(onDefaultDialer={requestDefaultDialer()},onPermissions={requestMissingPermissions()}) }
        window.decorView.post { if (!isDefaultDialer()) requestDefaultDialer() else requestMissingPermissions() }
    }
    private fun openDefaultAppsSettings() {
        val intent = Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this,"Open Settings > Apps > Default apps > Phone app",Toast.LENGTH_LONG).show()
        }
    }
    private fun requestDefaultDialer() {
        if (isDefaultDialer()) {
            requestMissingPermissions()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                runCatching {
                    startActivityForResult(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER), 41)
                }.onFailure { openDefaultAppsSettings() }
            } else {
                openDefaultAppsSettings()
                Toast.makeText(this,"Select Smart Dialer Pro under Settings > Default apps > Phone app. If it is not listed, restart the phone and try again.",Toast.LENGTH_LONG).show()
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                startActivityForResult(
                    Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                        .putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, packageName),
                    41
                )
            }.onFailure { openDefaultAppsSettings() }
        } else {
            openDefaultAppsSettings()
        }
    }
    @Deprecated("Deprecated by Android; retained for the system default-dialer result")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==41) {
            if(isDefaultDialer()) requestMissingPermissions()
            else Toast.makeText(this,"Smart Dialer Pro was not selected as the default phone app.",Toast.LENGTH_LONG).show()
        }
    }
}

private enum class Page(val title: String) { Home("Home"), Keypad("Keypad"), Recents("Recents"), Contacts("Contacts"), Recordings("Recordings"), Settings("Settings") }
private data class ContactItem(val id: Long, val name: String, val phone: String, val starred: Boolean, val photoUri: String?)
private data class CallItem(val id: Long, val name: String, val number: String, val type: Int, val date: Long, val duration: Long)
private data class AudioItem(val name: String, val file: File, val date: Long, val duration: Long)
private data class CallGroup(val number: String, val name: String, val calls: List<CallItem>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartDialerApp(onDefaultDialer: () -> Unit, onPermissions: () -> Unit) {
    var page by remember { mutableStateOf(Page.Home) }
    var number by remember { mutableStateOf("") }
    var contactSearch by remember { mutableStateOf("") }
    val voiceSearchLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken=result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if(!spoken.isNullOrBlank()) { contactSearch=spoken; page=Page.Contacts }
    }
    var dark by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    BackHandler(enabled = page != Page.Home || (page == Page.Keypad && number.isNotEmpty())) {
        if (page == Page.Keypad && number.isNotEmpty()) number = ""
        else page = Page.Home
    }
    var featureRefresh by remember { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    val isBangla = remember(featureRefresh) { ctx.getSharedPreferences("dialer_features",Context.MODE_PRIVATE).getString("language","en")=="bn" }
    val accentColor = remember(featureRefresh) { when(ctx.getSharedPreferences("dialer_features",Context.MODE_PRIVATE).getString("accent","blue")) { "green" -> Color(0xFF30D158); "orange" -> Color(0xFFFF9F0A); else -> Color(0xFF0A84FF) } }
    var showDialer by remember { mutableStateOf(false) }
    var selectedFilter by remember { mutableStateOf("All") }
    var showCallingCard by remember { mutableStateOf(false) }
    var showCardEditor by remember { mutableStateOf(false) }
    var pendingCall by remember { mutableStateOf<String?>(null) }
    var preferredPhoneAccount by remember { mutableStateOf<PhoneAccountHandle?>(null) }
    val requestCall: (String) -> Unit = { raw ->
        if(raw.isNotBlank()) {
            val prefs=ctx.getSharedPreferences("dialer_features",Context.MODE_PRIVATE)
            val country=prefs.getString("country_code","+880") ?: "+880"
            val cleaned=raw.replace(" ","").replace("-","")
            val normalized=if(cleaned.startsWith("0") && country.isNotBlank()) country+cleaned.drop(1) else cleaned
            pendingCall=normalized
        }
    }
    val bg = if (dark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val card = if (dark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val fg = if (dark) Color(0xFFF5F5F7) else Color(0xFF1C1C1E)
    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary=accentColor, background=bg, surface=card) else lightColorScheme(primary=accentColor)) {
        Scaffold(containerColor=bg, topBar={
            if(page!=Page.Keypad) {
            Column(Modifier.fillMaxWidth().background(bg).statusBarsPadding().padding(horizontal=14.dp, vertical=8.dp)) {
                Row(Modifier.fillMaxWidth().height(54.dp).background(card,RoundedCornerShape(28.dp)).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically) {
                    IconButton(onClick={page=Page.Settings}) { Icon(Icons.Default.Menu,"Open settings",tint=fg) }
                    OutlinedTextField(
                        value=contactSearch,
                        onValueChange={contactSearch=it;page=Page.Contacts},
                        modifier=Modifier.weight(1f),
                        singleLine=true,
                        placeholder={Text(if(isBangla) "কন্টাক্ট খুঁজুন" else "Search contacts")},
                        leadingIcon={Icon(Icons.Default.Search,null)},
                        textStyle=androidx.compose.ui.text.TextStyle(fontSize=16.sp,color=fg),
                        colors=OutlinedTextFieldDefaults.colors(
                            focusedBorderColor=Color.Transparent,
                            unfocusedBorderColor=Color.Transparent,
                            focusedContainerColor=Color.Transparent,
                            unfocusedContainerColor=Color.Transparent,
                            focusedTextColor=fg,
                            unfocusedTextColor=fg,
                            focusedPlaceholderColor=fg.copy(alpha=.55f),
                            unfocusedPlaceholderColor=fg.copy(alpha=.55f),
                            focusedLeadingIconColor=accentColor,
                            unfocusedLeadingIconColor=accentColor
                        )
                    )
                    IconButton(onClick={
                        val intent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_PROMPT,"Speak a contact name or phone number")
                        runCatching { voiceSearchLauncher.launch(intent) }
                            .onFailure { Toast.makeText(ctx,"Voice search is unavailable on this device",Toast.LENGTH_SHORT).show() }
                    }) { Icon(Icons.Default.Mic,"Voice search",tint=fg) }
                }
                if(page==Page.Home) LazyRow(
                    modifier=Modifier.fillMaxWidth().padding(top=12.dp),
                    horizontalArrangement=Arrangement.spacedBy(8.dp),
                    contentPadding=PaddingValues(end=4.dp)
                ) {
                    items(listOf("All","Missed","Incoming","Outgoing","Contacts","Non-spam")) { filter ->
                        val active=selectedFilter==filter
                        Surface(
                            onClick={selectedFilter=filter;if(filter=="Contacts") page=Page.Contacts},
                            shape=RoundedCornerShape(14.dp),
                            color=if(active) Color(0xFF3A3A3C) else card,
                            border=if(active) null else androidx.compose.foundation.BorderStroke(1.dp,fg.copy(alpha=.18f))
                        ) {
                            Text(filter,color=fg,maxLines=1,softWrap=false,modifier=Modifier.padding(horizontal=18.dp,vertical=10.dp),fontWeight=if(active) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
            }
        },
            bottomBar={ NavigationBar(containerColor=card) {
                NavigationBarItem(selected=page==Page.Home,onClick={page=Page.Home;refresh++},icon={Icon(Icons.Default.Home,"Home")},label={Text(if(isBangla) "হোম" else "Home")})
                NavigationBarItem(selected=page==Page.Keypad,onClick={page=Page.Keypad},icon={Icon(Icons.Default.Dialpad,"Keypad")},label={Text(if(isBangla) "কিপ্যাড" else "Keypad")})
                NavigationBarItem(selected=page==Page.Recents,onClick={page=Page.Recents;refresh++},icon={Icon(Icons.Default.History,"Recents")},label={Text("Recents")})
                NavigationBarItem(selected=page==Page.Contacts,onClick={page=Page.Contacts},icon={Icon(Icons.Default.Contacts,"Contacts")},label={Text(if(isBangla) "কন্টাক্ট" else "Contacts")})
                NavigationBarItem(selected=page==Page.Settings,onClick={page=Page.Settings},icon={Icon(Icons.Default.Settings,"Settings")},label={Text("Settings")})
            }}
        ) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).padding(horizontal=12.dp)) {
                ActiveCallPanel(fg,card)
                when(page) {
                    Page.Home -> {
                        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                        if(showCallingCard) Column(Modifier.fillMaxWidth().padding(top=14.dp,bottom=14.dp).background(card,RoundedCornerShape(24.dp)).padding(18.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Icon(Icons.Default.Badge,null,tint=Color(0xFF0A84FF),modifier=Modifier.size(48.dp))
                                Column(Modifier.weight(1f).padding(start=14.dp)) { Text(ctx.getSharedPreferences("dialer_features",Context.MODE_PRIVATE).getString("card_name","Create your calling card") ?: "Create your calling card",color=fg,fontSize=19.sp,fontWeight=FontWeight.SemiBold); Text(ctx.getSharedPreferences("dialer_features",Context.MODE_PRIVATE).getString("card_phone","Customize how you appear when making or receiving calls") ?: "Customize how you appear when making or receiving calls",color=fg.copy(alpha=.65f),fontSize=13.sp,modifier=Modifier.padding(top=5.dp)) }
                                IconButton(onClick={showCallingCard=false}){Icon(Icons.Default.Close,"Dismiss",tint=fg.copy(alpha=.65f))}
                            }
                            Button(onClick={showCardEditor=true},modifier=Modifier.fillMaxWidth().padding(top=12.dp),shape=RoundedCornerShape(28.dp),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF0A84FF),contentColor=Color(0xFF1C1C1E))){Text("Edit calling card")}
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Text("Favorites",color=fg,fontSize=17.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                            TextButton(onClick={openGoogleContacts(ctx)}){Text("View contacts")}
                        }
                        FavoriteStrip(card,fg,refresh,requestCall)
                        Text("Today",color=Color(0xFF0A84FF),fontSize=16.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.padding(top=18.dp,bottom=8.dp))
                        RecentCalls(card,fg,refresh,selectedFilter,{ number=it;page=Page.Keypad },requestCall)
                        }
                    }
                    Page.Keypad -> Box(Modifier.fillMaxWidth().weight(1f).statusBarsPadding()) { DialerPanel(number,{number=it},card,fg,requestCall,{preferredPhoneAccount=it}) }
                    Page.Recents -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        Text("Recents",color=fg,fontSize=26.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.padding(vertical=14.dp))
                        RecentCalls(card,fg,refresh,selectedFilter,{ number=it;page=Page.Keypad },requestCall)
                    }
                    Page.Contacts -> ContactList(card,fg,false,refresh,{refresh++},requestCall,contactSearch,{contactSearch=it})
                    Page.Recordings -> RecordingLibrary(card,fg,onPermissions)
                    Page.Settings -> SettingsPanel(card,fg,dark,{dark=it},onDefaultDialer,onPermissions,{page=Page.Recordings},{featureRefresh++})
                }
            }
        }
        if(showCardEditor) CallingCardEditor(onDismiss={showCardEditor=false},context=ctx)
        pendingCall?.let { numberToCall ->
            SimSelectionDialog(numberToCall, preferredPhoneAccount, onDismiss={pendingCall=null}, onSelected={ handle ->
                pendingCall=null
                val permitted=ContextCompat.checkSelfPermission(ctx,Manifest.permission.CALL_PHONE)==PackageManager.PERMISSION_GRANTED
                if(permitted) {
                    val extras=Bundle().apply { if(handle!=null) putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE,handle) }
                    val isDialerRoleHeld = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ctx.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_DIALER)
                    } else {
                        ctx.getSystemService(TelecomManager::class.java).defaultDialerPackage == ctx.packageName
                    }
                    if (!isDialerRoleHeld) {
                        Toast.makeText(ctx,"First select Smart Dialer Pro as your Default Phone app in Settings.",Toast.LENGTH_LONG).show()
                    } else {
                        runCatching { ctx.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel",numberToCall,null),extras) }
                            .onFailure { Toast.makeText(ctx,"Unable to place call. Check SIM selection and Phone permissions.",Toast.LENGTH_LONG).show() }
                    }
                } else {
                    Toast.makeText(ctx,"Allow Phone permission and select Smart Dialer Pro as the Default Phone app before calling.",Toast.LENGTH_LONG).show()
                }
            })
        }
    }
}

@Composable private fun SimSelectionDialog(number:String,preferred:PhoneAccountHandle?,onDismiss:()->Unit,onSelected:(PhoneAccountHandle?)->Unit) {
    val context=LocalContext.current
    val telecom=context.getSystemService(TelecomManager::class.java)
    val accounts=remember { runCatching { telecom.callCapablePhoneAccounts }.getOrDefault(emptyList()) }
    if(preferred!=null) {
        LaunchedEffect(number,preferred) { onSelected(preferred) }
    } else if(accounts.size>1) {
        AlertDialog(onDismissRequest=onDismiss,title={Text("Choose SIM")},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                accounts.forEachIndexed { index,handle ->
                    val label=runCatching { telecom.getPhoneAccount(handle)?.label?.toString() }.getOrNull()?.takeIf{it.isNotBlank()} ?: "SIM " + (index+1)
                    OutlinedButton(onClick={onSelected(handle)},modifier=Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.SimCard,null); Spacer(Modifier.width(8.dp)); Text(label)
                    }
                }
            }
        },confirmButton={TextButton(onClick=onDismiss){Text("Cancel")}})
    } else {
        LaunchedEffect(number) { onSelected(accounts.firstOrNull()) }
    }
}

@Composable private fun ActiveCallPanel(fg:Color,card:Color) { Spacer(Modifier.height(0.dp)) }

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun DialerPanel(number:String,onNumber:(String)->Unit,card:Color,fg:Color,onCall:(String)->Unit,onSimSelected:(PhoneAccountHandle?)->Unit) {
    val ctx=LocalContext.current
    val keypadView=LocalView.current
    val telecom=remember { ctx.getSystemService(TelecomManager::class.java) }
    val hasPhoneState=ContextCompat.checkSelfPermission(ctx,Manifest.permission.READ_PHONE_STATE)==PackageManager.PERMISSION_GRANTED
    val simAccounts=remember(hasPhoneState) { runCatching { telecom.callCapablePhoneAccounts }.getOrDefault(emptyList()) }
    val activeSubscriptions=remember(hasPhoneState) { if(hasPhoneState) runCatching { SubscriptionManager.from(ctx).activeSubscriptionInfoList.orEmpty() }.getOrDefault(emptyList()) else emptyList() }
    val simOptions=remember(activeSubscriptions,simAccounts) { if(activeSubscriptions.isNotEmpty()) activeSubscriptions.sortedBy { it.simSlotIndex }.mapIndexed { index, sub -> val handle=simAccounts.firstOrNull { it.id==sub.subscriptionId.toString() } ?: simAccounts.getOrNull(index); Triple("SIM ${sub.simSlotIndex+1}",sub.carrierName?.toString()?.takeIf { it.isNotBlank() } ?: "Mobile network",handle) } else simAccounts.mapIndexed { index, handle -> Triple("SIM ${index+1}",runCatching { telecom.getPhoneAccount(handle)?.label?.toString() }.getOrNull() ?: "Mobile network",handle) } }
    var selectedSim by remember { mutableIntStateOf(0) }
    var showSimMenu by remember { mutableStateOf(false) }
    val keys=remember { listOf("1","2","3","4","5","6","7","8","9","*","0","#") }
    val letters=remember { mapOf("2" to "ABC","3" to "DEF","4" to "GHI","5" to "JKL","6" to "MNO","7" to "PQRS","8" to "TUV","9" to "WXYZ","0" to "+") }
    val digits=remember(number) { number.filter { it.isDigit() } }
    val contactsAllowed=ContextCompat.checkSelfPermission(ctx,Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED
    var dialerContacts by remember { mutableStateOf<List<ContactItem>>(emptyList()) }
    LaunchedEffect(contactsAllowed) { dialerContacts=if(contactsAllowed) withContext(Dispatchers.IO) { loadContacts(ctx) } else emptyList() }
    val indexedContacts=remember(dialerContacts) { dialerContacts.map { contact -> Triple(contact,contact.phone.filter { it.isDigit() },t9Encode(contact.name)) } }
    val suggestions=remember(digits,indexedContacts) { if(digits.isBlank()) emptyList() else indexedContacts.asSequence().filter { (_,phoneDigits,t9) -> phoneDigits.contains(digits) || t9.startsWith(digits) }.map { it.first }.distinctBy { it.id }.take(5).toList() }
    Column(Modifier.fillMaxSize().padding(top=4.dp,bottom=2.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Box {
            Surface(onClick={showSimMenu=true},shape=RoundedCornerShape(18.dp),color=card,border=androidx.compose.foundation.BorderStroke(1.dp,Color(0xFF55565C))) {
                Row(Modifier.padding(horizontal=18.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(28.dp).background(Color(0xFF287A45),RoundedCornerShape(7.dp)),contentAlignment=Alignment.Center) { Text((selectedSim+1).toString(),color=Color.White,fontWeight=FontWeight.Bold,fontSize=15.sp) }
                    Spacer(Modifier.width(12.dp)); Text(simOptions.getOrNull(selectedSim)?.first ?: "SIM 1",color=fg,fontSize=17.sp,fontWeight=FontWeight.Medium,maxLines=1); Spacer(Modifier.width(14.dp)); Icon(Icons.Default.ArrowDropDown,null,tint=fg)
                }
            }
            DropdownMenu(expanded=showSimMenu,onDismissRequest={showSimMenu=false}) {
                if(simOptions.isEmpty()) DropdownMenuItem(text={Text("No active SIM found")},onClick={showSimMenu=false})
                else simOptions.forEachIndexed { index,option -> DropdownMenuItem(text={Column { Text(option.first); Text(option.second,fontSize=11.sp,color=Color.Gray) }},onClick={selectedSim=index;onSimSelected(option.third);showSimMenu=false}) }
            }
        }
        Spacer(Modifier.weight(0.58f))
        Row(Modifier.fillMaxWidth().height(78.dp).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(number.ifBlank { "" }.let { if(it.isBlank()) "" else (PhoneNumberUtils.formatNumber(it,Locale.getDefault().country) ?: it) },modifier=Modifier.weight(1f),color=fg,fontSize=30.sp,fontWeight=FontWeight.Normal,maxLines=1)
            IconButton(onClick={if(number.isNotEmpty()) onNumber(number.dropLast(1))},modifier=Modifier.size(48.dp).combinedClickable(onClick={if(number.isNotEmpty()) onNumber(number.dropLast(1))},onLongClick={onNumber("")})) { Icon(Icons.Default.Backspace,"Delete last digit; long press to clear",tint=Color(0xFF8E8E93),modifier=Modifier.size(28.dp)) }
        }
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            keys.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    row.forEach { key ->
                        Surface(onClick={onNumber(number+key);if(ctx.getSharedPreferences("dialer_features",Context.MODE_PRIVATE).getBoolean("haptics",true)) keypadView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)},modifier=Modifier.weight(1f).height(74.dp),shape=RoundedCornerShape(48.dp),color=Color(0xFF0D0E11),contentColor=Color(0xFFF5F5F7)) {
                            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) { Text(key,fontSize=30.sp,fontWeight=FontWeight.Normal,lineHeight=32.sp); if(!letters[key].isNullOrEmpty()) Text(letters[key].orEmpty(),fontSize=13.sp,color=Color(0xFFA7A8B0),lineHeight=16.sp) }
                        }
                    }
                }
            }
        }
        Button(onClick={if(number.isNotBlank()) onCall(number) else Toast.makeText(ctx,"Enter a phone number first",Toast.LENGTH_SHORT).show()},enabled=number.isNotBlank(),modifier=Modifier.width(154.dp).height(66.dp).padding(top=2.dp),shape=RoundedCornerShape(40.dp),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF79BD83),contentColor=Color(0xFF14241A),disabledContainerColor=Color(0xFF36563D),disabledContentColor=Color(0xFFB8E8C5))) { Icon(Icons.Default.Call,null,modifier=Modifier.size(26.dp)); Spacer(Modifier.width(12.dp)); Text("Call",fontSize=19.sp,fontWeight=FontWeight.Medium) }
        if(suggestions.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top=2.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text("CONTACT MATCHES",color=Color(0xFF0A84FF),fontSize=9.sp,fontWeight=FontWeight.Bold,letterSpacing=1.sp)
                suggestions.forEach { match ->
                    Row(Modifier.fillMaxWidth().background(Color(0xFF2C2C2E),RoundedCornerShape(12.dp)).clickable { onNumber(match.phone) }.padding(horizontal=10.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(30.dp).background(Color(0xFF48484A),CircleShape),contentAlignment=Alignment.Center) { Text(match.name.take(1).uppercase(),color=Color.White,fontWeight=FontWeight.Bold,fontSize=12.sp) }
                        Column(Modifier.weight(1f).padding(start=9.dp)) { Text(match.name,color=Color.White,fontWeight=FontWeight.SemiBold,fontSize=13.sp,maxLines=1); Text(match.phone,color=Color(0xFFAEAEB2),fontSize=11.sp) }
                        Icon(Icons.Default.Call,null,tint=Color(0xFF0A84FF))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick={onNumber("")},modifier=Modifier.weight(1f),shape=RoundedCornerShape(14.dp)) { Icon(Icons.Default.Clear,null); Text("Clear",fontSize=11.sp) }
            OutlinedButton(onClick={val clip=ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager; val pasted=clip.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.filter { it.isDigit() }.orEmpty(); if(pasted.isNotBlank()) onNumber(number+pasted) else Toast.makeText(ctx,"No phone number in clipboard",Toast.LENGTH_SHORT).show()},modifier=Modifier.weight(1f),shape=RoundedCornerShape(14.dp)) { Icon(Icons.Default.ContentPaste,null); Text("Paste",fontSize=11.sp) }
        }
        if(number.isNotBlank()) {
            OutlinedButton(
                onClick={
                    runCatching {
                        val contactIntent = Intent(Intent.ACTION_INSERT,ContactsContract.Contacts.CONTENT_URI)
                            .setType(ContactsContract.Contacts.CONTENT_TYPE)
                            .putExtra(ContactsContract.Intents.Insert.PHONE,number)
                        ctx.startActivity(contactIntent)
                    }.onFailure {
                        Toast.makeText(ctx,"Contacts app unavailable",Toast.LENGTH_SHORT).show()
                    }
                },
                modifier=Modifier.fillMaxWidth(),
                shape=RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.PersonAdd,null)
                Spacer(Modifier.width(8.dp))
                Text("Add number to contacts",fontSize=12.sp)
            }
        }
    }
}
private fun openContactInGoogleOrSystem(context: Context, contactId: Long) {
    val contactUri = runCatching {
        context.contentResolver.query(
            ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId),
            arrayOf(ContactsContract.Contacts.LOOKUP_KEY), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val lookup = cursor.getString(0)
                ContactsContract.Contacts.getLookupUri(contactId, lookup)
            } else null
        }
    }.getOrNull() ?: ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
    val googleIntent = Intent(Intent.ACTION_VIEW, contactUri)
        .setPackage("com.google.android.contacts")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(googleIntent)
    } catch (_: Exception) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, contactUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(context, "No compatible Contacts app is available", Toast.LENGTH_LONG).show()
        }
    }
}

private fun openGoogleContacts(context: Context) {
    val launch = runCatching { context.packageManager.getLaunchIntentForPackage("com.google.android.contacts") }.getOrNull()
    if (launch != null) runCatching { context.startActivity(launch) }.onFailure { Toast.makeText(context,"Google Contacts could not be opened",Toast.LENGTH_SHORT).show() }
    else runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)) }.onFailure { Toast.makeText(context,"Install or enable Google Contacts to open contacts directly",Toast.LENGTH_LONG).show() }
}

@Composable private fun FavoriteStrip(card:Color,fg:Color,refresh:Int,onCall:(String)->Unit) {
    val ctx=LocalContext.current
    val allowed=ContextCompat.checkSelfPermission(ctx,Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED
    var favorites by remember { mutableStateOf<List<ContactItem>>(emptyList()) }
    LaunchedEffect(refresh,allowed) { favorites=if(allowed) withContext(Dispatchers.IO) { loadContacts(ctx).filter{it.starred}.distinctBy{it.id}.take(12) } else emptyList() }
    if(favorites.isEmpty()) Text("No Google favorites yet • Add favorites in Google Contacts",color=fg.copy(alpha=.62f),fontSize=13.sp,modifier=Modifier.padding(vertical=12.dp).clickable{openGoogleContacts(ctx)})
    else LazyRow(horizontalArrangement=Arrangement.spacedBy(18.dp),contentPadding=PaddingValues(vertical=6.dp)) {
        items(favorites) { contact ->
            Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.width(70.dp).clickable{openContactInGoogleOrSystem(ctx,contact.id)}) {
                ContactAvatar(contact,58,fg)
                Text(contact.name,color=fg,fontSize=11.sp,maxLines=1)
            }
        }
        item { Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.width(70.dp).clickable{openGoogleContacts(ctx)}) { Box(Modifier.size(58.dp).background(card,CircleShape),contentAlignment=Alignment.Center){Icon(Icons.Default.PersonAdd,null,tint=fg)};Text("Add",color=fg,fontSize=11.sp) } }
    }
}

@Composable private fun ContactAvatar(contact:ContactItem,size:Int,fg:Color) {
    val context=LocalContext.current
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue=null,contact.photoUri) {
        value=if(contact.photoUri.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(contact.photoUri))?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()
        }
    }
    if(bitmap!=null) {
        Image(bitmap=bitmap!!,contentDescription=contact.name,modifier=Modifier.size(size.dp).background(Color(0xFF3A3A3C),RoundedCornerShape(14.dp)),contentScale=ContentScale.Crop)
    } else {
        Box(Modifier.size(size.dp).background(Color(0xFF3A3A3C),RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center) {
            Text(contact.name.trim().take(1).uppercase().ifBlank{"?"},color=fg,fontSize=(size*0.42f).sp,fontWeight=FontWeight.Medium)
        }
    }
}

@Composable private fun ContactList(card:Color,fg:Color,favoritesOnly:Boolean,refresh:Int,onRefresh:()->Unit,onCall:(String)->Unit,searchText:String,onSearchText:(String)->Unit) {
    val ctx=LocalContext.current
    val allowed=ContextCompat.checkSelfPermission(ctx,Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED
    var contacts by remember { mutableStateOf<List<ContactItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    val permissionLauncher=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if(it) onRefresh() }
    LaunchedEffect(refresh,allowed,favoritesOnly) {
        if(allowed) { loading=true; contacts=withContext(Dispatchers.IO) { loadContacts(ctx).filter{!favoritesOnly || it.starred} }; loading=false }
        else contacts=emptyList()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical=8.dp)) { Text(if(favoritesOnly) "Favorites" else "Google Contacts",fontSize=22.sp,fontWeight=FontWeight.Bold,color=fg); Text("Only contacts synced with your Google account",fontSize=11.sp,color=fg.copy(alpha=.6f)) }
            IconButton(onClick={openGoogleContacts(ctx)}){Icon(Icons.Default.OpenInNew,"Open Google Contacts",tint=fg)}
            IconButton(onClick={runCatching{ctx.startActivity(Intent(Intent.ACTION_INSERT,ContactsContract.Contacts.CONTENT_URI).setType(ContactsContract.Contacts.CONTENT_TYPE))}.onFailure{Toast.makeText(ctx,"Google Contacts unavailable",Toast.LENGTH_SHORT).show()}}){Icon(Icons.Default.PersonAdd,"Add contact",tint=fg)}
        }
        OutlinedTextField(value=searchText,onValueChange=onSearchText,modifier=Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("Search Google contacts")},leadingIcon={Icon(Icons.Default.Search,null)})
        if(!allowed) Button(onClick={permissionLauncher.launch(Manifest.permission.READ_CONTACTS)}){Text("Allow Google Contacts access")}
        else if(loading) Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center){CircularProgressIndicator()}
        else if(contacts.isEmpty()) Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center){Text("No Google account contacts synced. SIM contacts are hidden.",color=fg.copy(alpha=.65f),fontSize=13.sp)}
        else LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(7.dp),contentPadding=PaddingValues(bottom=14.dp)) {
            items(contacts.filter{it.name.contains(searchText,true)||it.phone.contains(searchText)}) { c ->
                Row(Modifier.fillMaxWidth().background(card,RoundedCornerShape(16.dp)).clickable { openContactInGoogleOrSystem(ctx,c.id) }.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    ContactAvatar(c,52,fg)
                    Column(Modifier.padding(start=12.dp).weight(1f)){Text(c.name,color=fg,fontWeight=FontWeight.SemiBold,fontSize=14.sp);Text(c.phone,color=fg.copy(alpha=.65f),fontSize=12.sp)}
                    if(c.starred) Icon(Icons.Default.Star,null,tint=Color(0xFFFFD60A))
                    IconButton(onClick={onCall(c.phone)}){Icon(Icons.Default.Call,"Call",tint=Color(0xFF30D158))}
                }
            }
        }
    }
}
private fun loadContacts(ctx:Context):List<ContactItem> {
    // Read only Google-account raw contacts; SIM/device-only contacts stay excluded.
    val rawIds=mutableListOf<Long>()
    ctx.contentResolver.query(
        ContactsContract.RawContacts.CONTENT_URI,
        arrayOf(ContactsContract.RawContacts._ID),
        ContactsContract.RawContacts.ACCOUNT_TYPE+" = ? AND "+ContactsContract.RawContacts.DELETED+" = 0",
        arrayOf("com.google"),null
    )?.use { raw ->
        val rawId=raw.getColumnIndexOrThrow(ContactsContract.RawContacts._ID)
        while(raw.moveToNext() && rawIds.size<3000) rawIds.add(raw.getLong(rawId))
    }
    if(rawIds.isEmpty()) return emptyList()
    val out=linkedMapOf<Long,ContactItem>()
    rawIds.chunked(400).forEach { chunk ->
        val placeholders=chunk.joinToString(",") { "?" }
        val args=chunk.map { it.toString() }.toTypedArray()
        val selection=ContactsContract.Data.RAW_CONTACT_ID+" IN ("+placeholders+") AND "+ContactsContract.Data.MIMETYPE+" = ?"
        val queryArgs=args+arrayOf(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
        ctx.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.CONTACT_ID,ContactsContract.Data.DISPLAY_NAME,ContactsContract.Data.DATA1,ContactsContract.Data.STARRED,ContactsContract.Data.PHOTO_URI),
            selection,queryArgs,ContactsContract.Data.DISPLAY_NAME+" COLLATE LOCALIZED ASC"
        )?.use { c ->
            val id=c.getColumnIndexOrThrow(ContactsContract.Data.CONTACT_ID)
            val ni=c.getColumnIndexOrThrow(ContactsContract.Data.DISPLAY_NAME)
            val pi=c.getColumnIndexOrThrow(ContactsContract.Data.DATA1)
            val si=c.getColumnIndexOrThrow(ContactsContract.Data.STARRED)
            val photo=c.getColumnIndex(ContactsContract.Data.PHOTO_URI)
            while(c.moveToNext() && out.size<2000) {
                val phone=c.getString(pi) ?: ""
                val contactId=c.getLong(id)
                if(phone.isNotBlank() && !out.containsKey(contactId)) {
                    out[contactId]=ContactItem(contactId,c.getString(ni) ?: "Unknown",phone,c.getInt(si)==1,if(photo>=0)c.getString(photo) else null)
                }
            }
        }
    }
    return out.values.toList()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun RecentCalls(card:Color,fg:Color,refresh:Int,filter:String,onNumber:(String)->Unit,onCall:(String)->Unit) {
 val ctx=LocalContext.current
 val allowed=ContextCompat.checkSelfPermission(ctx,Manifest.permission.READ_CALL_LOG)==PackageManager.PERMISSION_GRANTED
 var reload by remember { mutableIntStateOf(0) }
 var calls by remember { mutableStateOf<List<CallItem>>(emptyList()) }
 var loading by remember { mutableStateOf(false) }
 var failed by remember { mutableStateOf(false) }
 var timeline by remember { mutableStateOf<CallGroup?>(null) }
 var timelineLoading by remember { mutableStateOf(false) }
 val readPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)reload++}
 val writePermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(!it)Toast.makeText(ctx,"Call-log deletion may require the default Phone role.",Toast.LENGTH_LONG).show()}
 LaunchedEffect(timeline?.number) {
  val selected=timeline
  if(selected!=null){timelineLoading=true;val full=withContext(Dispatchers.IO){runCatching{loadCallTimeline(ctx,selected.number)}.getOrDefault(selected.calls)};timeline=selected.copy(calls=full);timelineLoading=false}
 }
 LaunchedEffect(allowed,refresh,reload) {
  if(allowed){loading=true;val result=withContext(Dispatchers.IO){runCatching{loadCalls(ctx)}};calls=result.getOrDefault(emptyList());failed=result.isFailure;loading=false}
  else{calls=emptyList();failed=false}
 }
 val groups=remember(calls,filter) {
  calls.groupBy{it.number}.map{(number,items)->
   val filtered=items.filter{c->when(filter){"Missed"->c.type==CallLog.Calls.MISSED_TYPE;"Incoming"->c.type==CallLog.Calls.INCOMING_TYPE;"Outgoing"->c.type==CallLog.Calls.OUTGOING_TYPE;"Non-spam"->!isLocallyReportedSpam(ctx,c.number);else->true}}
   CallGroup(number,items.firstOrNull()?.name?.takeIf{it.isNotBlank()}?:number,filtered)
  }.filter{it.calls.isNotEmpty()}.sortedByDescending{it.calls.maxOfOrNull{c->c.date}?:0L}
 }
 fun deleteGroup(group:CallGroup){
  if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.WRITE_CALL_LOG)!=PackageManager.PERMISSION_GRANTED){writePermission.launch(Manifest.permission.WRITE_CALL_LOG);Toast.makeText(ctx,"Android may require Smart Dialer Pro to be the default Phone app.",Toast.LENGTH_LONG).show();return}
  val result=runCatching{ctx.contentResolver.delete(CallLog.Calls.CONTENT_URI,CallLog.Calls.NUMBER + " = ?",arrayOf(group.number))}
  if(result.isSuccess){calls=calls.filterNot{it.number==group.number};Toast.makeText(ctx,"Call records deleted",Toast.LENGTH_SHORT).show()}else Toast.makeText(ctx,"Android did not allow deleting these records",Toast.LENGTH_LONG).show()
 }
 if(!allowed){
  Column(Modifier.fillMaxWidth().padding(vertical=12.dp).background(card,RoundedCornerShape(18.dp)).padding(16.dp)){
   Text("Call history is turned off",color=fg,fontWeight=FontWeight.SemiBold,fontSize=15.sp)
   Text("Allow Call log access to show incoming, outgoing and missed calls here.",color=fg.copy(alpha=.65f),fontSize=12.sp)
   Button(onClick={readPermission.launch(Manifest.permission.READ_CALL_LOG)},modifier=Modifier.padding(top=10.dp)){Text("Enable call history")}
  }
 }else if(loading&&calls.isEmpty()) Row(Modifier.fillMaxWidth().padding(18.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){CircularProgressIndicator(Modifier.size(20.dp),strokeWidth=2.dp);Text("Loading recent calls…",color=fg.copy(alpha=.65f),fontSize=12.sp,modifier=Modifier.padding(start=10.dp))}
 else if(failed||calls.isEmpty()) Column(Modifier.fillMaxWidth().padding(vertical=12.dp).background(card,RoundedCornerShape(18.dp)).padding(16.dp)){
  Text(if(failed)"Unable to read call history" else "No recent calls found",color=fg,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
  OutlinedButton(onClick={reload++},modifier=Modifier.padding(top=8.dp)){Icon(Icons.Default.Refresh,null);Spacer(Modifier.width(6.dp));Text("Refresh")}
 }else if(groups.isEmpty()) Text("No calls for this filter.",color=fg.copy(alpha=.65f),modifier=Modifier.padding(vertical=10.dp),fontSize=12.sp)
 else Column(verticalArrangement=Arrangement.spacedBy(7.dp),modifier=Modifier.fillMaxWidth().padding(bottom=12.dp)){
  groups.take(100).forEach{group->
   val latest=group.calls.maxByOrNull{it.date}!!
   val hasMissed=group.calls.any{it.type==CallLog.Calls.MISSED_TYPE}
   var drag by remember(group.number){mutableFloatStateOf(0f)}
   Row(Modifier.fillMaxWidth().pointerInput(group.number,group.calls.size){
    detectHorizontalDragGestures(onHorizontalDrag={change,amount->drag+=amount;change.consume()},onDragEnd={when{drag>85f->onCall(group.number);drag < -85f->deleteGroup(group)};drag=0f})
   }.background(card,RoundedCornerShape(16.dp)).clickable{timeline=group}.padding(horizontal=12.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
    Icon(when(latest.type){CallLog.Calls.INCOMING_TYPE->Icons.Default.CallReceived;CallLog.Calls.MISSED_TYPE->Icons.Default.CallMissed;else->Icons.Default.CallMade},null,tint=if(hasMissed)Color(0xFFFF453A)else Color(0xFF30D158),modifier=Modifier.size(21.dp))
    Column(Modifier.weight(1f).padding(start=10.dp)){
     Row(verticalAlignment=Alignment.CenterVertically){Text(group.name,color=fg,fontWeight=FontWeight.Medium,fontSize=14.sp,maxLines=1,modifier=Modifier.weight(1f));if(hasMissed)Text("MISSED",color=Color(0xFFFF453A),fontSize=9.sp,fontWeight=FontWeight.Bold);if(group.calls.size>1)Text(" ×" + group.calls.size,color=fg.copy(alpha=.6f),fontSize=11.sp)}
     Text(group.number+" • "+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(latest.date)),fontSize=11.sp,color=fg.copy(alpha=.62f),maxLines=1)
     Text(formatCallDuration(latest.duration)+" • Tap for timeline · Swipe ← delete / → call",fontSize=10.sp,color=fg.copy(alpha=.48f),maxLines=1)
    }
    IconButton(onClick={onCall(group.number)}){Icon(Icons.Default.Call,"Call back",tint=Color(0xFF30D158),modifier=Modifier.size(20.dp))}
   }
  }
 }
 timeline?.let{group->AlertDialog(onDismissRequest={timeline=null},title={Text(group.name)},text={
  Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
   Text(group.number,color=fg.copy(alpha=.7f),fontSize=12.sp)
   group.calls.sortedByDescending{it.date}.forEach{c->Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
    Icon(when(c.type){CallLog.Calls.MISSED_TYPE->Icons.Default.CallMissed;CallLog.Calls.INCOMING_TYPE->Icons.Default.CallReceived;else->Icons.Default.CallMade},null,tint=if(c.type==CallLog.Calls.MISSED_TYPE)Color(0xFFFF453A)else Color(0xFF30D158))
    Column(Modifier.weight(1f).padding(start=9.dp)){Text(when(c.type){CallLog.Calls.MISSED_TYPE->"Missed call";CallLog.Calls.INCOMING_TYPE->"Incoming call";CallLog.Calls.OUTGOING_TYPE->"Outgoing call";else->"Call"},fontWeight=FontWeight.Medium);Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(Date(c.date)),fontSize=11.sp,color=fg.copy(alpha=.65f))}
    Text(formatCallDuration(c.duration),fontSize=11.sp,color=fg.copy(alpha=.7f))
   }}
  }
 },confirmButton={TextButton(onClick={timeline=null}){Text("Close")}},dismissButton={TextButton(onClick={deleteGroup(group);timeline=null}){Text("Delete all",color=Color(0xFFFF453A))}})}
}
private fun formatCallDuration(seconds:Long):String = String.format(Locale.getDefault(),"%d:%02d",seconds/60,seconds%60)

private fun lookupCallerName(context:Context,number:String):String? {
    if(number.isBlank() || ContextCompat.checkSelfPermission(context,Manifest.permission.READ_CONTACTS)!=PackageManager.PERMISSION_GRANTED) return null
    return runCatching { context.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI,Uri.encode(number)),arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),null,null,null)?.use { c -> if(c.moveToFirst()) c.getString(0) else null } }.getOrNull()
}

private fun isLocallyReportedSpam(ctx:Context,number:String):Boolean = ctx.getSharedPreferences("dialer_features",Context.MODE_PRIVATE).getStringSet("spam_numbers", emptySet())?.contains(number.filter{it.isDigit()})==true

private fun loadCalls(ctx:Context):List<CallItem>{
 val out=mutableListOf<CallItem>()
 val uri=CallLog.Calls.CONTENT_URI.buildUpon().appendQueryParameter("limit","300").build()
 ctx.contentResolver.query(uri,arrayOf(CallLog.Calls._ID,CallLog.Calls.CACHED_NAME,CallLog.Calls.NUMBER,CallLog.Calls.TYPE,CallLog.Calls.DATE,CallLog.Calls.DURATION),null,null,CallLog.Calls.DATE+" DESC")?.use{c->
  val id=c.getColumnIndexOrThrow(CallLog.Calls._ID);val n=c.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME);val p=c.getColumnIndexOrThrow(CallLog.Calls.NUMBER);val t=c.getColumnIndexOrThrow(CallLog.Calls.TYPE);val d=c.getColumnIndexOrThrow(CallLog.Calls.DATE);val du=c.getColumnIndexOrThrow(CallLog.Calls.DURATION)
  while(c.moveToNext()&&out.size<300){val phone=c.getString(p)?:"";out.add(CallItem(c.getLong(id),c.getString(n)?.takeIf{it.isNotBlank()}?:phone.ifBlank{"Unknown"},phone,c.getInt(t),c.getLong(d),c.getLong(du)))}
 }
 return out
}

private fun loadCallTimeline(ctx:Context,number:String):List<CallItem>{
 val out=mutableListOf<CallItem>()
 ctx.contentResolver.query(CallLog.Calls.CONTENT_URI,arrayOf(CallLog.Calls._ID,CallLog.Calls.CACHED_NAME,CallLog.Calls.NUMBER,CallLog.Calls.TYPE,CallLog.Calls.DATE,CallLog.Calls.DURATION),CallLog.Calls.NUMBER+" = ?",arrayOf(number),CallLog.Calls.DATE+" DESC")?.use{c->
  val id=c.getColumnIndexOrThrow(CallLog.Calls._ID);val n=c.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME);val p=c.getColumnIndexOrThrow(CallLog.Calls.NUMBER);val t=c.getColumnIndexOrThrow(CallLog.Calls.TYPE);val d=c.getColumnIndexOrThrow(CallLog.Calls.DATE);val du=c.getColumnIndexOrThrow(CallLog.Calls.DURATION)
  while(c.moveToNext()){val phone=c.getString(p)?:"";out.add(CallItem(c.getLong(id),c.getString(n)?.takeIf{it.isNotBlank()}?:phone.ifBlank{"Unknown"},phone,c.getInt(t),c.getLong(d),c.getLong(du)))}
 }
 return out
}

private fun t9Encode(value:String):String {
    val map=mapOf(
        'A' to '2','B' to '2','C' to '2','D' to '3','E' to '3','F' to '3',
        'G' to '4','H' to '4','I' to '4','J' to '5','K' to '5','L' to '5',
        'M' to '6','N' to '6','O' to '6','P' to '7','Q' to '7','R' to '7','S' to '7',
        'T' to '8','U' to '8','V' to '8','W' to '9','X' to '9','Y' to '9','Z' to '9'
    )
    return value.uppercase().mapNotNull { map[it] }.joinToString("")
}

@Composable private fun RecordingLibrary(card:Color,fg:Color,onPermissions:()->Unit){
 val ctx=LocalContext.current
 val folder=remember{File(ctx.getExternalFilesDir(null),"Recordings")}
 var audio by remember{mutableStateOf<List<AudioItem>>(emptyList())};var info by remember{mutableStateOf<String?>(null)};var player by remember{mutableStateOf<MediaPlayer?>(null)};var playingPath by remember{mutableStateOf<String?>(null)};var playing by remember{mutableStateOf(false)}
 fun reload(){audio=loadAudioFiles(folder)}
 LaunchedEffect(Unit){audio=withContext(Dispatchers.IO){loadAudioFiles(folder)}}
 DisposableEffect(Unit){onDispose{runCatching{player?.stop()};runCatching{player?.release()};player=null}}
 Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top=10.dp,bottom=24.dp)){
  Text("Recordings",fontSize=25.sp,fontWeight=FontWeight.Bold,color=fg)
  Text("Only recordings created by Smart Dialer Pro are shown here.",color=fg.copy(alpha=.65f),fontSize=12.sp,modifier=Modifier.padding(top=4.dp,bottom=14.dp))
  Row(Modifier.fillMaxWidth().background(card,RoundedCornerShape(18.dp)).padding(14.dp),verticalAlignment=Alignment.CenterVertically){
   Column(Modifier.weight(1f)){Text("Private recording files",color=fg,fontWeight=FontWeight.SemiBold);Text(audio.size.toString() + " app recordings • " + (audio.sumOf{it.file.length()}/1024/1024) + " MB",color=fg.copy(alpha=.6f),fontSize=11.sp)}
   IconButton(onClick={reload()}){Icon(Icons.Default.Refresh,"Refresh recordings",tint=Color(0xFF0A84FF))}
  }
  if(audio.isEmpty())Text("No Smart Dialer Pro recordings found.",color=fg.copy(alpha=.65f),fontSize=13.sp,modifier=Modifier.padding(vertical=16.dp))
  audio.forEach{item->Row(Modifier.fillMaxWidth().padding(top=7.dp).background(card,RoundedCornerShape(15.dp)).padding(13.dp),verticalAlignment=Alignment.CenterVertically){
   Icon(Icons.Default.AudioFile,null,tint=Color(0xFF0A84FF))
   Column(Modifier.weight(1f).padding(start=10.dp)){Text(item.name,color=fg,fontWeight=FontWeight.Medium,fontSize=13.sp,maxLines=1);Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(Date(item.date))+" • "+formatRecordingDuration(item.duration),color=fg.copy(alpha=.6f),fontSize=10.sp)}
   IconButton(onClick={
    if(playingPath==item.file.absolutePath&&playing){runCatching{player?.pause()};playing=false}
    else{runCatching{player?.stop()};runCatching{player?.release()};val next=runCatching{MediaPlayer().apply{setDataSource(item.file.absolutePath);prepare();start();setOnCompletionListener{playing=false;playingPath=null}}}.getOrNull();player=next;playingPath=if(next!=null)item.file.absolutePath else null;playing=next!=null;if(next==null)info="This recording could not be played."}
   }){Icon(if(playingPath==item.file.absolutePath&&playing)Icons.Default.PauseCircle else Icons.Default.PlayCircle,"Play recording",tint=Color(0xFF30D158),modifier=Modifier.size(27.dp))}
   IconButton(onClick={if(item.file.delete())reload()else info="Could not delete this recording."}){Icon(Icons.Default.Delete,"Delete recording",tint=Color(0xFFFF453A))}
  }}
  Text("Recording scope",fontWeight=FontWeight.Bold,color=fg,fontSize=16.sp,modifier=Modifier.padding(top=18.dp,bottom=5.dp))
  Row(Modifier.fillMaxWidth().padding(top=6.dp).background(card,RoundedCornerShape(15.dp)).padding(14.dp),verticalAlignment=Alignment.CenterVertically){Icon(Icons.Default.PhoneInTalk,null,tint=Color(0xFF30D158));Column(Modifier.weight(1f).padding(start=10.dp)){Text("Cellular SIM calls only",color=fg,fontWeight=FontWeight.Medium,fontSize=13.sp);Text("Internet calling apps are not included or scanned.",color=fg.copy(alpha=.6f),fontSize=11.sp)}}
  Text("Recordings created by Smart Dialer Pro are stored privately in this app. Remote caller audio pickup depends on Android, device routing and microphone permissions; speaker mode may improve pickup. Obtain required consent.",fontSize=11.sp,color=fg.copy(alpha=.62f),modifier=Modifier.padding(top=12.dp))
 }
 info?.let{AlertDialog(onDismissRequest={info=null},title={Text("Recording information")},text={Text(it)},confirmButton={TextButton(onClick={info=null}){Text("OK")}})}
}

private fun formatRecordingDuration(durationMs:Long):String { val total=(durationMs/1000L).coerceAtLeast(0L); return String.format(Locale.getDefault(),"%02d:%02d",total/60,total%60) }
private fun loadAudioFiles(folder:File):List<AudioItem> = runCatching{
 folder.listFiles()?.filter{it.isFile&&it.extension.lowercase(Locale.ROOT) in setOf("m4a","mp3","aac","3gp","wav")}?.sortedByDescending{it.lastModified()}?.take(300)?.map{AudioItem(it.name,it,it.lastModified(),0L)}?:emptyList()
}.getOrDefault(emptyList())

@Composable private fun SettingsPanel(card:Color,fg:Color,dark:Boolean,onDark:(Boolean)->Unit,onDefault:()->Unit,onPermissions:()->Unit,onRecordings:()->Unit,onFeatureChanged:()->Unit) {
    val context = LocalContext.current
    var showSpamManager by remember { mutableStateOf(false) }
    var showAssisted by remember { mutableStateOf(false) }
    var showGestureInfo by remember { mutableStateOf(false) }
    var showDisplay by remember { mutableStateOf(false) }
    var showLanguage by remember { mutableStateOf(false) }
    var showSounds by remember { mutableStateOf(false) }
    var showCallTheme by remember { mutableStateOf(false) }
    val ringtonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val picked = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (result.resultCode == android.app.Activity.RESULT_OK && picked != null) {
            context.getSharedPreferences("ringtone_preferences",Context.MODE_PRIVATE).edit().putString("custom_ringtone_uri",picked.toString()).apply()
            Toast.makeText(context,"Custom incoming ringtone saved",Toast.LENGTH_SHORT).show()
        }
    }
    var infoTitle by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom=20.dp)) {
        Text("Settings",fontSize=28.sp,fontWeight=FontWeight.Medium,color=fg,modifier=Modifier.padding(vertical=20.dp))
        Text("Call Assist",color=Color(0xFF0A84FF),fontWeight=FontWeight.SemiBold,modifier=Modifier.padding(start=12.dp,bottom=8.dp))
        SettingRow("Caller ID & spam","Incoming number display + your local spam list",card,fg,{showSpamManager=true})
        Text("General",color=Color(0xFF0A84FF),fontWeight=FontWeight.SemiBold,modifier=Modifier.padding(start=12.dp,top=18.dp,bottom=8.dp))
        SettingRow("Assisted dialing","Set default country code for local numbers",card,fg,{showAssisted=true})
        SettingRow("Blocked numbers","Manage your local spam list",card,fg,{showSpamManager=true})
        SettingRow("Calling accounts","SIM choice is shown when you place a call",card,fg,{infoTitle="Calling accounts";infoMessage="Available SIMs are detected from Android Telecom. When you place a call, choose the SIM in the in-app SIM selector. Carrier-level SIM settings remain managed by Android."})
        SettingRow("Display options","Choose accent color and interface density",card,fg,{showDisplay=true})
        SettingRow("In-call appearance","Neon Liquid Glass or Pure AMOLED",card,fg,{showCallTheme=true})
        SettingRow("Incoming call gesture","Swipe left to reject or right to answer while ringing",card,fg,{showGestureInfo=true})
        SettingRow("Incoming ringtone","Choose a custom ringtone; Google contact ringtones take priority",card,fg,{
            val existing=context.getSharedPreferences("ringtone_preferences",Context.MODE_PRIVATE).getString("custom_ringtone_uri",null)?.let(Uri::parse)
            val intent=Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE,RingtoneManager.TYPE_RINGTONE)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE,"Choose incoming call ringtone")
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT,true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT,false)
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,existing)
            }
            ringtonePicker.launch(intent)
        })
        SettingRow("Sounds and vibration","Dialpad tones and haptic feedback",card,fg,{showSounds=true})
        SettingRow("Voicemail","Carrier-managed voicemail settings",card,fg,{infoTitle="Voicemail";infoMessage="Voicemail number and setup are supplied by your mobile carrier. This screen explains the setting; Android or your carrier may provide the actual voicemail configuration."})
        SettingRow("Contact ringtones","Set a different ringtone for each person in Google Contacts",card,fg,{openGoogleContacts(context)})
        Text("Smart Dialer Pro",color=Color(0xFF0A84FF),fontWeight=FontWeight.SemiBold,modifier=Modifier.padding(start=12.dp,top=20.dp,bottom=8.dp))
        Row(Modifier.fillMaxWidth().background(card,RoundedCornerShape(16.dp)).padding(16.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("iOS-inspired dark appearance",color=fg);Text("Pure black, graphite surfaces and clean system typography",color=fg.copy(alpha=.6f),fontSize=12.sp)};Switch(dark,onDark)}
        SettingRow("Default phone app","Set Smart Dialer Pro as the system dialer",card,fg,{onDefault()})
        SettingRow("Incoming call full-screen access","Allow the screen to wake and show calls over the lock screen",card,fg,{
            val intent = if (Build.VERSION.SDK_INT >= 34) Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).setData(Uri.parse("package:"+context.packageName))
                else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName)
            runCatching { context.startActivity(intent) }
        })
        SettingRow("Permissions","Contacts, call log, microphone and notification access",card,fg,onPermissions)
        var autoRecording by remember { mutableStateOf(context.getSharedPreferences("recording_preferences",Context.MODE_PRIVATE).getBoolean("auto_recording_enabled",true)) }
        Row(Modifier.fillMaxWidth().padding(top=8.dp).background(card,RoundedCornerShape(16.dp)).clickable {
            autoRecording=!autoRecording
            context.getSharedPreferences("recording_preferences",Context.MODE_PRIVATE).edit().putBoolean("auto_recording_enabled",autoRecording).apply()
        }.padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Automatic call recording",color=fg,fontWeight=FontWeight.Medium)
                Text("Starts when a call connects • voice recognition source with visible notification",color=fg.copy(alpha=.6f),fontSize=12.sp)
            }
            Switch(checked=autoRecording,onCheckedChange={enabled ->
                autoRecording=enabled
                context.getSharedPreferences("recording_preferences",Context.MODE_PRIVATE).edit().putBoolean("auto_recording_enabled",enabled).apply()
            })
        }
        SettingRow("Enable two-way recording helper","Turn on Smart Dialer Pro in Accessibility settings, like Cube ACR's connector",card,fg,{infoTitle="Recording helper";infoMessage="For Android 10+, Cube ACR recommends the VOICE_RECOGNITION source with its Accessibility connector enabled and force in-communication mode. Enable Smart Dialer Pro Recording Helper in the next screen, then make a short test call. Android/OEM restrictions can still affect results.";context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))})
        SettingRow("Recording compatibility","View supported recording and device limitations",card,fg,{infoTitle="Recording compatibility";infoMessage="AMR-NB 3GP recording uses VOICE_RECOGNITION first on Android 10+ (Cube-style compatibility path), then VOICE_COMMUNICATION, with microphone as a last fallback. Best results require the optional Accessibility helper enabled. Android/Honor restrictions can still prevent two-way capture."})
        var showRecordingInfo by remember { mutableStateOf(false) }
        SettingRow("Recording status","Tap to view recording setup and compatibility",card,fg,{showRecordingInfo=true})
        if(showRecordingInfo) AlertDialog(onDismissRequest={showRecordingInfo=false},title={Text("Recording status")},text={Text("The recorder tries VOICE_RECOGNITION first, with in-communication audio mode and speaker-assisted routing. Enable the optional Accessibility helper for the Cube-style Android compatibility path. Listen to a short test recording to confirm both voices on this device.")},confirmButton={TextButton(onClick={showRecordingInfo=false}){Text("OK")}})
        SettingRow("Recording library","Browse audio files saved on this device",card,fg,onRecordings)
        SettingRow("Language","English / বাংলা interface preference",card,fg,{showLanguage=true})
        SettingRow("Recording & privacy","Participant consent and recording indicator",card,fg,{infoTitle="Recording & privacy";infoMessage="Use call recording only where lawful and with required participant consent. Recording indicators and notifications remain visible whenever a supported recorder starts."})
        SettingRow("About Smart Dialer Pro","Version 1.9.7 • AMOLED call screen and recording helper",card,fg,{infoTitle="Smart Dialer Pro";infoMessage="Version 1.9.7. Full-screen AMOLED call UI, screen wake support and optional accessibility-assisted VOICE_RECOGNITION recording."})
        if(showSpamManager) SpamNumberManager(context,{showSpamManager=false})
        if(showAssisted) AssistedDialingDialog(context,{showAssisted=false})
        if(showGestureInfo) AlertDialog(onDismissRequest={showGestureInfo=false},title={Text("Incoming call gestures")},text={Text("On an incoming call, swipe right to answer or left to reject. The standard Answer and End buttons remain available as accessible alternatives.")},confirmButton={TextButton(onClick={showGestureInfo=false}){Text("OK")}})
        if(showDisplay) DisplayOptionsDialog(context,{showDisplay=false;onFeatureChanged()})
        if(showCallTheme) CallThemeDialog(context,{showCallTheme=false})
        if(showLanguage) LanguageDialog(context,{showLanguage=false;onFeatureChanged()})
        if(showSounds) AlertDialog(onDismissRequest={showSounds=false},title={Text("Sounds and vibration")},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                var tones by remember { mutableStateOf(context.getSharedPreferences("dialer_features",Context.MODE_PRIVATE).getBoolean("dialpad_tones",false)) }
                var haptics by remember { mutableStateOf(context.getSharedPreferences("dialer_features",Context.MODE_PRIVATE).getBoolean("haptics",true)) }
                Row(verticalAlignment=Alignment.CenterVertically){Text("Dialpad tones",modifier=Modifier.weight(1f));Switch(tones,{tones=it;context.getSharedPreferences("dialer_features",Context.MODE_PRIVATE).edit().putBoolean("dialpad_tones",it).apply()})}
                Row(verticalAlignment=Alignment.CenterVertically){Text("Haptic feedback",modifier=Modifier.weight(1f));Switch(haptics,{haptics=it;context.getSharedPreferences("dialer_features",Context.MODE_PRIVATE).edit().putBoolean("haptics",it).apply()})}
            }
        },confirmButton={TextButton(onClick={showSounds=false}){Text("Done")}})
        infoTitle?.let { title -> AlertDialog(onDismissRequest={infoTitle=null},title={Text(title)},text={Text(infoMessage)},confirmButton={TextButton(onClick={infoTitle=null}){Text("OK")}}) }
    }
}


@Composable private fun CallThemeDialog(context:Context,onDismiss:()->Unit) {
    val prefs=context.getSharedPreferences("dialer_features",Context.MODE_PRIVATE)
    var theme by remember { mutableStateOf(prefs.getString("call_theme","amoled") ?: "amoled") }
    AlertDialog(onDismissRequest=onDismiss,title={Text("In-call appearance")},text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().background(Color(0xFF24102F),RoundedCornerShape(14.dp)).clickable{theme="neon"}.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                RadioButton(selected=theme=="neon",onClick={theme="neon"})
                Column(Modifier.padding(start=8.dp)) { Text("Neon Liquid Glass",color=Color.White,fontWeight=FontWeight.SemiBold); Text("Purple / magenta glow with translucent controls",color=Color.White.copy(alpha=.72f),fontSize=12.sp) }
            }
            Row(Modifier.fillMaxWidth().background(Color.Black,RoundedCornerShape(14.dp)).clickable{theme="amoled"}.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                RadioButton(selected=theme=="amoled",onClick={theme="amoled"})
                Column(Modifier.padding(start=8.dp)) { Text("Pure AMOLED",color=Color.White,fontWeight=FontWeight.SemiBold); Text("Deep black background with graphite controls",color=Color.White.copy(alpha=.72f),fontSize=12.sp) }
            }
        }
    },confirmButton={TextButton(onClick={prefs.edit().putString("call_theme",theme).apply();onDismiss()}){Text("Save")}})
}

@Composable private fun CallingCardEditor(onDismiss:()->Unit,context:Context) {
    val prefs=context.getSharedPreferences("dialer_features",Context.MODE_PRIVATE)
    var name by remember { mutableStateOf(prefs.getString("card_name","") ?: "") }
    var phone by remember { mutableStateOf(prefs.getString("card_phone","") ?: "") }
    AlertDialog(onDismissRequest=onDismiss,title={Text("Calling card")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value=name,onValueChange={name=it},label={Text("Display name")},singleLine=true)
            OutlinedTextField(value=phone,onValueChange={phone=it},label={Text("Display phone / tagline")},singleLine=true)
            Text("This is an in-app profile card; carrier caller-ID branding is controlled by networks and recipient apps.",fontSize=12.sp)
        }
    },confirmButton={TextButton(onClick={prefs.edit().putString("card_name",name).putString("card_phone",phone).apply();onDismiss()}){Text("Save")}},dismissButton={TextButton(onClick=onDismiss){Text("Cancel")}})
}

@Composable private fun SpamNumberManager(context:Context,onDismiss:()->Unit) {
    val prefs=context.getSharedPreferences("dialer_features",Context.MODE_PRIVATE)
    var number by remember { mutableStateOf("") }
    var reported by remember { mutableStateOf(prefs.getStringSet("spam_numbers",emptySet())?.toList() ?: emptyList()) }
    AlertDialog(onDismissRequest=onDismiss,title={Text("Local spam list")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Numbers you add here are marked as locally reported spam in this dialer. This is not a network-wide caller-ID database.")
            OutlinedTextField(value=number,onValueChange={number=it},label={Text("Phone number")},singleLine=true)
            Button(onClick={val clean=number.filter{it.isDigit()};if(clean.isNotBlank()){reported=(reported+clean).distinct();prefs.edit().putStringSet("spam_numbers",reported.toSet()).apply();number=""}},enabled=number.any{it.isDigit()}){Text("Add to spam list")}
            reported.forEach { n -> Row(verticalAlignment=Alignment.CenterVertically){Text(n,modifier=Modifier.weight(1f));TextButton(onClick={reported=reported-n;prefs.edit().putStringSet("spam_numbers",reported.toSet()).apply()}){Text("Remove")}} }
        }
    },confirmButton={TextButton(onClick=onDismiss){Text("Done")}})
}

@Composable private fun AssistedDialingDialog(context:Context,onDismiss:()->Unit) {
    val prefs=context.getSharedPreferences("dialer_features",Context.MODE_PRIVATE)
    var code by remember { mutableStateOf(prefs.getString("country_code","+880") ?: "+880") }
    AlertDialog(onDismissRequest=onDismiss,title={Text("Assisted dialing")},text={
        Column {
            Text("Set your country calling code. Local numbers beginning with 0 will be converted before dialing.")
            OutlinedTextField(value=code,onValueChange={code=it.filter{ch->ch.isDigit()||ch=='+'}.take(5)},label={Text("Country code (e.g. +880)")},singleLine=true)
        }
    },confirmButton={TextButton(onClick={prefs.edit().putString("country_code",if(code.startsWith("+"))code else "+$code").apply();onDismiss()}){Text("Save")}},dismissButton={TextButton(onClick=onDismiss){Text("Cancel")}})
}

@Composable private fun DisplayOptionsDialog(context:Context,onDismiss:()->Unit) {
    val prefs=context.getSharedPreferences("dialer_features",Context.MODE_PRIVATE)
    var accent by remember { mutableStateOf(prefs.getString("accent","blue") ?: "blue") }
    AlertDialog(onDismissRequest=onDismiss,title={Text("Display options")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Accent color")
            listOf("blue","green","orange").forEach { value -> Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=accent==value,onClick={accent=value});Text(value.replaceFirstChar{it.uppercase()})} }
            Text("Choose a clean iOS-inspired blue, green or orange accent.")
        }
    },confirmButton={TextButton(onClick={prefs.edit().putString("accent",accent).apply();onDismiss()}){Text("Save")}})
}

@Composable private fun LanguageDialog(context:Context,onDismiss:()->Unit) {
    val prefs=context.getSharedPreferences("dialer_features",Context.MODE_PRIVATE)
    var language by remember { mutableStateOf(prefs.getString("language","en") ?: "en") }
    AlertDialog(onDismissRequest=onDismiss,title={Text("Language")},text={
        Column { Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=language=="en",onClick={language="en"});Text("English")};Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=language=="bn",onClick={language="bn"});Text("বাংলা")} }
        Text("The language preference is saved. Some system-provided screens remain in the Android device language.",fontSize=12.sp)
    },confirmButton={TextButton(onClick={prefs.edit().putString("language",language).apply();onDismiss()}){Text("Save")}})
}

@Composable private fun SettingRow(title:String,subtitle:String,card:Color,fg:Color,onClick:()->Unit){Row(Modifier.fillMaxWidth().padding(top=8.dp).background(card,RoundedCornerShape(16.dp)).clickable(onClick=onClick).padding(16.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(title,color=fg,fontWeight=FontWeight.Medium);Text(subtitle,color=fg.copy(alpha=.6f),fontSize=12.sp)};Icon(Icons.Default.ChevronRight,null,tint=fg)}}