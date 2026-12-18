package dev.gianpaj.quietcue

import android.content.Context
import android.hardware.*
import android.media.*
import android.os.*

fun clock()=SystemClock.elapsedRealtimeNanos()
const val BUDS="Pixel Buds Pro 2"
const val STREAM="Receiving measurements"

class Buds(context:Context,val accept:(Sample)->Unit):SensorEventListener {
    private val ordinary=context.getSystemService(SensorManager::class.java)
    private var sensors=ordinary
    // Android caches an empty dynamic list. Query a fresh manager after the switch opens.
    fun refresh(context: Context) {
        sensors=context.createConfigurationContext(android.content.res.Configuration())
            .getSystemService(SensorManager::class.java)
    }
    private val audio=context.getSystemService(AudioManager::class.java)
    private val thread=HandlerThread("Buds").apply { start() }
    private val handler=Handler(thread.looper)
    @Volatile private var attached:Sensor?=null
    @Volatile private var last=0L
    private var since=0L
    private var output:AudioTrack?=null
    private val dynamic=object:SensorManager.DynamicSensorCallback(){
        override fun onDynamicSensorDisconnected(sensor:Sensor) {
            if(sensor===attached) detach()
        }
    }
    var connected=false
    private fun detach() {
        attached=null
        sensors.unregisterListener(this)
        last=0L
    }
    fun open() { sensors.registerDynamicSensorCallback(dynamic,Handler(Looper.getMainLooper())) }
    fun stop() {
        detach()
        sensors.unregisterDynamicSensorCallback(dynamic)
        sensors=ordinary
        output?.release()
        output=null
    }
    fun close(){stop();thread.quitSafely()}
    private fun silence(){
        val attrs=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .setSpatializationBehavior(AudioAttributes.SPATIALIZATION_BEHAVIOR_AUTO).build()
        val format=AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_5POINT1).build()
        val zeros=ShortArray(48000*6)
        val track=AudioTrack.Builder().setAudioAttributes(attrs).setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(zeros.size*2).build()
        output=track
        check(track.write(zeros,0,zeros.size)==zeros.size)
        check(track.setLoopPoints(0,48000,-1)==0)
        track.play()
    }
    fun checkState(active:Boolean):String {
        val sensor=(sensors.getDynamicSensorList(37)+sensors.getSensorList(37))
            .firstOrNull{ it.type==37 && it.name==BUDS }
        val devices=audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter{
            it.type in listOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
        val named=devices.any{it.productName.contains(BUDS,true)}
        connected=sensor!=null || named
        if(!active) return when {
            sensor!=null -> "Ready"
            named && audio.spatializer.isHeadTrackerAvailable -> "Sensor access restricted"
            named -> "Head tracker unavailable"
            devices.isEmpty() -> "Pixel Buds disconnected"
            else -> "Bluetooth output unverified"
        }
        if(sensor==null && devices.isEmpty()) {
            detach()
            output?.release()
            output=null
            return "Pixel Buds disconnected"
        }
        if(output==null && connected) try { silence() } catch(e:Exception) {
            output?.release()
            output=null
            return "Spatial output unavailable"
        }
        if(sensor==null) {
            detach()
            return when {
                !named -> "Bluetooth output unverified"
                audio.spatializer.isHeadTrackerAvailable -> "Sensor access restricted"
                else -> "Head tracker unavailable"
            }
        }
        if(sensor!==attached){
            detach()
            since=clock()
            attached=sensor
            if(!sensors.registerListener(this,sensor,10000,handler)){
                detach()
                return "Listener registration failed"
            }
            return "Listener registered"
        }
        val age=clock()-(last.takeIf{it>0}?:since)
        if(age>6_000*MS) { detach(); return "Sensor stalled" }
        return when {
            last==0L -> "Waiting for measurements"
            age>700*MS -> "Sensor stalled"
            else -> STREAM
        }
    }
    override fun onSensorChanged(e:SensorEvent) {
        val arrival=clock()
        if(e.sensor!==attached || e.values.size<6) return
        accept(Sample(e.timestamp,arrival,e.accuracy,e.firstEventAfterDiscontinuity,DoubleArray(6){e.values[it].toDouble()}))
        last=arrival
    }
    override fun onAccuracyChanged(s:Sensor?,accuracy:Int)=Unit
}
