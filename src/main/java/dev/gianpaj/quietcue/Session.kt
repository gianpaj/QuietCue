package dev.gianpaj.quietcue

import android.content.Context
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.File

class Session(context:Context,val scope:CoroutineScope) {
    private val app=context.applicationContext
    val dictation=Dictation(context,scope)
    val store=Store(File(context.filesDir,"sessions"))
    private val pending=context.getSharedPreferences("pending",0)
    var pendingCount by mutableIntStateOf(pending.getString("words",null)?.lines()?.size?:0)
    private fun checkpoint(){
        if(role !in listOf("Train","Test","Refit"))return
        pendingCount=queue.size
        val edit=pending.edit().clear()
        if(queue.isNotEmpty())edit.putString("role",role).putString("words",queue.joinToString("\n"))
        edit.apply()
    }
    fun continueRun(){
        val words=pending.getString("words",null)?.lines()?:return
        val role=pending.getString("role",null)?:return
        start(role,words)
    }
    fun clearPending(){
        pending.edit().clear().apply()
        pendingCount=0
    }
    var decision by mutableStateOf<Prediction?>(null)
    var trained by mutableStateOf(false)
    var handsFreeTrained by mutableStateOf(false)
    var decisionTime by mutableLongStateOf(0L)
    val inference=Inference(scope){decision=it;decisionTime=clock()}
    init { inference.load(store) }
    private val buds=Buds(context,store::add)
    var active by mutableStateOf(false)
    var status by mutableStateOf("Checking connection")
    var connected by mutableStateOf(false)
    var elapsed by mutableLongStateOf(0L)
    private var started=0L
    var hz by mutableDoubleStateOf(0.0)
    var points by mutableStateOf(emptyList<Point>())
    var frozen by mutableStateOf(false)
    var role by mutableStateOf("")
    var stage by mutableStateOf("")
    var prompt by mutableStateOf("")
    var remaining by mutableIntStateOf(0)
    var progress by mutableIntStateOf(0)
    var total by mutableIntStateOf(0)
    var paused by mutableStateOf(false)
    var note by mutableStateOf("")
    var lastTrial by mutableStateOf<Trial?>(null)
    val queue=ArrayDeque<String>()
    private var task:Job?=null
    private var serial=0
    var tab by mutableIntStateOf(0)
    val guided get()=role in listOf("Train","Test","Refit","Manual")
    fun tick(check:Boolean) {
        if(check){
            trained=inference.ready
            handsFreeTrained=inference.handsFreeReady
            if(active)elapsed=(clock()-started)/(1000*MS)
            status=try{buds.checkState(active)}catch(e:SecurityException){"Sensor access restricted"}
            connected=buds.connected
            if(active && status!=STREAM && stage in listOf("Ready","Record")) pause()
            hz=if(active && status==STREAM) store.samples().takeLast(200).hz() else 0.0
        }
        if(active) {
            val p=store.snapshot()
            if(!frozen) points=p
            if(status==STREAM && role in listOf("Hands-free","Passive","Live"))inference.poll(p,store.dir)
        }
    }
    var confirmAccess by mutableStateOf<(() -> Unit)?>(null)
    var opening by mutableStateOf(false)
    private var access: Job? = null

    fun start(kind:String,words:List<String> = emptyList()){
        if (active || opening) return
        if (status != "Sensor access restricted") {
            record(kind, words)
            return
        }
        confirmAccess = {
            confirmAccess = null
            opening = true
            note = "Connecting to Shizuku"
            access = scope.launch {
                try {
                    withTrackerWindow(app) {
                        buds.refresh(app)
                        record(kind, words)
                        val dir = store.dir
                        dir.resolve("access.csv").writeText("event,elapsed_ns\nopened,${clock()}\n")
                        withTimeoutOrNull(4500) {
                            while (active && store.samples().isEmpty()) delay(40)
                        }
                    }
                    if (active) {
                        store.dir.resolve("access.csv").appendText("restored,${clock()}\n")
                        if (store.samples().isEmpty()) {
                            stop()
                            note = "No motion data. Check both Buds and spatial audio."
                        } else note = "Head-tracker restriction restored"
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    stop()
                    note = if (e is IllegalStateException) e.message ?: "Access failed" else "Shizuku failed: ${e.javaClass.simpleName}"
                } finally {
                    opening = false
                }
            }
        }
    }

    fun background() {
        dictation.pause()
        confirmAccess = null
        access?.cancel()
        stop()
    }

    private fun record(kind:String,words:List<String>){
        if(active) return
        note=""
        decision=null
        inference.begin()
        store.begin(kind)
        elapsed=0
        started=clock()
        role=kind
        active=true
        progress=0
        serial=0
        lastTrial=null
        total=words.size
        queue.clear()
        queue.addAll(words)
        checkpoint()
        points=emptyList()
        frozen=false
        buds.open()
        tick(true)
        if(guided) resume()
    }
    fun stop(){
        if(!active)return
        task?.cancel()
        buds.stop()
        store.finish()
        if(role=="Train")inference.load(store)
        stage=""
        active=false
        paused=false
        frozen=false
        hz=0.0
        note=if(guided) "$progress of $total trials saved" else "Session saved"
    }
    fun close(){stop();buds.close();dictation.close()}
    fun pause(){task?.cancel();paused=true;stage="Paused"}
    fun discard(repeat:Boolean){
        val t=lastTrial?:return
        store.mark(t.id)
        if(repeat){queue.addFirst(t.label);progress--}else total--
        lastTrial=null
        checkpoint()
    }
    private suspend fun phase(name:String,duration:Int):Long{
        stage=name
        val now=clock()
        val end=now+duration*MS
        while(clock()<end){
            remaining=((end-clock()+999*MS)/(1000*MS)).toInt()
            delay(16)
        }
        return now
    }
    fun resume(){
        paused=false
        task=scope.launch {
            stage="Waiting for motion data"
            while(status!=STREAM || store.snapshot().size<80) delay(100)
            phase("Settle in",2000)
            while(queue.isNotEmpty()){
                prompt=queue.first()
                val prep=phase("Ready",1500)
                val cue=phase("Record",2500)
                val end=clock()
                stage="Relax"
                delay(160)
                val t=Trial(store.dir.name,++serial,role,queue.removeFirst(),prep,cue,end,quality(store.samples(),prep,cue,end))
                store.log(t)
                checkpoint()
                if(role=="Manual")inference.manual(store.dir,store.samples(),t)
                lastTrial=t
                progress++
                phase("Relax",1340)
            }
            stop()
        }
    }
}
