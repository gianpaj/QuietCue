package dev.gianpaj.quietcue

import kotlin.math.*

const val UNKNOWN="Unknown"
enum class Method(val title:String){
    Z("DTW · Z"), XYZ("DTW · XYZ"), NEAREST("Nearest · XYZ"), STATS("Statistics")
}
data class Features(val frames:List<DoubleArray>,val stats:DoubleArray,val signal:Double,val noise:Double,val peak:Double,val gross:Boolean)
fun features(base:List<Point>,active:List<Point>):Features {
    require(active.size>=40)
    fun z(p:List<Point>)=rms(p.map{it.band[2]})
    val frames=List(50){i->
        val window=active.subList(i*active.size/50,((i+1)*active.size/50).coerceAtLeast(i*active.size/50+1))
        DoubleArray(3){k->ln1p(1000*rms(window.map{it.band[k]}))}
    }
    val stats=buildList {
        for(k in 0..2) {
            val a=frames.map{it[k]}
            add(a.average())
            add(a.max())
            add(a.indexOf(a.max())/50.0)
            add(ln1p(100*rms(active.map{it.raw[k+3]})))
            add(ln1p(100*rms(active.zipWithNext{l,r->r.raw[k+3]-l.raw[k+3]})))
            val other=active.map{it.band[(k+1)%3]}
            val axis=active.map{it.band[k]}
            val x=axis.average()
            val y=other.average()
            add(axis.indices.sumOf{(axis[it]-x)*(other[it]-y)}/
                max(1e-12,sqrt(axis.sumOf{(it-x).pow(2)}*other.sumOf{(it-y).pow(2)})))
        }
        val fft=spectrum(active)
        for(b in listOf(2..7,8..16,17..28))add(ln1p(1000*rms(fft.filterIndexed{i,_->i in b})))
        add(ln1p(100*rms(active.map{it.speed})))
    }
    return Features(frames,stats.toDoubleArray(),z(active),z(base.takeLast(100)),active.maxOf{abs(it.band[2])},active.any{it.speed>.65})
}
fun extract(events:List<Sample>,prep:Long,cue:Long,end:Long):Features?{
    if(quality(events,prep,cue,end)=="Dropout")return null
    val p=grid(events.filter{it.t in prep until end})
    val active=p.filter{it.t>=cue}
    if(active.size<40)return null
    return features(p.takeWhile{it.t<cue},active)
}
fun distance(a:Features,b:Features,m:Method):Double{
    if(m==Method.STATS)return sqrt(a.stats.indices.sumOf{(a.stats[it]-b.stats[it]).pow(2)}/a.stats.size)
    val x=a.frames
    val y=b.frames
    fun cost(i:Int,j:Int):Double{
        if(m==Method.Z)return abs(x[i][2]-y[j][2])
        return sqrt((0..2).sumOf{(x[i][it]-y[j][it]).pow(2)}/3)
    }
    if(m==Method.NEAREST)return x.indices.sumOf{cost(it,it)}/x.size
    var prev=DoubleArray(y.size+1){Double.POSITIVE_INFINITY}
    var cur=prev.copyOf()
    prev[0]=0.0
    for(i in 1..x.size){
        cur.fill(Double.POSITIVE_INFINITY)
        for(j in max(1,i-8)..min(y.size,i+8))
            cur[j]=cost(i-1,j-1)+minOf(prev[j-1],prev[j],cur[j-1])
        val tmp=prev;prev=cur;cur=tmp
    }
    return prev.last()/x.size
}
data class Example(val trial:Trial,val f:Features)
data class Prediction(val label:String=UNKNOWN,val score:Double=0.0,val alt:String="",val nearest:String="",val ms:Long=0)
class Model(val train:List<Example>){
    val ready = train.filter { it.trial.label !in controls }
        .groupingBy { it.trial.label }.eachCount().count { it.value >= 2 } >= 2

    fun predict(f:Features,m:Method=Method.XYZ):Prediction {
        if(f.gross || train.isEmpty())return Prediction()
        val ranked=train.groupBy{it.trial.label}.map{(label,list)->
            label to list.map{distance(f,it.f,m)}.sorted().take(2).average()
        }.sortedBy{it.second}
        val (name,d)=ranked.first()
        val alt=ranked.getOrNull(1)?:return Prediction()
        val accepted=name !in controls && train.count{it.trial.label==name}>=2 &&
            d<.95*alt.second && d<1.2
        return Prediction(if(accepted)name else UNKNOWN,1/(1+d),alt.first,name)
    }
}

// Experimental endpoint detector. All times refer to the regular analysis grid.
class Detector {
    var floor=.004
    private var start=0L
    private var last=0L
    private var until=0L
    private var consecutive=0
    fun reset(){start=0;last=0;consecutive=0;until=0;floor=.004}
    fun step(t:Long,energy:Double,gross:Boolean):LongRange? {
        if(gross){reset();until=t+1000*MS;return null}
        if(t<until)return null
        val hot=energy>max(.008,floor*2.7)
        if(start==0L){
            if(!hot)floor=.995*floor+.005*energy
            consecutive=if(hot)consecutive+1 else 0
            if(consecutive>=5){start=t-40*MS;last=t}
            return null
        }
        if(energy>max(.006,floor*1.7))last=t
        if(t-last<400*MS && t-start<2300*MS)return null
        val result=if(last-start>=180*MS && t-start<2300*MS) (start-PRE_TRIGGER)..t else null
        reset()
        until=t+1100*MS
        return result
    }
}
