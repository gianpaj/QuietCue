package dev.gianpaj.quietcue

import kotlin.math.*

const val MS = 1_000_000L
const val STEP = 10*MS
const val RAW = "sensor_ns,arrival_ns,accuracy,discontinuity,rx,ry,rz,wx,wy,wz"
data class Sample(val t:Long, val arrival:Long, val accuracy:Int, val jump:Boolean, val v:DoubleArray) {
    fun csv() = "$t,$arrival,$accuracy,$jump," + v.joinToString(",")
    companion object {
        fun parse(row:String):Sample {
            val p=row.split(',')
            return Sample(p[0].toLong(),p[1].toLong(),p[2].toInt(),p[3].toBoolean(),DoubleArray(6){p[it+4].toDouble()})
        }
    }
}
data class Point(val t:Long,val raw:DoubleArray,val band:DoubleArray,val reset:Boolean=false) {
    val speed get()=sqrt((3..5).sumOf { raw[it]*raw[it] })
}
fun List<Sample>.hz()=if(size<2 || last().t<=first().t) 0.0 else (size-1)*1e9/(last().t-first().t)
fun rms(x:List<Double>)=sqrt(x.sumOf{it*it}/max(1,x.size))

// Third-order Butterworth prototype, bilinear transform with 8 and 16 Hz prewarped at 100 Hz.
class Band {
    private val a=doubleArrayOf(-.982855124509,-1.197707660485,-1.585362047648)
    private val b=doubleArrayOf(.736120221548,.591398351399,.831064664391)
    private val x=DoubleArray(3)
    private val y=DoubleArray(3)
    fun apply(input:Double):Double {
        var u=input*.010182576736436931
        for(i in 0..2) {
            val out=u+x[i]
            x[i]=y[i]-a[i]*out
            y[i]=-u-b[i]*out
            u=out
        }
        return u
    }
}

// Linear interpolation only after both events arrive. Never bridge a dropout.
class Grid {
    private var prev:Sample?=null
    private var next=0L
    private var filters=Array(3){Band()}
    fun add(s:Sample, emit:(Point)->Unit) {
        val p=prev
        prev=s
        if(p==null || s.jump || s.t-p.t !in 1..100*MS) {
            filters=Array(3){Band()}
            next=s.t+STEP
            emit(point(s.t,s.v).copy(reset=true))
            return
        }
        while(next<=s.t) {
            val f=(next-p.t).toDouble()/(s.t-p.t)
            emit(point(next,DoubleArray(6){p.v[it]+f*(s.v[it]-p.v[it])}))
            next+=STEP
        }
    }
    private fun point(t:Long,v:DoubleArray)=Point(t,v,DoubleArray(3){filters[it].apply(v[3+it])})
}
fun grid(events:List<Sample>)=buildList {
    val g=Grid()
    events.forEach { g.add(it,::add) }
}

fun spectrum(points:List<Point>):List<Double> {
    val z=points.takeLast(200).map{it.raw[5]}
    if(z.size<100) return emptyList()
    val avg=z.average()
    val w=z.mapIndexed { i,v -> (v-avg)*(.5-.5*cos(2*PI*i/(z.size-1))) }
    return (0..40).map { f ->
        var re=0.0
        var im=0.0
        w.forEachIndexed { i,v ->
            re+=v*cos(2*PI*f*i/100)
            im+=v*sin(2*PI*f*i/100)
        }
        4*hypot(re,im)/z.size
    }
}

fun activity(p:List<Point>):String {
    if(p.size<100) return "Settling"
    val last=p.takeLast(25)
    return when {
        last.any{it.speed>.65} -> "Gross head movement"
        rms(last.map{it.band[2]})>.009 -> "Possible articulation"
        rms(last.map{it.speed})>.12 -> "Unknown movement"
        else -> "Resting"
    }
}
