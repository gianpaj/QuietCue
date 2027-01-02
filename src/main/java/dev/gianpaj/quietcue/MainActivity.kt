package dev.gianpaj.quietcue

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import kotlin.math.*

val navy=Color(0xff080e19)
val panel=Color(0xff111c2c)
val mint=Color(0xff76ecc7)
val muted=Color(0xffa0b1c9)
val white=Color(0xfff0f5ff)
val colors=listOf(Color(0xff89acff),Color(0xffffb887),mint)
val fill=Modifier.fillMaxWidth()
fun Double.f(n:Int=1)=java.lang.String.format(java.util.Locale.US,"%.${n}f",this)

class MainActivity:ComponentActivity(){
    private lateinit var s:Session
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        s=Session(this,lifecycleScope)
        setContent{
            MaterialTheme(colorScheme=darkColorScheme(primary=mint,onPrimary=navy,background=navy,surface=panel,onSurface=white,onBackground=white,secondaryContainer=Color(0xff183c3d),onSecondaryContainer=mint)){
                val awake = s.active || s.dictation.session.isNotEmpty()
                LaunchedEffect(awake){
                    if(awake)window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                App(s)
            }
        }
    }
    private var polling:Job?=null
    override fun onStart(){
        super.onStart()
        polling=lifecycleScope.launch{
            var i=0
            while(isActive){s.tick(i++%10==0);delay(if(s.active)50 else 120)}
        }
    }
    override fun onStop(){polling?.cancel();s.background();super.onStop()}
    override fun onDestroy(){s.close();super.onDestroy()}
}

@Composable fun CardBox(content:@Composable ColumnScope.()->Unit){
    Column(fill.background(panel,RoundedCornerShape(24.dp)).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
}
@Composable fun Hint(t:String)=Text(t,color=muted,fontSize=14.sp,lineHeight=20.sp)
@Composable fun Title(t:String)=Text(t,fontSize=29.sp,fontWeight=FontWeight.SemiBold,letterSpacing=(-.8).sp)
@Composable fun Action(label:String,enabled:Boolean=true,click:()->Unit){
    Button(click,fill.height(56.dp),enabled=enabled){Text(label,fontSize=16.sp)}
}
@Composable fun Choices(items:List<String>,selected:Int,choose:(Int)->Unit){
    Row(fill.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        items.forEachIndexed{i,v->FilterChip(selected==i,{choose(i)},{Text(v)})}
    }
}
@Composable fun NavGlyph(i:Int,c:Color){
    Canvas(Modifier.size(24.dp)){
        val h=size.width/2
        val w=2.dp.toPx()
        fun line(x:Float,y:Float,u:Float,v:Float)=drawLine(c,Offset(x*h,y*h),Offset(u*h,v*h),w,StrokeCap.Round)
        when(i){
            0->listOf(.2f,.55f,.85f,.36f,.14f).forEachIndexed{j,n->line(.2f+j*.4f,1-n,.2f+j*.4f,1+n)}
            1->{drawCircle(c,.77f*h,style=Stroke(w));drawCircle(c,.3f*h)}
            2->{line(.24f,.46f,.8f,1f);line(.8f,1f,.24f,1.54f);line(1f,1.54f,1.8f,1.54f)}
            4-> { line(.3f,.45f,1.7f,.45f);line(.3f,1f,1.7f,1f);line(.3f,1.55f,1.15f,1.55f) }
            3->listOf(.85f,.28f,1.18f).forEachIndexed{j,n->line(.4f+j*.6f,n,.4f+j*.6f,1.72f)}
        }
    }
}
@Composable fun App(s:Session){
    val tabs=listOf("Live","Train","Commands","Results","Dictation")
    val guided=s.active && s.guided
    s.confirmAccess?.let { allow ->
        AlertDialog(
            onDismissRequest={s.confirmAccess=null},
            title={Text("Connect through Shizuku?")},
            text={Text("All apps can access head trackers while QuietCue connects. Access closes after the first sample or after 10 seconds at most.")},
            confirmButton={TextButton(allow){Text("Connect")}},
            dismissButton={TextButton({s.confirmAccess=null}){Text("Cancel")}}
        )
    }
    Scaffold(containerColor=navy,bottomBar={
        if(!guided)NavigationBar(containerColor=navy){
            tabs.forEachIndexed{i,name->
                NavigationBarItem(s.tab==i,{if(s.tab==4 && i!=4)s.dictation.pause();s.tab=i},{NavGlyph(i,if(s.tab==i)mint else muted)},label={Text(name,fontSize=11.sp,maxLines=1)},enabled=(!s.active && !s.opening && !s.dictation.busy) || i==s.tab)
            }
        }
    }){pad->
        Column(Modifier.fillMaxSize().imePadding().padding(pad).padding(horizontal=22.dp).verticalScroll(rememberScrollState()).padding(vertical=16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
            Row(fill,verticalAlignment=Alignment.CenterVertically){
                Title(if(s.tab==0)"QuietCue" else tabs[s.tab])
                Spacer(Modifier.weight(1f))
                if(s.active && s.hz>0)Text(s.hz.f()+" Hz",color=mint,fontSize=18.sp)
            }
            if(s.tab!=3 && s.tab!=4) Text("●  "+s.status,color=if(s.status==STREAM)mint else muted,fontSize=14.sp)
            if(guided)Guide(s) else when(s.tab){
                0->Live(s)
                1->Train(s)
                2->Commands(s)
                3->Results(s)
                4->DictationScreen(s.dictation,s.status)
            }
            if(s.tab!=4 && s.note.isNotEmpty())Hint(s.note)
        }
    }
}
@Composable fun Export(s:Session){
    val ctx=LocalContext.current
    val create=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")){uri->
        if(uri!=null)s.scope.launch{
            s.note="Exporting recordings"
            val result=withContext(Dispatchers.IO){runCatching{ctx.contentResolver.openOutputStream(uri)!!.use{s.store.export(it)}}}
            s.note=if(result.isSuccess)"Export complete" else "Could not save export"
        }
    }
    TextButton({create.launch("quietcue-${System.currentTimeMillis()}.zip")},enabled=!s.active){Text("Export all CSVs")}
}

@Composable fun Live(s:Session){
    var mode by remember{mutableIntStateOf(0)}
    var cursor by remember{mutableFloatStateOf(1f)}
    val p=s.points.takeLast(1001)
    CardBox{
        Row(fill, horizontalArrangement=Arrangement.SpaceBetween){
            Text(if(s.connected)BUDS else "Motion",fontWeight=FontWeight.Medium)
            Text(if(s.frozen)"Frozen" else if(s.active)"Recording" else if(p.isEmpty())"Idle" else "Saved",color=muted)
        }
        Choices(listOf("Z · 8–16 Hz","Raw XYZ","Band XYZ","Rotation","Energy","Spectrum"),mode){mode=it}
        val spec=if(mode==5) remember(p){spectrum(p)} else emptyList()
        val values=when(mode){
            0->listOf(p.map{it.band[2]})
            1->(3..5).map{j->p.map{it.raw[j]}}
            2->(0..2).map{j->p.map{it.band[j]}}
            3->(0..2).map{j->p.map{it.raw[j]}}
            4->listOf(p.map{it.speed.pow(2)})
            else->listOf(spec)
        }
        val scale=values.maxOf{v->v.maxOfOrNull{abs(it)}?:0.0}.coerceAtLeast(.0001)
        Box(fill.height(182.dp),contentAlignment=Alignment.Center){
            Canvas(Modifier.fillMaxSize()){
                val w=size.width
                val h=size.height
                for(i in 0..4)drawLine(Color(0xff253347),Offset(0f,h*i/4),Offset(w,h*i/4))
                for(i in 0..10)drawLine(Color(0xff1d2b40),Offset(w*i/10,0f),Offset(w*i/10,h))
                values.forEachIndexed{j,v->
                    val path=Path()
                    v.forEachIndexed{i,a->
                        val x=w*i/max(1,v.lastIndex)
                        val y=if(mode>=4)h*(1f-.95f*(a/scale).toFloat()) else h*(.5f-.46f*(a/scale).toFloat())
                        if(i==0)path.moveTo(x,y)else path.lineTo(x,y)
                    }
                    drawPath(path,if(values.size==1)mint else colors[j],style=Stroke(1.6.dp.toPx()))
                }
                if(s.frozen)drawLine(white,Offset(w*cursor,0f),Offset(w*cursor,h),2f)
            }
            if(values[0].isEmpty())Hint(if(p.isEmpty())"No measurements" else "Waiting for one second")
        }
        Row(fill, horizontalArrangement=Arrangement.SpaceBetween){
            if(values.size==3)Row{listOf("X   ","Y   ","Z").forEachIndexed{i,n->Text(n,color=colors[i])}}
            Hint(if(mode==5)"Z · 0 to 40 Hz" else "${(max(p.size-1,0)*.01).f()} s")
            if(p.isNotEmpty()) Hint("Peak ${scale.f(4)} "+when(mode){3->"rad";4->"rad²/s²";else->"rad/s"})
        }
        if(s.frozen && values[0].isNotEmpty()){
            Slider(cursor,{cursor=it})
            val i=(cursor*values[0].lastIndex).roundToInt()
            Hint((if(mode==5)"$i Hz" else "${((i-p.lastIndex)*.01).f(2)} s")+"   "+values.joinToString("   "){it[i].f(5)})
        }
    }
    if(s.status.contains("restricted"))Hint("Start a session to connect through Shizuku.")
    if(s.status.contains("unavailable") || s.status.contains("stalled"))Hint("Check the Buds connection, Spatial Audio and Head Tracking on the Pixel.")
    Row(fill,verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            Hint("Activity")
            Text(if(s.status==STREAM && !s.frozen) if(s.decision?.label?.let{it!=UNKNOWN}==true && clock()-s.decisionTime<2000*MS)"Recognized command" else activity(p) else "Unknown",fontSize=19.sp)
        }
        if(p.isNotEmpty())OutlinedButton({s.frozen=!s.frozen}){Text(if(s.frozen)"Resume chart" else "Freeze")}
    }
    val pred=s.decision
    Hint("Last command   ·   "+(pred?.let{it.label+"   ·   "+it.score.f(2)}?:"None"))
    Action(if(s.active)"Stop session" else "Start session"){if(s.active)s.stop()else s.start("Live")}
    if(!s.active)Export(s)
}

@Composable fun Train(s:Session){
    if(s.pendingCount>0){
        CardBox{
            Text("${s.pendingCount} trials left",fontSize=22.sp)
            Hint("Resume in a new recording. Completed trials stay saved.")
            Action("Continue"){s.continueRun()}
            TextButton({s.clearPending()}){Text("Skip remaining prompts")}
        }
        return
    }
    val prefs=LocalContext.current.getSharedPreferences("words",0)
    var full by remember{mutableStateOf(false)}
    var test by remember{mutableIntStateOf(0)}
    var custom by remember{mutableStateOf(prefs.getStringSet("custom",emptySet())!!.toList())}
    var words by remember{mutableStateOf(controls+vocabulary+custom)}
    var text by remember{mutableStateOf("")}
    Choices(listOf("Quick","Full"),if(full)1 else 0){full=it==1}
    val labels=if(full)words else quick
    val count=labels.size*(if(full)20 else 6)
    CardBox{
        Text("$count trials   ·   ${ceil(count*5.5/60).toInt()} min",fontSize=23.sp)
        Hint("Hold still during the countdown. Follow each cue once, silently. Relax between cues.")
        Choices(listOf("Training","Held out","Refit test"),test){test=it}
        if(!full)Text("Open app, Send, rest, jaw and small head movements")
        else {
            (controls+vocabulary+custom).forEach{word->
                Row(fill.clickable{words=if(word in words)words-word else words+word},verticalAlignment=Alignment.CenterVertically){
                    Checkbox(word in words,null);Spacer(Modifier.width(14.dp));Text(word)
                }
            }
            OutlinedTextField(text,{text=it.take(40)},label={Text("Custom phrase")},singleLine=true)
            TextButton({
                val v=text.trim()
                custom=custom+v
                words=words+v
                prefs.edit().putStringSet("custom",custom.toSet()).apply()
                text=""
            },enabled=text.trim().matches(Regex("[\\p{L}][\\p{L}0-9 '?!-]*")) && (controls+vocabulary+custom+listOf("Unknown","Manual")).none{it.equals(text.trim(),true)}){Text("Add phrase")}
        }
    }
    Hint(listOf("Use these recordings as personal templates.","Score new trials without adding them to training.","Remove and reinsert both Buds before this test.")[test])
    Action("Start experiment",count>0){s.start(listOf("Train","Test","Refit")[test],schedule(labels,if(full)20 else 6))}
}
@Composable fun Guide(s:Session){
    LinearProgressIndicator(progress={s.progress.toFloat()/s.total},modifier=fill)
    Hint("${s.role}   ·   ${min(s.progress+1,s.total)} of ${s.total}")
    val go=s.stage=="Record"
    CardBox{
        Column(fill.height(285.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
            Text(if(go && s.prompt !in controls)"Say silently" else if(go)"Movement" else s.stage,color=if(go)mint else muted,fontSize=21.sp)
            Spacer(Modifier.height(20.dp))
            Text(when{go && s.role=="Manual"->"Your command"
                go->when(s.prompt){
                "Open and close jaw"->"Jaw only\nOpen, then close"
                "Rest"->"Stay still"
                "Small head movements"->"Move head gently"
                in controls->s.prompt
                else->"“${s.prompt}”"
            };s.stage=="Ready"->"${s.remaining}";s.stage=="Relax"->"Rest";else->""},fontSize=38.sp,lineHeight=44.sp,textAlign=TextAlign.Center,fontWeight=FontWeight.SemiBold)
        }
    }
    s.lastTrial?.let{Hint("Last trial   ·   ${it.label}   ·   ${it.flag}")}
    if(s.paused && s.lastTrial!=null && s.role!="Manual")Row{
        TextButton({s.discard(true)}){Text("Repeat last")}
        TextButton({s.discard(false)}){Text("Discard last")}
    }
    Action(if(s.paused)"Resume" else "Pause"){if(s.paused)s.resume()else s.pause()}
    TextButton({s.stop()}){Text("End session")}
}
