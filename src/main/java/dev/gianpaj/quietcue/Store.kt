package dev.gianpaj.quietcue

import java.io.*
import java.util.zip.*
import java.util.UUID

val controls=listOf("Rest","Open and close jaw","Small head movements","Swallow","Smile","Look left and right")
val quick=controls.take(3)+listOf("Open app","Send")
val vocabulary=listOf("Open app","Send","Cancel","Yes","No")
fun schedule(words:List<String>,n:Int)=List(n){words.shuffled()}.flatten()
data class Trial(val session:String,val id:Int,val role:String,val label:String,val prep:Long,val cue:Long,val end:Long,val flag:String){
    fun csv()=listOf(session,id,role,label,prep,cue,end,flag).joinToString(",")
    companion object {
        fun parse(row:String):Trial {
            val p=row.split(',')
            return Trial(p[0],p[1].toInt(),p[2],p[3],p[4].toLong(),p[5].toLong(),p[6].toLong(),p[7])
        }
    }
}
fun quality(samples:List<Sample>,prep:Long,cue:Long,end:Long):String {
    val data=samples.filter{it.t in prep until end}
    if(data.size<2 || data.hz()<45 || data.first().t-prep>100*MS || end-data.last().t>100*MS ||
        data.any{it.jump || it.accuracy<=0 || it.v.any{v-> !v.isFinite()}} ||
        data.zipWithNext().any{(a,b)->b.t-a.t !in 1..100*MS}) return "Dropout"
    if(data.any{it.t>=cue && (3..5).sumOf { j -> it.v[j]*it.v[j] } > .65*.65}) return "Head motion"
    return "OK"
}

class Store(val root:File) {
    var dir=root
    var raw:BufferedWriter?=null
    private var grid=Grid()
    val points=ArrayDeque<Point>()
    val recent=ArrayDeque<Sample>()
    @Synchronized fun begin(role:String){
        dir=File(root,System.currentTimeMillis().toString()+"-"+UUID.randomUUID().toString().take(8))
        check(dir.mkdirs())
        File(dir,"role.txt").writeText(role)
        File(dir,"trials.csv").writeText("session,trial,role,label,prep_ns,cue_ns,end_ns,quality\n")
        raw=File(dir,"events.csv").bufferedWriter().apply{write(RAW+"\n")}
        points.clear()
        recent.clear()
        grid=Grid()
    }
    @Synchronized fun add(s:Sample){
        val w=raw?:return
        w.write(s.csv()+"\n")
        if(recent.isEmpty() || recent.last().t/1_000_000_000!=s.t/1_000_000_000) w.flush()
        if(s.jump || recent.lastOrNull()?.let{s.t-it.t !in 1..100*MS}==true) points.clear()
        recent.addLast(s)
        while(recent.size>1 && s.t-recent.first().t>12_000*MS) recent.removeFirst()
        grid.add(s){points.addLast(it)}
        while(points.size>1200) points.removeFirst()
    }
    @Synchronized fun snapshot()=points.toList()
    @Synchronized fun samples()=recent.toList()
    @Synchronized fun finish(){raw?.close();raw=null}
    fun log(t:Trial){ File(dir,"trials.csv").appendText(t.csv()+"\n") }
    fun mark(id:Int){ File(dir,"discarded.txt").appendText("$id\n") }
    fun sessions()=root.listFiles().orEmpty().filter{it.isDirectory && File(it,"events.csv").exists()}.sortedBy{it.name}
    fun trials(folder:File):List<Trial>{
        val skip=File(folder,"discarded.txt").takeIf{it.exists()}?.readLines().orEmpty()
        return File(folder,"trials.csv").readLines().drop(1).mapNotNull{runCatching{Trial.parse(it)}.getOrNull()}
            .filter{it.id.toString() !in skip}
    }
    fun events(folder:File)=File(folder,"events.csv").useLines{lines->lines.drop(1).mapNotNull{runCatching{Sample.parse(it)}.getOrNull()}.toList()}
    fun export(out:OutputStream){
        ZipOutputStream(out).use { zip ->
            val runs=loadRuns()
            sessions().forEach { folder ->
                folder.listFiles().orEmpty().filter{it.isFile}.forEach{
                    zip.putNextEntry(ZipEntry(folder.name+"/"+it.name))
                    it.inputStream().use{input->input.copyTo(zip)}
                    zip.closeEntry()
                }
                val run=runs.firstOrNull{it.name==folder.name}
                if(run!=null && run.role in listOf("Train","Test","Refit")){
                    zip.putNextEntry(ZipEntry(folder.name+"/scores.csv"))
                    val writer=zip.bufferedWriter()
                    writer.write("session,trial,method,truth,decision,nearest,signal_rms,baseline_rms,peak,gross\n")
                    Method.entries.forEach{method->
                        val scores=evaluate(runs,run,method)
                        run.examples.zip(scores.rows).forEach{(e,r)->
                            val f=e.f
                            writer.write("${folder.name},${e.trial.id},$method,${r.truth},${r.guess},${r.nearest},${f.signal},${f.noise},${f.peak},${f.gross}\n")
                        }
                    }
                    writer.flush()
                    zip.closeEntry()
                }
                zip.putNextEntry(ZipEntry(folder.name+"/processed.csv"))
                val w=zip.bufferedWriter()
                w.write("session,trial,label,phase,grid_ns,bx,by,bz,speed\n")
                val ts=trials(folder)
                val g=Grid()
                File(folder,"events.csv").forEachLine { row ->
                    val s=runCatching{Sample.parse(row)}.getOrNull()?:return@forEachLine
                    g.add(s){ p ->
                        val t=ts.firstOrNull{p.t in it.prep until it.end}
                        val phase=when{t==null->"free";p.t<t.cue->"baseline";else->"cue"}
                        w.write("${folder.name},${t?.id?:""},${t?.label?:""},$phase,${p.t},${p.band.joinToString(",")},${p.speed}\n")
                    }
                }
                w.flush()
                zip.closeEntry()
            }
        }
    }
}
