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
import android.telecom.TelecomManager
import android.telecom.PhoneAccountHandle
import android.telephony.SubscriptionManager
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Bg = Color(0xFF050506)
private val Surface = Color(0xFF17181D)
private val Green = Color(0xFF00D66B)
private val Muted = Color(0xFF9A9BA5)
private enum class Tab { HOME, KEYPAD, RECENTS, CONTACTS, SETTINGS }
private data class Person(val name:String,val number:String,val starred:Boolean=false)
private data class Recent(val name:String,val number:String,val type:Int,val date:Long)
private data class SimChoice(val label:String,val carrier:String,val handle:PhoneAccountHandle?)

class MainActivity : ComponentActivity() {
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    private val roleResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    private fun requestPermissions() {
        val wanted = mutableListOf(Manifest.permission.READ_CONTACTS,Manifest.permission.READ_CALL_LOG,Manifest.permission.CALL_PHONE,Manifest.permission.READ_PHONE_STATE,Manifest.permission.READ_PHONE_NUMBERS,Manifest.permission.RECORD_AUDIO,Manifest.permission.ANSWER_PHONE_CALLS)
        if(Build.VERSION.SDK_INT>=33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing=wanted.distinct().filter { ContextCompat.checkSelfPermission(this,it)!=PackageManager.PERMISSION_GRANTED }
        if(missing.isNotEmpty()) permissions.launch(missing.toTypedArray())
    }
    private fun requestDialerRole() {
        if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.Q) {
            val rm=getSystemService(RoleManager::class.java)
            if(rm.isRoleAvailable(RoleManager.ROLE_DIALER) && !rm.isRoleHeld(RoleManager.ROLE_DIALER))
                roleResult.launch(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER))
        } else {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME,packageName),41)
        }
    }
    override fun onCreate(savedInstanceState:Bundle?) { super.onCreate(savedInstanceState); window.statusBarColor=android.graphics.Color.BLACK; window.navigationBarColor=android.graphics.Color.BLACK; setContent { MaterialTheme(colorScheme=darkColorScheme(background=Bg,surface=Surface,primary=Green)) { DialerRoot(::requestPermissions,::requestDialerRole) } } }
}

@Composable private fun DialerRoot(requestPermissions:()->Unit, requestRole:()->Unit) {
    val context=androidx.compose.ui.platform.LocalContext.current
    var tab by remember { mutableStateOf(Tab.HOME) }
    var number by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var people by remember { mutableStateOf(emptyList<Person>()) }
    var recents by remember { mutableStateOf(emptyList<Recent>()) }
    var selectedSim by remember { mutableIntStateOf(0) }
    var simMenu by remember { mutableStateOf(false) }
    var autoRecord by remember { mutableStateOf(context.getSharedPreferences("recording_preferences",Context.MODE_PRIVATE).getBoolean("auto_recording_enabled",true)) }
    var haptics by remember { mutableStateOf(true) }
    var recordings by remember { mutableStateOf(emptyList<File>()) }
    val telecom=context.getSystemService(TelecomManager::class.java)
    val phoneStateGranted=ContextCompat.checkSelfPermission(context,Manifest.permission.READ_PHONE_STATE)==PackageManager.PERMISSION_GRANTED
    val simChoices=remember(phoneStateGranted) {
        val accounts=runCatching { telecom.callCapablePhoneAccounts }.getOrDefault(emptyList())
        val subs=if(phoneStateGranted) runCatching { SubscriptionManager.from(context).activeSubscriptionInfoList.orEmpty().sortedBy { it.simSlotIndex } }.getOrDefault(emptyList()) else emptyList()
        if(subs.isNotEmpty()) subs.mapIndexed { i,s -> SimChoice("SIM ${s.simSlotIndex+1}",s.carrierName?.toString() ?: "Mobile network",accounts.firstOrNull { it.id==s.subscriptionId.toString() } ?: accounts.getOrNull(i)) }
        else accounts.mapIndexed { i,a -> SimChoice("SIM ${i+1}",runCatching { telecom.getPhoneAccount(a)?.label?.toString() }.getOrNull() ?: "Mobile network",a) }
    }
    fun refreshData() {
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED) runCatching {
            val list=mutableListOf<Person>()
            context.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,ContactsContract.CommonDataKinds.Phone.NUMBER,ContactsContract.CommonDataKinds.Phone.STARRED),null,null,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME+" COLLATE NOCASE")?.use { cur ->
                while(cur.moveToNext()) list.add(Person(cur.getString(0) ?: "Unknown",cur.getString(1) ?: "",cur.getInt(2)==1))
            }; people=list.distinctBy { it.number }
        }
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.READ_CALL_LOG)==PackageManager.PERMISSION_GRANTED) runCatching {
            val list=mutableListOf<Recent>()
            context.contentResolver.query(CallLog.Calls.CONTENT_URI,arrayOf(CallLog.Calls.CACHED_NAME,CallLog.Calls.NUMBER,CallLog.Calls.TYPE,CallLog.Calls.DATE),null,null,CallLog.Calls.DATE+" DESC")?.use { cur ->
                while(cur.moveToNext() && list.size<150) list.add(Recent(cur.getString(0) ?: cur.getString(1) ?: "Unknown",cur.getString(1) ?: "",cur.getInt(2),cur.getLong(3)))
            }; recents=list
        }
        recordings=runCatching { File(context.getExternalFilesDir(null),"Recordings").listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: emptyList() }.getOrDefault(emptyList())
    }
    LaunchedEffect(Unit) { requestPermissions(); refreshData() }
    LaunchedEffect(tab) { refreshData() }
    val activeCall=SmartCallState.currentCall
    if(activeCall!=null) {
        CallScreen(activeCall,autoRecord,recordings.size, { CallRecordingService.start(context,activeCall.details.handle?.schemeSpecificPart ?: "Call") }, { CallRecordingService.stop(context) })
        return
    }
    Column(Modifier.fillMaxSize().background(Bg)) {
        when(tab) {
            Tab.HOME -> {
                Row(Modifier.fillMaxWidth().padding(horizontal=16.dp, vertical=15.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(Green),contentAlignment=Alignment.Center){Icon(Icons.Default.Call,null,tint=Color.White)}
                    Text("Smart Dialer Pro",color=Color.White,fontSize=20.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f).padding(start=10.dp))
                    IconButton(onClick={tab=Tab.SETTINGS}) { Icon(Icons.Default.MoreVert,null,tint=Color.White) }
                }
                SearchBar(search,{search=it})
                Row(Modifier.fillMaxWidth().padding(horizontal=16.dp, vertical=8.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
                    listOf("★ Favorites","◷ Recents","♟ Contacts").forEachIndexed { i,s -> Text(s,color=if(i==0) Green else Color.White,fontSize=14.sp,modifier=Modifier.clickable { tab=if(i==0) Tab.HOME else if(i==1) Tab.RECENTS else Tab.CONTACTS }.padding(8.dp)) }
                }
                val filtered=people.filter { (search.isBlank() || it.name.contains(search,true) || it.number.contains(search)) && it.starred }
                val shown=if(filtered.isEmpty() && search.isBlank()) people.take(8) else filtered
                LazyColumn(Modifier.weight(1f)) { items(shown) { p -> PersonRow(p.name,p.number){ number=p.number; placeCall(context,p.number,simChoices.getOrNull(selectedSim)?.handle) } } }
                Box(Modifier.fillMaxWidth().padding(16.dp),contentAlignment=Alignment.CenterEnd) { RoundButton(Icons.Default.Dialpad,Green,58){tab=Tab.KEYPAD} }
            }
            Tab.KEYPAD -> {
                Row(Modifier.fillMaxWidth().padding(top=20.dp),horizontalArrangement=Arrangement.Center) {
                    Box {
                        OutlinedButton(onClick={simMenu=true},shape=RoundedCornerShape(28.dp),colors=ButtonDefaults.outlinedButtonColors(contentColor=Color.White)) { Icon(Icons.Default.SimCard,null,tint=Green); Text("  ${simChoices.getOrNull(selectedSim)?.label ?: "SIM 1"}  ⌄") }
                        DropdownMenu(expanded=simMenu,onDismissRequest={simMenu=false}) {
                            if(simChoices.isEmpty()) DropdownMenuItem(text={Text("No active SIM detected")},onClick={simMenu=false})
                            simChoices.forEachIndexed { i,s -> DropdownMenuItem(text={Column { Text(s.label); Text(s.carrier,fontSize=11.sp,color=Muted) }},onClick={selectedSim=i;simMenu=false}) }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal=30.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(number,color=Color.White,fontSize=27.sp,modifier=Modifier.weight(1f),maxLines=1)
                    if(number.isNotEmpty()) IconButton(onClick={number=number.dropLast(1)}) { Icon(Icons.Default.Backspace,null,tint=Color.White) }
                }
                val keys=listOf("1" to "","2" to "ABC","3" to "DEF","4" to "GHI","5" to "JKL","6" to "MNO","7" to "PQRS","8" to "TUV","9" to "WXYZ","*" to "","0" to "+","#" to "")
                Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal=32.dp),verticalArrangement=Arrangement.spacedBy(8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    keys.chunked(3).forEach { row -> Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        row.forEach { (key,letters) -> Column(Modifier.weight(1f).height(68.dp).clip(CircleShape).background(Color(0xFF202125)).clickable { number+=key }.padding(3.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                            Text(key,color=Color.White,fontSize=29.sp,fontWeight=FontWeight.Normal)
                            if(letters.isNotEmpty()) Text(letters,color=Color.White,fontSize=11.sp)
                        } }
                    } }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                        Spacer(Modifier.weight(1f))
                        Box(Modifier.width(150.dp).height(58.dp).clip(CircleShape).background(Green).clickable { if(number.isNotBlank()) placeCall(context,number,simChoices.getOrNull(selectedSim)?.handle) },contentAlignment=Alignment.Center) { Icon(Icons.Default.Call,null,tint=Color.White,modifier=Modifier.size(30.dp)) }
                        Box(Modifier.weight(1f),contentAlignment=Alignment.CenterEnd) { if(number.isNotEmpty()) IconButton(onClick={number=number.dropLast(1)}) { Icon(Icons.Default.Backspace,null,tint=Color.White) } }
                    }
                }
            }
            Tab.RECENTS -> { PageTitle("Recents"); LazyColumn { items(recents) { r -> PersonRow(r.name,r.number){number=r.number;placeCall(context,r.number,simChoices.getOrNull(selectedSim)?.handle)} } } }
            Tab.CONTACTS -> { PageTitle("Contacts"); SearchBar(search,{search=it}); LazyColumn { items(people.filter { it.name.contains(search,true)||it.number.contains(search) }) { p -> PersonRow(p.name,p.number){number=p.number;placeCall(context,p.number,simChoices.getOrNull(selectedSim)?.handle)} } } }
            Tab.SETTINGS -> {
                PageTitle("Settings")
                LazyColumn(Modifier.weight(1f)) {
                    item { SettingLine("Set as Default Phone App","Make Smart Dialer Pro your default dialer",Icons.Default.Call){requestRole()} }
                    item { SettingLine("Automatic Call Recording","Record calls automatically",Icons.Default.FiberManualRecord){autoRecord=!autoRecord;context.getSharedPreferences("recording_preferences",Context.MODE_PRIVATE).edit().putBoolean("auto_recording_enabled",autoRecord).apply()} ; Switch(autoRecord,{autoRecord=it;context.getSharedPreferences("recording_preferences",Context.MODE_PRIVATE).edit().putBoolean("auto_recording_enabled",it).apply()},modifier=Modifier.padding(horizontal=18.dp)) }
                    item { SettingLine("Recording Library","${recordings.size} recordings saved",Icons.Default.Folder){recordings=runCatching { File(context.getExternalFilesDir(null),"Recordings").listFiles()?.toList() ?: emptyList() }.getOrDefault(emptyList())} }
                    item { SettingLine("Appearance","Dark Theme (AMOLED)",Icons.Default.DarkMode){} }
                    item { SettingLine("Audio & Haptic Feedback","Enable sound and vibration",Icons.Default.Vibration){haptics=!haptics} ; Switch(haptics,{haptics=it},modifier=Modifier.padding(horizontal=18.dp)) }
                    item { SettingLine("Permissions","Contacts, calls, microphone and notifications",Icons.Default.Security){requestPermissions()} }
                    item { SettingLine("About","Version 2.0.0 • Smart Dialer Pro",Icons.Default.Info){} }
                    items(recordings) { f -> PersonRow(f.name,"Recording • ${SimpleDateFormat("dd MMM yyyy, hh:mm a",Locale.getDefault()).format(Date(f.lastModified()))}") { Toast.makeText(context,f.absolutePath,Toast.LENGTH_SHORT).show() } }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Color(0xFF101115)).padding(vertical=7.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
            listOf(Tab.HOME to Icons.Default.Home,Tab.KEYPAD to Icons.Default.Dialpad,Tab.RECENTS to Icons.Default.History,Tab.CONTACTS to Icons.Default.Person,Tab.SETTINGS to Icons.Default.Settings).forEach { (t,ic) ->
                Column(Modifier.weight(1f).clickable { tab=t }.padding(vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally) { Icon(ic,null,tint=if(tab==t) Green else Muted); Text(t.name.lowercase().replaceFirstChar { it.uppercase() },fontSize=10.sp,color=if(tab==t) Green else Muted) }
            }
        }
    }
}

private fun placeCall(context:Context,number:String,handle:PhoneAccountHandle?) {
    if(number.isBlank()) return
    val telecom=context.getSystemService(TelecomManager::class.java)
    try {
        val extras=android.os.Bundle()
        if(handle!=null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE,handle)
        telecom.placeCall(Uri.fromParts("tel",number,null),extras)
    } catch(e:Exception) {
        Toast.makeText(context,"Set Smart Dialer Pro as default phone app and grant Phone permission",Toast.LENGTH_LONG).show()
        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",number,null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

@Composable private fun SearchBar(value:String,onChange:(String)->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=6.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFF292A32)).padding(horizontal=14.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
        Icon(Icons.Default.Search,null,tint=Muted)
        BasicTextField(value,onChange,modifier=Modifier.weight(1f).padding(horizontal=10.dp),singleLine=true,textStyle=androidx.compose.ui.text.TextStyle(color=Color.White,fontSize=15.sp),decorationBox={inner-> if(value.isEmpty()) Text("Search contacts...",color=Muted);inner() })
        Icon(Icons.Default.Mic,null,tint=Color.White)
    }
}
@Composable private fun PersonRow(name:String,number:String,onCall:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=onCall).padding(horizontal=18.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
        val initials=name.firstOrNull()?.uppercase() ?: "?"
        Box(Modifier.size(42.dp).clip(CircleShape).background(listOf(Color(0xFF6335D8),Color(0xFFED573E),Color(0xFF2875E8))[name.hashCode().ushr(1)%3]),contentAlignment=Alignment.Center){Text(initials,color=Color.White,fontSize=19.sp)}
        Column(Modifier.weight(1f).padding(start=12.dp)) { Text(name,color=Color.White,fontSize=15.sp); Text("Mobile • $number",color=Muted,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis) }
        IconButton(onClick=onCall){Icon(Icons.Default.Call,null,tint=Color.White)}
    }
}
@Composable private fun RoundButton(icon:androidx.compose.ui.graphics.vector.ImageVector,color:Color,size:Int,onClick:()->Unit) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(color).clickable(onClick=onClick),contentAlignment=Alignment.Center){Icon(icon,null,tint=Color.White)}
}
@Composable private fun PageTitle(title:String) { Text(title,color=Color.White,fontSize=26.sp,fontWeight=FontWeight.Medium,modifier=Modifier.padding(20.dp)) }
@Composable private fun SettingLine(title:String,subtitle:String,icon:androidx.compose.ui.graphics.vector.ImageVector,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=onClick).padding(horizontal=16.dp,vertical=15.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF153E2C)),contentAlignment=Alignment.Center){Icon(icon,null,tint=Green)}
        Column(Modifier.weight(1f).padding(start=12.dp)) { Text(title,color=Color.White,fontSize=15.sp); Text(subtitle,color=Muted,fontSize=11.sp) }
        Icon(Icons.Default.ChevronRight,null,tint=Muted)
    }
    HorizontalDivider(color=Color(0xFF282930))
}
@Composable private fun CallScreen(call:android.telecom.Call,auto:Boolean,libraryCount:Int,onRecord:()->Unit,onStop:()->Unit) {
    var mute by remember { mutableStateOf(false) }
    var speaker by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(RecordingUiState.isRecording) }
    val context=androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(RecordingUiState.isRecording) { recording=RecordingUiState.isRecording }
    Column(Modifier.fillMaxSize().background(Color.Black).padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Spacer(Modifier.height(45.dp))
        Box(Modifier.size(88.dp).clip(CircleShape).background(Color(0xFF5434D7)),contentAlignment=Alignment.Center){Text((call.details.handle?.schemeSpecificPart?.firstOrNull()?.uppercase() ?: "A"),fontSize=40.sp,color=Color.White)}
        Spacer(Modifier.height(22.dp))
        Text(call.details.handle?.schemeSpecificPart ?: "Unknown caller",fontSize=25.sp,color=Color.White)
        Text(if(call.state==android.telecom.Call.STATE_ACTIVE) "Connected" else "Calling…",color=Muted)
        Spacer(Modifier.height(70.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
            CallControl(Icons.Default.MicOff,"Mute",mute){mute=!mute;SmartCallState.service?.setMuted(mute)}
            CallControl(Icons.Default.Dialpad,"Keypad",false){ }
            CallControl(Icons.Default.VolumeUp,"Speaker",speaker){speaker=!speaker;runCatching { SmartCallState.service?.setAudioRoute(if(speaker) android.telecom.CallAudioState.ROUTE_SPEAKER else android.telecom.CallAudioState.ROUTE_EARPIECE) }}
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(32.dp)) {
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                RoundButton(if(recording) Icons.Default.Stop else Icons.Default.FiberManualRecord,Color(0xFF292A32),62){if(recording) onStop() else onRecord()}
                Text(if(recording) "Stop Recording" else "Recording…",color=Color.White,fontSize=12.sp)
            }
            RoundButton(Icons.Default.CallEnd,Color(0xFFFF263F),68){call.disconnect()}
        }
        Text(if(recording) "Recording started" else "Recording saved to Library ($libraryCount)",color=Muted,fontSize=12.sp,modifier=Modifier.padding(top=18.dp))
    }
}
@Composable private fun CallControl(icon:androidx.compose.ui.graphics.vector.ImageVector,label:String,active:Boolean,onClick:()->Unit) {
    Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.clickable(onClick=onClick)) {
        Box(Modifier.size(62.dp).clip(CircleShape).background(if(active) Green else Color(0xFF25262C)),contentAlignment=Alignment.Center){Icon(icon,null,tint=Color.White)}
        Text(label,color=Color.White,fontSize=13.sp,modifier=Modifier.padding(top=6.dp))
    }
}
