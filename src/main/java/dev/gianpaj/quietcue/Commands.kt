package dev.gianpaj.quietcue

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*

@Composable fun Commands(s:Session){
    val ctx=LocalContext.current
    val pm=ctx.packageManager
    var mode by remember{mutableIntStateOf(0)}
    var optIn by remember{mutableStateOf(false)}
    var picker by remember{mutableStateOf(false)}
    var selected by remember{mutableStateOf<Pair<String,String>?>(null)}
    var preview by remember{mutableStateOf("")}
    val p=s.decision
    if(!s.active)Choices(listOf("Manual","Hands-free","Passive"),mode){mode=it;preview="";s.decision=null;optIn=false}
    val ready = if (mode == 0) s.trained else s.handsFreeTrained
    if (!ready) Hint(if (mode == 0) "Train two commands with at least two usable examples each."
                     else "Hands-free needs two detected movements for each of two commands.")
    if(mode>0)Hint(if(mode==1)"Experimental detection. Actions stay simulated." else "Move naturally for five minutes without commands. All detections count as false activations.")
    if(s.active){
        Text(if(s.status==STREAM)activity(s.points) else "Waiting",fontSize=22.sp)
        Hint("${s.elapsed/60} min ${s.elapsed%60} s   ·   Motion only")
    }
    if(p!=null){
        val intention=when(p.label){
            "Open app"->"Open "+(selected?.first?:"a chosen app")
            "Send"->"Preview a test message"
            "Cancel"->"Dismiss the preview"
            "Yes"->"Confirm the test"
            "No"->"Reject the test"
            else->"No action"
        }
        CardBox{
            Hint(if(optIn && s.role=="Manual")"Manual confirmation" else "Simulation")
            Title(p.label)
            Text("Similarity ${p.score.f(2)}   ·   ${p.ms} ms",color=mint)
            Hint("Closest: ${p.nearest.ifEmpty{"None"}}   ·   Next: ${p.alt.ifEmpty{"None"}}")
            Text(intention)
            if(p.label!=UNKNOWN && s.role=="Manual"){
                Action(if(optIn && p.label in listOf("Open app","Send"))intention else "Test action",
                    p.label!="Open app" || !optIn || selected!=null){
                    when(p.label){
                        "Open app"->if(optIn){
                            val target=selected?.second?.let{pm.getLaunchIntentForPackage(it)}
                            if(target!=null)ctx.startActivity(target) else preview="App unavailable"
                        }else preview="Simulated launch"
                        "Send"->if(optIn)ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply{
                            type="text/plain"
                            putExtra(Intent.EXTRA_TEXT,"QuietCue test message")
                        },"Preview test message")) else preview="QuietCue test message"
                        "Yes"->preview="Test confirmed"
                        "Cancel"->preview=""
                        "No"->preview="Test rejected"
                    }
                }
            }
        }
    }
    if(preview.isNotBlank())Hint(preview)
    val restricted = s.status == "Sensor access restricted"
    if (!s.active && restricted) Hint("Start a session to connect through Shizuku.")
    Action(if(s.active)"Stop" else if(mode==0)"Start countdown" else "Start monitoring",
        enabled = s.active || (ready && !s.opening)){
        if(s.active)s.stop()
        else if(mode==0)s.start("Manual",listOf("Manual"))
        else s.start(if(mode==1)"Hands-free" else "Passive")
    }
    if(mode==0){
        Row(fill,verticalAlignment=Alignment.CenterVertically){
            Text("Allow manual actions",Modifier.weight(1f))
            Switch(optIn,{optIn=it})
        }
        Hint("Simulation is the default. Opening an app or sharing always requires a tap.")
        TextButton({picker=true}){Text(selected?.first?:"Choose app")}
    }
    if(picker){
        val apps=remember{
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
                .filter{it.activityInfo.packageName!=ctx.packageName}
                .map{it.loadLabel(pm).toString() to it.activityInfo.packageName}.distinct().sortedBy{it.first}
        }
        AlertDialog(onDismissRequest={picker=false},title={Text("Choose app")},text={
            Column(Modifier.verticalScroll(rememberScrollState())){
                apps.forEach{item->TextButton({selected=item;picker=false}){Text(item.first)}}
            }
        },confirmButton={TextButton({picker=false}){Text("Close")}})
    }
}
