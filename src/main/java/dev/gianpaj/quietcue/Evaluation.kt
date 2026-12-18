package dev.gianpaj.quietcue

import kotlin.math.*


data class Pairing(val truth:String,val guess:String,val nearest:String,val block:Int=0)
data class Scores(val rows:List<Pairing>){
    val classes=(rows.map{it.truth}+rows.map{it.guess}).distinct()
    val n=rows.size
    val correct=rows.count{it.truth==it.guess}
    val rejected=rows.count{it.guess==UNKNOWN}
    fun count(a:String,b:String)=rows.count{it.truth==a && it.guess==b}
    fun recall(a:String)=count(a,a).toDouble()/rows.count{it.truth==a}
    fun precision(a:String)=count(a,a).toDouble()/rows.count{it.guess==a}
    val accuracy=correct.toDouble()/n
    val balanced=classes.map{recall(it)}.filter{it.isFinite()}.average()
    val baseline=rows.groupingBy{it.truth}.eachCount().values.maxOrNull()?.toDouble()?.div(n)?:Double.NaN
    fun wilson():Pair<Double,Double>{
        val z=1.96
        val den=1+z*z/n
        val center=(accuracy+z*z/(2*n))/den
        val width=z*sqrt((accuracy*(1-accuracy)+z*z/(4*n))/n)/den
        return center-width to center+width
    }
    // Prompts were shuffled in complete blocks. Condition on the two word positions
    // and swap the two labels within each block under the null.
    fun permutation():Double {
        val pairs=rows.groupBy{it.block}.values
        if(pairs.isEmpty() || pairs.any{it.size!=2 || it.map{r->r.truth}.toSet()!=vocabulary.take(2).toSet()})
            return Double.NaN
        var masses=doubleArrayOf(1.0)
        pairs.forEach{(a,b)->
            val keep=listOf(a,b).count{it.truth==it.guess}
            val swap=listOf(a.truth==b.guess,b.truth==a.guess).count{it}
            val next=DoubleArray(masses.size+2)
            masses.forEachIndexed{i,p-> next[i+keep]+=p/2; next[i+swap]+=p/2 }
            masses=next
        }
        return masses.drop(correct).sum()
    }
}
data class Run(val name:String,val role:String,val count:Int,val hz:Double,val seconds:Double,val examples:List<Example>,val flags:Int,val passive:Double,val detections:Int,val latencies:List<Long>,
    val handsFree:List<Example> = emptyList())
fun Store.loadRuns()=sessions().map { folder->
    val events=events(folder)
    val ts=trials(folder)
    val examples=ts.mapNotNull{t->
        if(t.flag=="Dropout")null else {
            val a=events.binarySearchBy(t.prep){it.t}.let{if(it<0)-it-1 else it}
            val b=events.binarySearchBy(t.end){it.t}.let{if(it<0)-it-1 else it}
            extract(events.subList(a,b),t.prep,t.cue,t.end)?.let{Example(t,it)}
        }
    }
    val role=folder.resolve("role.txt").readText().trim()
    val decisions=folder.resolve("decisions.csv").takeIf{it.exists()}?.readLines().orEmpty().drop(1).map{it.split(',')}
    Run(folder.name,role,events.size,events.hz(),if(events.size>1)(events.size-1)/events.hz() else 0.0,examples,ts.size-examples.size,
        if(role=="Passive")events.zipWithNext().sumOf{(a,b)->(b.t-a.t).takeIf{!b.jump && it in 1..100*MS}?:0L}/1e9 else 0.0,
        decisions.count{it.getOrNull(1)!=UNKNOWN},decisions.mapNotNull{it.getOrNull(4)?.toLongOrNull()},
        if(role=="Train") matchedTemplates(examples,detect(events)) else emptyList())
}
fun List<Run>.templates()=filter{it.role=="Train"}.flatMap{it.examples}.filter{!it.f.gross}
fun evaluate(runs:List<Run>,target:Run,method:Method,binary:Boolean=false):Scores{
    // Test sessions use only training sessions already on disk when testing started.
    val separate=target.role!="Train"
    val pool=if(separate)runs.filter{it.name<target.name}.templates() else listOf(target).templates()
    val blockSize=target.examples.map{it.trial.label}.distinct().size.coerceAtLeast(1)
    val rows=target.examples.mapNotNull{e->
        val train=pool.filter{it.trial!=e.trial}
        val truth=e.trial.label
        if(binary){
            if(truth !in vocabulary.take(2))return@mapNotNull null
            val subset=train.filter{it.trial.label in vocabulary.take(2)}
            if(subset.map{it.trial.label}.distinct().size!=2)return@mapNotNull null
            val p=Model(subset).predict(e.f,method)
            Pairing(truth,p.nearest.ifEmpty{UNKNOWN},p.nearest,(e.trial.id-1)/blockSize)
        }else{
            val p=Model(train).predict(e.f,method)
            Pairing(if(truth in controls)UNKNOWN else truth,p.label,p.nearest)
        }
    }
    return Scores(rows)
}
