package dev.gianpaj.quietcue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlin.math.*

fun Double.percent()=if(isFinite())(100*this).f(0)+"%" else "n/a"

@Composable fun Compare(examples:List<Example>){
    val groups=examples.filter{it.trial.label !in controls}.groupBy{it.trial.label}
    if(groups.isEmpty())return
    var i by remember(groups.keys){mutableIntStateOf(0)}
    val keys=groups.keys.toList()
    CardBox{
        Text("Z band envelope",fontSize=19.sp)
        Choices(keys,i){i=it}
        val lines=groups.getValue(keys[i]).take(5)+groups.filterKeys{it!=keys[i]}.values.map{it.first()}
        Hint("Mint shows repeats. Blue shows other commands.")
        Canvas(fill.height(135.dp)){
            val peak=lines.maxOf{it.f.frames.maxOf{it[2]}}.coerceAtLeast(.1)
            for(j in 1..3)drawLine(muted.copy(alpha=.15f),Offset(0f,size.height*j/4),Offset(size.width,size.height*j/4))
            lines.forEach{e->
                val path=Path()
                e.f.frames.forEachIndexed{j,f->
                    val x=j*size.width/49
                    val y=size.height*(1-f[2]/peak).toFloat()
                    if(j==0)path.moveTo(x,y)else path.lineTo(x,y)
                }
                val c=if(e.trial.label==keys[i])mint else colors[0]
                drawPath(path,c.copy(alpha=.72f),style=androidx.compose.ui.graphics.drawscope.Stroke(1.4.dp.toPx()))
            }
        }
        Hint("0 to 2.5 seconds   ·   Log RMS")
    }
}

@Composable fun Results(s:Session){
    var runs by remember{mutableStateOf<List<Run>?>(null)}
    var revision by remember{mutableIntStateOf(0)}
    LaunchedEffect(revision){runs=withContext(Dispatchers.IO){s.store.loadRuns()}}
    val all=runs
    if(all==null){Hint("Reading recordings");return}
    val train=all.filter{it.role=="Train"}
    val passive=all.filter{it.role=="Passive"}
    val sec=passive.sumOf{it.passive}
    val times=all.flatMap{it.latencies}
    val count=all.sumOf{it.count}
    val duration=all.sumOf{it.seconds}
    CardBox{
        Text("${train.sumOf{it.examples.size}} training trials",fontSize=22.sp)
        Hint("${(train.sumOf{it.seconds}/60).f()} min of training   ·   ${train.size} sessions")
        if(duration>0)Hint("$count raw events   ·   ${((count-all.count{it.count>0})/duration).f()} Hz")
        Hint(if(sec>0)"${(sec/60).f()} min passive   ·   ${(passive.sumOf{it.detections}*60/sec).f(2)} false/min" else "No passive monitoring yet")
        if(times.isNotEmpty())Hint("Mean decision latency ${times.average().f(0)} ms")
    }
    Export(s)
    val options=all.filter{it.role in listOf("Train","Test","Refit") && it.examples.isNotEmpty()}.reversed()
    if(options.isEmpty()){Hint("Complete a training session to compare trials.");return}
    var index by remember(revision){mutableIntStateOf(0)}
    Choices(options.mapIndexed{i,r->"${r.role} ${options.size-i}"},index){index=it}
    val r=options[index]
    val groups=r.examples.groupBy{it.trial.label}
    CardBox{
        Text("Signal above baseline",fontSize=19.sp)
        Hint("Z at 8–16 Hz   ·   RMS ratio in dB")
        groups.forEach{(label,g)->
            val snr=20*log10(rms(g.map{it.f.signal})/rms(g.map{it.f.noise}))
            Row(fill){Text(label,Modifier.weight(1f));Text("${g.size}   ·   ${snr.f()} dB",color=mint)}
        }
        Hint("${r.hz.f()} Hz   ·   ${r.flags} dropouts   ·   ${r.examples.count{it.f.gross}} gross movements")
    }
    if (r.role == "Train") {
        val counts = r.handsFree.groupingBy { it.trial.label }.eachCount()
        val words = groups.keys.filter { it !in controls }
        if (words.isNotEmpty()) Hint("Hands-free templates   ·   " +
            words.joinToString("   ·   ") { "$it ${counts[it] ?: 0}/${groups.getValue(it).size}" })
    }
    Compare(r.examples)
    var method by remember{mutableIntStateOf(1)}
    val results by produceState<List<Pair<Scores,Scores>>?>(null,r){
        value=null
        value=withContext(Dispatchers.Default){Method.entries.map{evaluate(all,r,it) to evaluate(all,r,it,true)}}
    }
    val pairs=results
    if(pairs!=null){
        CardBox{
            Text(if(r.role=="Train")"Leave one trial out" else "Held-out session",fontSize=20.sp)
            Hint("Manual timing   ·   Forced choice")
            pairs.forEachIndexed{i,pair->
                val b=pair.second
                Row(fill){Text(Method.entries[i].title,Modifier.weight(1f));Text(if(b.n==0)"n/a" else "${b.correct}/${b.n}   ·   ${b.accuracy.percent()}")}
            }
            Hint("Chance 50%   ·   Exploratory comparisons")
        }
        Choices(Method.entries.map{it.title},method){method=it}
        val scores=pairs[method].first
        val b=pairs[method].second
        if(b.n>0 && r.role!="Train"){
            val prob=remember(b){b.permutation()}
            if(prob.isFinite()) Hint("Paired permutation p = ${prob.f(4)}")
        }
        CardBox{
            Text("With rejection",fontSize=20.sp)
            Hint("Controls count as unknown. Gross motion is rejected.")
            val ci=scores.wilson()
            Text("${scores.correct}/${scores.n}   ·   ${scores.accuracy.percent()} accuracy")
            Hint("95% interval ${ci.first.percent()} to ${ci.second.percent()}   ·   ${scores.balanced.percent()} balanced")
            Hint("Majority baseline ${scores.baseline.percent()}   ·   ${scores.rejected} rejected")
            Hint("Class   /   Precision   /   Recall")
            scores.classes.forEach{label->
                Row(fill){Text(label,Modifier.weight(1f));Text("${scores.precision(label).percent()}    ${scores.recall(label).percent()}")}
            }
            Hint("Rows are actual. Columns follow the same order.")
            Column(Modifier.horizontalScroll(rememberScrollState())){
                scores.classes.forEach{a->
                    Text(a.padEnd(14)+scores.classes.joinToString(" "){scores.count(a,it).toString().padStart(3)},fontFamily=FontFamily.Monospace,fontSize=13.sp)
                }
            }
        }
    }
    var exclude by remember{mutableStateOf(false)}
    TextButton({exclude=true}){Text("Exclude this session")}
    if(exclude)AlertDialog(onDismissRequest={exclude=false},title={Text("Exclude session?")},text={Text("Keep the raw files. Remove this session from scoring and training.")},
        confirmButton={TextButton({
            s.store.root.resolve(r.name).resolve("role.txt").writeText("Excluded")
            s.inference.load(s.store)
            exclude=false
            runs=null
            revision++
        }){Text("Exclude")}},dismissButton={TextButton({exclude=false}){Text("Keep")}})
}
