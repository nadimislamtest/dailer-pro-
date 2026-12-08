package com.shimul.smartdialer

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissions.launch(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG, Manifest.permission.CALL_PHONE))
        setContent { SmartDialerApp(onDefaultDialer = { requestDefaultDialer() }) }
    }
    private fun requestDefaultDialer() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm.isRoleAvailable(RoleManager.ROLE_DIALER) && !rm.isRoleHeld(RoleManager.ROLE_DIALER))
                startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), 41)
        }
    }
}

private enum class Page(val title: String) { Favorites("Favorites"), Recents("Recents"), Contacts("Contacts"), Recordings("Recordings"), Settings("Settings") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartDialerApp(onDefaultDialer: () -> Unit) {
    var page by remember { mutableStateOf(Page.Recents) }
    var number by remember { mutableStateOf("") }
    var dark by remember { mutableStateOf(true) }
    val bg = if (dark) Color(0xFF080D18) else Color(0xFFF4F7FC)
    val card = if (dark) Color(0xFF141E30) else Color.White
    val fg = if (dark) Color(0xFFF4F7FF) else Color(0xFF172033)
    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary=Color(0xFF66D9FF), background=bg, surface=card) else lightColorScheme(primary=Color(0xFF087EBA))) {
        Scaffold(containerColor=bg, topBar={ TopAppBar(title={ Column { Text("Smart Dialer Pro", fontWeight=FontWeight.Bold); Text("Phone • Contacts • Recorder", fontSize=11.sp, color=fg.copy(alpha=.65f)) } }, colors=TopAppBarDefaults.topAppBarColors(containerColor=bg, titleContentColor=fg), actions={ IconButton(onClick={page=Page.Settings}) { Icon(Icons.Default.Settings, "Settings", tint=fg) } }) },
            bottomBar={ NavigationBar(containerColor=card) {
                listOf(Page.Favorites,Page.Recents,Page.Contacts,Page.Recordings).forEach { p ->
                    NavigationBarItem(selected=page==p,onClick={page=p},icon={ Icon(when(p){Page.Favorites->Icons.Default.Star;Page.Recents->Icons.Default.History;Page.Contacts->Icons.Default.Contacts;else->Icons.Default.Mic},p.title) },label={Text(p.title)})
                }
            }},
            floatingActionButton={ FloatingActionButton(onClick={page=Page.Recents},containerColor=Color(0xFF39BFEA),contentColor=Color(0xFF06111B)){Icon(Icons.Default.Dialpad,"Dial pad")} }
        ) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).padding(horizontal=16.dp)) {
                when(page) {
                    Page.Favorites -> EmptyPanel("Your favorite contacts","Add people to Favorites from Contacts.",card,fg)
                    Page.Recents -> DialerPanel(number,{number=it},card,fg)
                    Page.Contacts -> ContactsPanel(card,fg)
                    Page.Recordings -> RecordingPanel(card,fg)
                    Page.Settings -> SettingsPanel(card,fg,dark,{dark=it},onDefaultDialer)
                }
            }
        }
    }
}

@Composable private fun DialerPanel(number:String,onNumber:(String)->Unit,card:Color,fg:Color) {
    var query by remember { mutableStateOf("") }
    Text("Dial a number", color=fg, fontSize=22.sp, fontWeight=FontWeight.Bold, modifier=Modifier.padding(top=18.dp,bottom=12.dp))
    OutlinedTextField(value=number,onValueChange=onNumber,modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("Phone number")},trailingIcon={IconButton(onClick={ if(number.isNotEmpty()) onNumber(number.dropLast(1)) }){Icon(Icons.Default.Backspace,"Delete")}})
    val ctx= LocalContext.current
    val keys=listOf("1","2","3","4","5","6","7","8","9","*","0","#")
    Spacer(Modifier.height(14.dp))
    for (row in keys.chunked(3)) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
        row.forEach { key -> Box(Modifier.padding(5.dp).size(76.dp).background(card,CircleShape).clickable { onNumber(number+key) },contentAlignment=Alignment.Center){Text(key,color=fg,fontSize=25.sp,fontWeight=FontWeight.Medium)} }
    }
    Spacer(Modifier.height(12.dp))
    Button(onClick={ if(number.isNotBlank()) ctx.startActivity(Intent(Intent.ACTION_DIAL,Uri.parse("tel:"+Uri.encode(number)))) },modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)) { Icon(Icons.Default.Call,null); Spacer(Modifier.width(8.dp)); Text("Open phone call") }
    Text("Calls are handed to Android's system dialer unless Smart Dialer Pro is selected as the default phone app.",color=fg.copy(alpha=.65f),fontSize=12.sp,modifier=Modifier.padding(top=10.dp))
}

@Composable private fun ContactsPanel(card:Color,fg:Color) {
    val ctx= LocalContext.current
    var contacts by remember { mutableStateOf(listOf<Pair<String,String>>()) }
    val allowed=ContextCompat.checkSelfPermission(ctx,Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED
    LaunchedEffect(allowed) { if(allowed) contacts=loadContacts(ctx) }
    Text("Contacts",fontSize=23.sp,fontWeight=FontWeight.Bold,color=fg,modifier=Modifier.padding(vertical=16.dp))
    if(!allowed) Text("Allow Contacts permission to view your device and Google-synced contacts.",color=fg)
    else LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        items(contacts) { (name,phone) -> Row(Modifier.fillMaxWidth().background(card,RoundedCornerShape(16.dp)).clickable { ctx.startActivity(Intent(Intent.ACTION_DIAL,Uri.parse("tel:"+Uri.encode(phone)))) }.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).background(Color(0xFF174A67),CircleShape),contentAlignment=Alignment.Center){Text(name.take(1).uppercase(),color=Color.White)}
            Column(Modifier.padding(start=12.dp).weight(1f)){Text(name,color=fg,fontWeight=FontWeight.SemiBold);Text(phone,color=fg.copy(alpha=.65f),fontSize=12.sp)}
            Icon(Icons.Default.Call,null,tint=Color(0xFF55C8EF))
        } }
    }
}
private fun loadContacts(ctx:Context):List<Pair<String,String>> {
    val out=mutableListOf<Pair<String,String>>()
    runCatching { ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,ContactsContract.CommonDataKinds.Phone.NUMBER),null,null,ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME+" ASC")?.use { c ->
        val ni=c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME); val pi=c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
        while(c.moveToNext() && out.size<500) out.add((c.getString(ni)?: "Unknown") to (c.getString(pi)?: ""))
    } }
    return out.distinctBy { it.second }
}
@Composable private fun RecordingPanel(card:Color,fg:Color) {
    Column(Modifier.fillMaxWidth().padding(top=20.dp)) {
        Icon(Icons.Default.Mic,contentDescription=null,modifier=Modifier.size(42.dp),tint=Color(0xFF54C9F2))
        Text("Recording compatibility",fontSize=23.sp,fontWeight=FontWeight.Bold,color=fg,modifier=Modifier.padding(top=12.dp))
        Text("Android limits access to cellular-call and third-party VoIP audio. Shizuku does not automatically remove these restrictions.",color=fg,modifier=Modifier.padding(top=8.dp))
        listOf("SIM calls","WhatsApp","IMO","Messenger","Telegram","Other VoIP apps").forEach { app ->
            Row(Modifier.fillMaxWidth().padding(top=8.dp).background(card,RoundedCornerShape(14.dp)).padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)){Text(app,color=fg,fontWeight=FontWeight.Medium);Text("Device compatibility not verified",fontSize=11.sp,color=fg.copy(alpha=.65f))}
                AssistChip(onClick={},label={Text("Check device")})
            }
        }
        Text("No recording is claimed until real audio capture is implemented and tested on the device. Use only with appropriate consent.",fontSize=12.sp,color=fg.copy(alpha=.65f),modifier=Modifier.padding(top=12.dp))
    }
}
@Composable private fun SettingsPanel(card:Color,fg:Color,dark:Boolean,onDark:(Boolean)->Unit,onDefault:()->Unit) {
    val ctx=LocalContext.current
    val shizuku= remember { runCatching { Shizuku.pingBinder() }.getOrDefault(false) }
    Text("Settings",fontSize=24.sp,fontWeight=FontWeight.Bold,color=fg,modifier=Modifier.padding(vertical=16.dp))
    Row(Modifier.fillMaxWidth().background(card,RoundedCornerShape(16.dp)).padding(16.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Dark / AMOLED theme",color=fg);Text("High contrast dark interface",color=fg.copy(alpha=.6f),fontSize=12.sp)};Switch(dark,onDark)}
    SettingRow("Default phone app","Request Android dialer role",card,fg,onDefault)
    SettingRow("Shizuku service",if(shizuku) "Service connected" else "Not connected",card,fg,{})
    SettingRow("Contacts access","Uses Android Contacts Provider",card,fg,{ctx.startActivity(Intent("android.settings.APPLICATION_DETAILS_SETTINGS",Uri.parse("package:"+ctx.packageName)))})
    SettingRow("Recording privacy","Recording compatibility is device-dependent",card,fg,{})
}
@Composable private fun SettingRow(title:String,subtitle:String,card:Color,fg:Color,onClick:()->Unit){Row(Modifier.fillMaxWidth().padding(top=8.dp).background(card,RoundedCornerShape(16.dp)).clickable(onClick=onClick).padding(16.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(title,color=fg,fontWeight=FontWeight.Medium);Text(subtitle,color=fg.copy(alpha=.6f),fontSize=12.sp)};Icon(Icons.Default.ChevronRight,null,tint=fg)}}
@Composable private fun EmptyPanel(title:String,subtitle:String,card:Color,fg:Color){Column(Modifier.fillMaxWidth().padding(top=40.dp).background(card,RoundedCornerShape(20.dp)).padding(20.dp)){Text(title,color=fg,fontSize=20.sp,fontWeight=FontWeight.Bold);Text(subtitle,color=fg.copy(alpha=.7f),modifier=Modifier.padding(top=6.dp))}}
