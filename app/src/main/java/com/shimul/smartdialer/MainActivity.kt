package com.shimul.smartdialer

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.VideoProfile
import android.telecom.TelecomManager
import android.telecom.PhoneAccountHandle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val requested = mutableListOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) { requested.add(Manifest.permission.READ_MEDIA_AUDIO); requested.add(Manifest.permission.POST_NOTIFICATIONS) }
        else requested.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        permissionLauncher.launch(requested.toTypedArray())
        setContent { SmartDialerApp(onDefaultDialer = { requestDefaultDialer() }, onPermissions = { permissionLauncher.launch(requested.toTypedArray()) }) }
    }
    private fun requestDefaultDialer() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm.isRoleAvailable(RoleManager.ROLE_DIALER) && !rm.isRoleHeld(RoleManager.ROLE_DIALER))
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), 41)
            else Toast.makeText(this,"Smart Dialer Pro is already the default phone app",Toast.LENGTH_SHORT).show()
        } else {
            startActivity(Intent(Intent.ACTION_DIAL))
        }
    }
}

private enum class Page(val title: String) { Favorites("Favorites"), Recents("Recents"), Contacts("Contacts"), Recordings("Recordings"), Settings("Settings") }
private data class ContactItem(val id: Long, val name: String, val phone: String, val starred: Boolean)
private data class CallItem(val name: String, val number: String, val type: Int, val date: Long, val duration: Long)
private data class AudioItem(val name: String, val uri: Uri, val date: Long, val duration: Long)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartDialerApp(onDefaultDialer: () -> Unit, onPermissions: () -> Unit) {
    var page by remember { mutableStateOf(Page.Recents) }
    var number by remember { mutableStateOf("") }
    var dark by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    var showDialer by remember { mutableStateOf(false) }
    var pendingCall by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    val requestCall: (String) -> Unit = { if (it.isNotBlank()) pendingCall = it }
    val bg = if (dark) Color(0xFF080D18) else Color(0xFFF4F7FC)
    val card = if (dark) Color(0xFF141E30) else Color.White
    val fg = if (dark) Color(0xFFF4F7FF) else Color(0xFF172033)
    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary=Color(0xFF66D9FF), background=bg, surface=card) else lightColorScheme(primary=Color(0xFF087EBA))) {
        Scaffold(containerColor=bg, topBar={ TopAppBar(title={ Column { Text("Smart Dialer Pro", fontWeight=FontWeight.Bold); Text("Phone • Contacts • Call manager", fontSize=11.sp, color=fg.copy(alpha=.65f)) } }, colors=TopAppBarDefaults.topAppBarColors(containerColor=bg, titleContentColor=fg), actions={ IconButton(onClick={page=Page.Settings}) { Icon(Icons.Default.Settings, "Settings", tint=fg) } }) },
            bottomBar={ NavigationBar(containerColor=card) {
                listOf(Page.Favorites,Page.Recents,Page.Contacts,Page.Recordings).forEach { p ->
                    NavigationBarItem(selected=page==p,onClick={page=p;refresh++},icon={ Icon(when(p){Page.Favorites->Icons.Default.Star;Page.Recents->Icons.Default.History;Page.Contacts->Icons.Default.Contacts;else->Icons.Default.Mic},p.title) },label={Text(p.title)})
                }
            }},
            floatingActionButton={ FloatingActionButton(onClick={page=Page.Recents;showDialer=!showDialer},containerColor=Color(0xFF39BFEA),contentColor=Color(0xFF06111B)){Icon(if(showDialer) Icons.Default.Close else Icons.Default.Dialpad,if(showDialer) "Hide dial pad" else "Show dial pad")} }
        ) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).padding(horizontal=16.dp)) {
                ActiveCallPanel(fg,card)
                when(page) {
                    Page.Favorites -> ContactList(card,fg,true,refresh,{refresh++},requestCall)
                    Page.Recents -> {
                        Text("Recent calls",color=fg,fontSize=21.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=12.dp,bottom=6.dp))
                        RecentCalls(card,fg,refresh,{ number=it;showDialer=true },requestCall)
                        if(showDialer) {
                            HorizontalDivider(color=fg.copy(alpha=.12f),modifier=Modifier.padding(vertical=8.dp))
                            DialerPanel(number,{number=it},card,fg,requestCall)
                        }
                    }
                    Page.Contacts -> ContactList(card,fg,false,refresh,{refresh++},requestCall)
                    Page.Recordings -> RecordingLibrary(card,fg,onPermissions)
                    Page.Settings -> SettingsPanel(card,fg,dark,{dark=it},onDefaultDialer,onPermissions)
                }
            }
        }
        pendingCall?.let { numberToCall ->
            SimSelectionDialog(numberToCall, onDismiss={pendingCall=null}, onSelected={ handle ->
                pendingCall=null
                val permitted=ContextCompat.checkSelfPermission(ctx,Manifest.permission.CALL_PHONE)==PackageManager.PERMISSION_GRANTED
                val intent=Intent(if(permitted) Intent.ACTION_CALL else Intent.ACTION_DIAL,Uri.parse("tel:"+Uri.encode(numberToCall)))
                if(handle!=null) intent.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE,handle)
                runCatching { ctx.startActivity(intent) }.onFailure { Toast.makeText(ctx,"Unable to start call",Toast.LENGTH_LONG).show() }
                if(!permitted) Toast.makeText(ctx,"Call permission missing — opened dialer instead",Toast.LENGTH_SHORT).show()
            })
        }
    }
}

@Composable private fun SimSelectionDialog(number:String,onDismiss:()->Unit,onSelected:(PhoneAccountHandle?)->Unit) {
    val context=LocalContext.current
    val telecom=context.getSystemService(TelecomManager::class.java)
    val accounts=remember { runCatching { telecom.callCapablePhoneAccounts }.getOrDefault(emptyList()) }
    if(accounts.size>1) {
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

@Composable private fun ActiveCallPanel(fg:Color,card:Color) {
    val call=SmartCallState.currentCall
    val state=SmartCallState.state
    if(call!=null && state!=Call.STATE_DISCONNECTED) {
        val number=call.details.handle?.schemeSpecificPart ?: "Unknown caller"
        val label=when(state){Call.STATE_RINGING->"Incoming call";Call.STATE_ACTIVE->"Call in progress";Call.STATE_DIALING,Call.STATE_CONNECTING->"Calling";Call.STATE_HOLDING->"Call on hold";else->"Call"}
        Column(Modifier.fillMaxWidth().padding(top=8.dp).background(card,RoundedCornerShape(20.dp)).padding(14.dp)) {
            Text(label,color=fg,fontWeight=FontWeight.Bold,fontSize=17.sp)
            Text(number,color=fg.copy(alpha=.7f),modifier=Modifier.padding(top=3.dp))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(state==Call.STATE_RINGING) Button(onClick={runCatching{call.answer(VideoProfile.STATE_AUDIO_ONLY)}},modifier=Modifier.weight(1f)){Icon(Icons.Default.Call,null);Text("Answer")}
                if(state==Call.STATE_ACTIVE) OutlinedButton(onClick={runCatching{call.hold()}.getOrNull() ?: Unit},modifier=Modifier.weight(1f)){Text("Hold")}
                if(state==Call.STATE_HOLDING) OutlinedButton(onClick={runCatching{call.unhold()}.getOrNull() ?: Unit},modifier=Modifier.weight(1f)){Text("Resume")}
                Button(onClick={runCatching{call.disconnect()}.getOrNull() ?: Unit},colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFB3261E)),modifier=Modifier.weight(1f)){Icon(Icons.Default.CallEnd,null);Text("End")}
            }
        }
    }
}

@Composable private fun DialerPanel(number:String,onNumber:(String)->Unit,card:Color,fg:Color,onCall:(String)->Unit) {
    val ctx=LocalContext.current
    Text("Dial a number", color=fg, fontSize=20.sp, fontWeight=FontWeight.Bold, modifier=Modifier.padding(top=6.dp,bottom=8.dp))
    OutlinedTextField(value=number,onValueChange=onNumber,modifier=Modifier.fillMaxWidth(),singleLine=true,readOnly=true,label={Text("Phone number")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Phone),trailingIcon={IconButton(onClick={ if(number.isNotEmpty()) onNumber(number.dropLast(1)) }){Icon(Icons.Default.Backspace,"Delete")}})
    val keys=listOf("1","2","3","4","5","6","7","8","9","*","0","#")
    for (row in keys.chunked(3)) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
        row.forEach { key -> Box(Modifier.padding(3.dp).size(58.dp).background(card,CircleShape).clickable { onNumber(number+key) },contentAlignment=Alignment.Center){Text(key,color=fg,fontSize=23.sp,fontWeight=FontWeight.Medium)} }
    }
    Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.Center) {
        Button(onClick={ if(number.isNotBlank()) onCall(number) else Toast.makeText(ctx,"Enter a phone number first",Toast.LENGTH_SHORT).show() },shape=RoundedCornerShape(22.dp)) { Icon(Icons.Default.Call,null); Spacer(Modifier.width(8.dp)); Text("Call") }
        Spacer(Modifier.width(12.dp))
        OutlinedButton(onClick={onNumber("")}) { Icon(Icons.Default.Clear,null); Text("Clear") }
    }
}

@Composable private fun ContactList(card:Color,fg:Color,favoritesOnly:Boolean,refresh:Int,onRefresh:()->Unit,onCall:(String)->Unit) {
    val ctx=LocalContext.current
    var query by remember { mutableStateOf("") }
    val allowed=ContextCompat.checkSelfPermission(ctx,Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED
    val contacts= remember(refresh,allowed,favoritesOnly) { if(allowed) loadContacts(ctx).filter{!favoritesOnly || it.starred} else emptyList() }
    Column {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical=8.dp)) { Text(if(favoritesOnly) "Favorites" else "Google Contacts",fontSize=22.sp,fontWeight=FontWeight.Bold,color=fg); Text("Synced contacts from your Google account appear here",fontSize=10.sp,color=fg.copy(alpha=.6f)) }
            IconButton(onClick={runCatching{ctx.startActivity(Intent(android.provider.Settings.ACTION_SYNC_SETTINGS))}.onFailure{Toast.makeText(ctx,"Open Android Settings > Accounts > Google > Contacts sync",Toast.LENGTH_LONG).show()}}){Icon(Icons.Default.Sync,"Google sync",tint=fg)}
            IconButton(onClick={runCatching{ctx.startActivity(Intent(Intent.ACTION_INSERT,ContactsContract.Contacts.CONTENT_URI).setType(ContactsContract.Contacts.CONTENT_TYPE))}.onFailure{Toast.makeText(ctx,"Contacts app unavailable",Toast.LENGTH_SHORT).show()}}){Icon(Icons.Default.PersonAdd,"Add contact",tint=fg)}
        }
        OutlinedTextField(value=query,onValueChange={query=it},modifier=Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("Search name or number")},leadingIcon={Icon(Icons.Default.Search,null)})
        if(!allowed) Button(onClick={onRefresh}){Text("Grant contacts permission")}
        else LazyColumn(verticalArrangement=Arrangement.spacedBy(7.dp)) {
            items(contacts.filter{it.name.contains(query,true)||it.phone.contains(query)}) { c ->
                Row(Modifier.fillMaxWidth().background(card,RoundedCornerShape(15.dp)).clickable { runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI,c.id.toString())))} }.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).background(Color(0xFF174A67),CircleShape),contentAlignment=Alignment.Center){Text(c.name.take(1).uppercase(),color=Color.White)}
                    Column(Modifier.padding(start=12.dp).weight(1f)){Text(c.name,color=fg,fontWeight=FontWeight.SemiBold);Text(c.phone,color=fg.copy(alpha=.65f),fontSize=12.sp)}
                    if(c.starred) Icon(Icons.Default.Star,null,tint=Color(0xFFFFC857))
                    IconButton(onClick={onCall(c.phone)}){Icon(Icons.Default.Call,"Call",tint=Color(0xFF55C8EF))}
                }
            }
        }
    }
}
private fun loadContacts(ctx:Context):List<ContactItem> {
    val out=mutableListOf<ContactItem>()
    runCatching { ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,ContactsContract.CommonDataKinds.Phone.NUMBER,ContactsContract.CommonDataKinds.Phone.STARRED),null,null,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME+" ASC")?.use { c ->
        val id=c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID);val ni=c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);val pi=c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER);val si=c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.STARRED)
        while(c.moveToNext() && out.size<1500) out.add(ContactItem(c.getLong(id),c.getString(ni)?:"Unknown",c.getString(pi)?:"",c.getInt(si)==1))
    } }
    return out.distinctBy{it.phone}
}

@Composable private fun RecentCalls(card:Color,fg:Color,refresh:Int,onNumber:(String)->Unit,onCall:(String)->Unit) {
    val ctx=LocalContext.current
    val allowed=ContextCompat.checkSelfPermission(ctx,Manifest.permission.READ_CALL_LOG)==PackageManager.PERMISSION_GRANTED
    val calls= remember(refresh,allowed) { if(allowed) loadCalls(ctx) else emptyList() }
    if(!allowed) Text("Allow call-log access to see recent calls.",color=fg.copy(alpha=.7f))
    else if(calls.isEmpty()) Text("No recent calls found.",color=fg.copy(alpha=.65f),modifier=Modifier.padding(vertical=12.dp))
    else LazyColumn(modifier=Modifier.heightIn(max=190.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        items(calls) { c ->
            Row(Modifier.fillMaxWidth().background(card,RoundedCornerShape(13.dp)).clickable{onNumber(c.number)}.padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                Icon(when(c.type){CallLog.Calls.INCOMING_TYPE->Icons.Default.CallReceived;CallLog.Calls.MISSED_TYPE->Icons.Default.CallMissed;else->Icons.Default.CallMade},null,tint=if(c.type==CallLog.Calls.MISSED_TYPE) Color(0xFFFF7777) else Color(0xFF55C8EF))
                Column(Modifier.weight(1f).padding(start=10.dp)){Text(c.name,color=fg,fontWeight=FontWeight.Medium);Text(c.number+" • "+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(c.date)),fontSize=11.sp,color=fg.copy(alpha=.65f))}
                IconButton(onClick={onCall(c.number)}){Icon(Icons.Default.Call,"Call back",tint=Color(0xFF55C8EF))}
            }
        }
    }
}
private fun loadCalls(ctx:Context):List<CallItem> {
    val out=mutableListOf<CallItem>()
    runCatching { ctx.contentResolver.query(CallLog.Calls.CONTENT_URI,arrayOf(CallLog.Calls.CACHED_NAME,CallLog.Calls.NUMBER,CallLog.Calls.TYPE,CallLog.Calls.DATE,CallLog.Calls.DURATION),null,null,CallLog.Calls.DATE+" DESC")?.use { c ->
        val n=c.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME);val p=c.getColumnIndexOrThrow(CallLog.Calls.NUMBER);val t=c.getColumnIndexOrThrow(CallLog.Calls.TYPE);val d=c.getColumnIndexOrThrow(CallLog.Calls.DATE);val du=c.getColumnIndexOrThrow(CallLog.Calls.DURATION)
        while(c.moveToNext() && out.size<100) out.add(CallItem(c.getString(n)?:c.getString(p)?:"Unknown",c.getString(p)?:"",c.getInt(t),c.getLong(d),c.getLong(du)))
    } }
    return out
}

@Composable private fun RecordingLibrary(card:Color,fg:Color,onPermissions:()->Unit) {
    val ctx=LocalContext.current
    val allowed=if(Build.VERSION.SDK_INT>=33) ContextCompat.checkSelfPermission(ctx,Manifest.permission.READ_MEDIA_AUDIO)==PackageManager.PERMISSION_GRANTED else ContextCompat.checkSelfPermission(ctx,Manifest.permission.READ_EXTERNAL_STORAGE)==PackageManager.PERMISSION_GRANTED
    val audio= remember(allowed) { if(allowed) loadAudioFiles(ctx) else emptyList() }
    Column(Modifier.fillMaxWidth().padding(top=14.dp)) {
        Text("Recording library",fontSize=23.sp,fontWeight=FontWeight.Bold,color=fg)
        Text("Browse audio files stored on this device. Files are not labelled as call recordings unless their source confirms that.",color=fg.copy(alpha=.7f),modifier=Modifier.padding(top=8.dp))
        if(!allowed) Button(onClick={onPermissions()},modifier=Modifier.padding(top=10.dp)){Text("Grant audio access")}
        else if(audio.isEmpty()) Text("No audio files found on this device.",color=fg.copy(alpha=.65f),modifier=Modifier.padding(top=12.dp))
        else LazyColumn(modifier=Modifier.heightIn(max=250.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            items(audio) { item ->
                Row(Modifier.fillMaxWidth().background(card,RoundedCornerShape(14.dp)).clickable { runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(item.uri,"audio/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))} }.padding(13.dp),verticalAlignment=Alignment.CenterVertically) {
                    Icon(Icons.Default.AudioFile,null,tint=Color(0xFF55C8EF))
                    Column(Modifier.weight(1f).padding(start=10.dp)){Text(item.name,color=fg,fontWeight=FontWeight.Medium);Text(DateFormat.getDateInstance().format(Date(item.date*1000)),color=fg.copy(alpha=.65f),fontSize=11.sp)}
                    Icon(Icons.Default.PlayArrow,null,tint=fg)
                }
            }
        }
        Text("Call audio capture compatibility",fontWeight=FontWeight.Bold,color=fg,modifier=Modifier.padding(top=16.dp))
        listOf("SIM / cellular calls","WhatsApp calls","IMO calls","Messenger calls","Telegram calls").forEach { label ->
            Row(Modifier.fillMaxWidth().padding(top=7.dp).background(card,RoundedCornerShape(14.dp)).clickable { Toast.makeText(ctx,"$label: test with a real call to verify supported audio channels",Toast.LENGTH_LONG).show() }.padding(13.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)){Text(label,color=fg,fontWeight=FontWeight.Medium);Text("Requires device-specific verification",color=fg.copy(alpha=.65f),fontSize=11.sp)}
                Icon(Icons.Default.Info,null,tint=Color(0xFF55C8EF))
            }
        }
        Text("Shizuku does not override Android's protected call-audio routing. This version does not silently record calls; unsupported audio paths are clearly identified instead of generating empty recordings.",fontSize=12.sp,color=fg.copy(alpha=.7f),modifier=Modifier.padding(top=12.dp))
    }
}
private fun loadAudioFiles(ctx:Context):List<AudioItem> {
    val out=mutableListOf<AudioItem>()
    runCatching { ctx.contentResolver.query(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,arrayOf(android.provider.MediaStore.Audio.Media._ID,android.provider.MediaStore.Audio.Media.DISPLAY_NAME,android.provider.MediaStore.Audio.Media.DATE_ADDED,android.provider.MediaStore.Audio.Media.DURATION),null,null,android.provider.MediaStore.Audio.Media.DATE_ADDED+" DESC")?.use { cur ->
        val id=cur.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media._ID);val name=cur.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media.DISPLAY_NAME);val date=cur.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media.DATE_ADDED);val duration=cur.getColumnIndexOrThrow(android.provider.MediaStore.Audio.Media.DURATION)
        while(cur.moveToNext() && out.size<300) { val fileId=cur.getLong(id);out.add(AudioItem(cur.getString(name)?: "Audio file",Uri.withAppendedPath(android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,fileId.toString()),cur.getLong(date),cur.getLong(duration))) }
    } }
    return out
}

@Composable private fun SettingsPanel(card:Color,fg:Color,dark:Boolean,onDark:(Boolean)->Unit,onDefault:()->Unit,onPermissions:()->Unit) {
    val context = LocalContext.current
    val shizuku= remember { runCatching { Shizuku.pingBinder() }.getOrDefault(false) }
    Text("Settings",fontSize=24.sp,fontWeight=FontWeight.Bold,color=fg,modifier=Modifier.padding(vertical=16.dp))
    Row(Modifier.fillMaxWidth().background(card,RoundedCornerShape(16.dp)).padding(16.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Dark / AMOLED theme",color=fg);Text("High contrast dark interface",color=fg.copy(alpha=.6f),fontSize=12.sp)};Switch(dark,onDark)}
    SettingRow("Default phone app","Set Smart Dialer Pro as the system dialer",card,fg,{onDefault();Toast.makeText(context,"Choose Smart Dialer Pro in the system dialog",Toast.LENGTH_SHORT).show()})
    SettingRow("Permissions","Review contacts, call log, microphone and notification permissions",card,fg,onPermissions)
    SettingRow("Enable VoIP auto recording","Allow Smart Dialer Pro in Android Accessibility settings",card,fg,{ runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } })
    var showRecordingInfo by remember { mutableStateOf(false) }
    SettingRow("Recording status","Tap to view recording engine status and setup",card,fg,{showRecordingInfo=true})
    if(showRecordingInfo) AlertDialog(onDismissRequest={showRecordingInfo=false},title={Text("Recording status")},text={Text("SIM calls: automatic recording is attempted when the call becomes active. VoIP: enable the Accessibility monitor. Whether both sides are captured depends on the Honor 400 audio route. Check the Recording Library after a test call.")},confirmButton={TextButton(onClick={showRecordingInfo=false}){Text("OK")}})
    SettingRow("Shizuku service",if(shizuku) "Service connected" else "Not connected — start Shizuku first",card,fg,{if(shizuku){runCatching { if(Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED) Shizuku.requestPermission(1001) }.onSuccess{Toast.makeText(context,"Shizuku permission request sent",Toast.LENGTH_SHORT).show()}}else Toast.makeText(context,"Start Shizuku first, then tap here",Toast.LENGTH_LONG).show()})
    SettingRow("Language","English interface",card,fg,{Toast.makeText(context,"Bangla language support is not available in this build yet",Toast.LENGTH_SHORT).show()})
    SettingRow("Recording & privacy","Device compatibility and consent information",card,fg,{Toast.makeText(context,"Recording should be used with the other participant's consent",Toast.LENGTH_LONG).show()})
    SettingRow("About Smart Dialer Pro","Version 1.2.1 • Built for Android",card,fg,{Toast.makeText(context,"Smart Dialer Pro 1.2.1",Toast.LENGTH_SHORT).show()})
}
@Composable private fun SettingRow(title:String,subtitle:String,card:Color,fg:Color,onClick:()->Unit){Row(Modifier.fillMaxWidth().padding(top=8.dp).background(card,RoundedCornerShape(16.dp)).clickable(onClick=onClick).padding(16.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(title,color=fg,fontWeight=FontWeight.Medium);Text(subtitle,color=fg.copy(alpha=.6f),fontSize=12.sp)};Icon(Icons.Default.ChevronRight,null,tint=fg)}}
