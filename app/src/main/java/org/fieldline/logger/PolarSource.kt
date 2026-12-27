package org.fieldline.logger

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.polar.sdk.api.*
import com.polar.sdk.api.PolarBleApi.PolarBleSdkFeature.*
import com.polar.sdk.api.PolarBleApi.PolarBleSdkFeature
import com.polar.sdk.api.PolarBleApi.PolarDeviceDataType as Kind
import com.polar.sdk.api.model.*
import com.polar.sdk.api.model.PolarSensorSetting.SettingType as Setting
import io.reactivex.rxjava3.core.Flowable
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.*
import java.util.UUID
import java.util.concurrent.TimeUnit

/** All mutable connection and stream state is owned by the main looper. */
internal class PolarSource(ctx:Context, private val service:RecorderService) {
    private val api:PolarBleApi=PolarBleApiDefaultImpl.defaultImplementation(ctx.applicationContext,
        setOf(FEATURE_HR, FEATURE_BATTERY_INFO, FEATURE_DEVICE_INFO, FEATURE_POLAR_ONLINE_STREAMING, FEATURE_POLAR_SDK_MODE))
    private val handler=Handler(Looper.getMainLooper())
    private val prefs=ctx.getSharedPreferences("signal_settings",Context.MODE_PRIVATE)
    private var scan:Disposable?=null
    private val tasks=CompositeDisposable()
    private val subs=mutableMapOf<Pair<String,String>,SerialDisposable>()
    private val overrides=mutableMapOf<Pair<String,String>,Map<Setting,Int>>()
    private val sdkReady=mutableSetOf<String>()
    private var closed=false
    private fun ui(block:()->Unit){handler.post{if(!closed) block()}}
    private val devices get()=service.devices
    init {
        api.setAutomaticReconnection(false)
        api.setApiCallback(object:PolarBleApiCallback(){
            override fun htsNotificationReceived(identifier:String,data:PolarHealthThermometerData){}
            override fun disInformationReceived(identifier:String,disInfo:com.polar.androidcommunications.api.ble.model.DisInfo)=ui{
                if(disInfo.key.contains("firmware",true)||disInfo.key.startsWith("00002a26"))devices[identifier]?.firmware=disInfo.value
            }
            override fun blePowerStateChanged(powered:Boolean)=ui{if(!powered)service.radioOff()}
            override fun deviceConnected(info:PolarDeviceInfo)=ui{
                if(service.pendingId==info.deviceId){
                    service.connected(Sensor(info.deviceId,info.name))
                    for(feature in listOf(FEATURE_HR, FEATURE_POLAR_ONLINE_STREAMING, FEATURE_POLAR_SDK_MODE)){
                        if(runCatching{api.isFeatureReady(info.deviceId,feature)}.getOrDefault(false)) ready(info.deviceId,feature)
                    }
                } else if(info.deviceId !in devices) runCatching{api.disconnectFromDevice(info.deviceId)}
            }
            override fun deviceDisconnected(info:PolarDeviceInfo)=ui{
                if(info.deviceId in devices || service.pendingId==info.deviceId){
                    drop(info.deviceId,false)
                    service.lost(info.deviceId)
                }
            }
            override fun bleSdkFeatureReady(identifier:String,feature:PolarBleSdkFeature)=ui{ready(identifier,feature)}
            override fun batteryLevelReceived(identifier:String,level:Int)=ui{devices[identifier]?.battery=level}
            override fun disInformationReceived(identifier:String,uuid:UUID,value:String)=ui{
                if(uuid.toString().startsWith("00002a26"))devices[identifier]?.firmware=value
            }
        })
    }

    private fun ready(id:String,feature:PolarBleSdkFeature){
        val s=devices[id]?:return
        when(feature){
            FEATURE_HR -> {
                s.available.add("HR")
                if(!s.name.contains("OH1",true) && !s.name.contains("Verity",true))
                    s.available.addAll(listOf("RR","HRV"))
                s.selected.retainAll(s.available)
                sync(s)
            }
            FEATURE_POLAR_ONLINE_STREAMING -> discover(s)
            FEATURE_POLAR_SDK_MODE -> {
                sdkReady.add(id)
                tasks.add(api.isSDKModeEnabled(id).subscribe({on->ui{s.sdk=on}},{}))
            }
            else -> Unit
        }
    }
    private fun discover(s:Sensor){
        tasks.add(api.getAvailableOnlineStreamDataTypes(s.id).subscribe({types->ui{
            if(devices[s.id]===s){
                types.map{if(it==Kind.MAGNETOMETER)"MAG" else it.name}.filter{it in Frame.raw}.forEach{s.available.add(it)}
                sync(s)
            }
        }},{ui{service.notice="Could not read additional channels. Check the connection."}}))
    }
    fun mode(s:Sensor,on:Boolean){
        if(s.id !in sdkReady){service.notice="SDK mode isn’t available on this sensor.";return}
        if(s.modePending)return
        s.modePending=true
        s.active.toList().filter{it in Frame.raw}.forEach{stop(s,it)}
        tasks.add((if(on)api.enableSDKMode(s.id) else api.disableSDKMode(s.id))
            .timeout(12,TimeUnit.SECONDS).subscribe({ui{
                if(devices[s.id]===s){
                    s.sdk=on;s.modePending=false;s.settings.clear()
                    overrides.keys.removeAll{it.first==s.id}
                    discover(s)
                }
            }},{ui{s.modePending=false;service.notice="The device could not switch SDK mode.";sync(s)}}))
    }

    fun search(){
        endScan()
        scan=api.searchForDevice().subscribe({d->ui{
            if(service.scanning && d.isConnectable && d.deviceId.isNotBlank() && d.deviceId !in devices)
                service.found[d.deviceId]="${d.name} · ${d.rssi} dBm"
        }},{ui{service.stopScan();service.notice="Scan failed. Check Bluetooth and nearby-device permission."}})
    }
    fun endScan(){scan?.dispose();scan=null}
    fun connect(id:String){api.connectToDevice(id)}
    fun drop(id:String,request:Boolean=true){
        subs.keys.filter{it.first==id}.forEach{subs.remove(it)?.dispose()}
        overrides.keys.removeAll{it.first==id}
        sdkReady.remove(id)
        if(request)runCatching{api.disconnectFromDevice(id)}
    }
    fun finish(){
        closed=true;endScan();tasks.dispose()
        subs.values.forEach{it.dispose()};subs.clear()
        runCatching{api.shutDown()}
        handler.removeCallbacksAndMessages(null)
    }
    private fun kind(key:String)=if(key=="MAG") Kind.MAGNETOMETER else Kind.valueOf(key)
    private fun pref(s:Sensor,key:String,t:Setting)="${s.id}_${s.sdk}_${key}_$t"
    private fun choices(s:Sensor,key:String,settings:PolarSensorSetting):Map<Setting,Int>{
        val use=overrides[s.id to key]
        return settings.settings.filterValues{it.isNotEmpty()}.mapValues{(t,options)->
            val wanted=use?.get(t)?:prefs.getInt(pref(s,key,t),-1)
            if(wanted in options)wanted else if(t==Setting.SAMPLE_RATE && !service.highRate) options.minOrNull()!! else options.maxOrNull()!!
        }
    }
    fun options(s:Sensor,key:String,show:(Map<String,List<Int>>,Map<String,Int>)->Unit){
        if(key !in s.available || key !in Frame.raw || key=="PPI")return
        val type=kind(key)
        tasks.add(api.requestFullStreamSettings(s.id,type).onErrorResumeNext{api.requestStreamSettings(s.id,type)}
            .timeout(8,TimeUnit.SECONDS).subscribe({options->ui{
                if(devices[s.id]===s){
                    val all=options.settings.filterValues{it.isNotEmpty()}.mapKeys{it.key.name}.mapValues{it.value.sorted()}
                    if(all.isEmpty())service.notice="No adjustable settings on this sensor."
                    else show(all,choices(s,key,options).mapKeys{it.key.name})
                }
            }},{ui{service.notice="Could not get channel settings. Pause that channel and retry."}}))
    }
    fun configure(s:Sensor,key:String,picked:Map<String,Int>,remember:Boolean){
        val custom=picked.mapKeys{Setting.valueOf(it.key)}
        overrides[s.id to key]=custom
        val edit=prefs.edit()
        for(t in Setting.values()){
            val value=custom[t]
            if(remember && value!=null)edit.putInt(pref(s,key,t),value) else edit.remove(pref(s,key,t))
        }
        edit.apply()
        stop(s,key);s.settings[key]=describe(custom)
        handler.postDelayed({if(!closed)sync(s)},500)
    }
    fun ratesChanged(){
        devices.values.forEach{s->
            s.active.toList().filter{it in Frame.raw && it!="PPI"}.forEach{stop(s,it)}
            handler.postDelayed({if(!closed)sync(s)},500)
        }
    }
    private fun describe(config:Map<Setting,Int>)=config.entries.joinToString(" · "){(t,v)->
        when(t){Setting.SAMPLE_RATE->"$v Hz";Setting.RESOLUTION->"$v bit";Setting.CHANNELS->"$v ch";else->"±$v"}
    }

    fun sync(s:Sensor){
        if(devices[s.id]!==s || s.modePending)return
        val requested=s.selected.intersect(s.available).map{if(it=="RR"||it=="HRV")"HR" else it}.toSet()
        subs.keys.filter{it.first==s.id && it.second !in requested}.forEach{stop(s,it.second)}
        for(k in requested)if(!subs.containsKey(s.id to k))start(s,k)
    }
    private fun stop(s:Sensor,k:String){
        subs.remove(s.id to k)?.dispose()
        s.active.remove(k)
        if(k=="HR")s.active.removeAll(setOf("RR","HRV"))
    }
    private fun start(s:Sensor,k:String){
        val slot=s.id to k
        val sub=SerialDisposable()
        subs[slot]=sub
        fun failed()=ui{
            if(subs[slot]===sub){
                stop(s,k)
                s.selected.remove(k)
                if(k=="HR")s.selected.removeAll(setOf("RR","HRV"))
                service.streamFailed(s,k)
            }
        }
        try{
            val data=when(k){
                "HR" -> api.startHrStreaming(s.id).map{d->d.samples.map{r->
                    Frame.hr(r.hr,r.rrsMs,r.correctedHr,r.ppgQuality,r.contactStatus,r.contactStatusSupported,r.rrAvailable)
                }}
                "PPI" -> api.startPpiStreaming(s.id).map{d->d.samples.map{Frame.ppi(it)}}
                else -> api.requestStreamSettings(s.id,kind(k)).observeOn(AndroidSchedulers.mainThread()).flatMapPublisher{options->
                    val selected=choices(s,k,options)
                    ui{if(subs[slot]===sub)s.settings[k]=describe(selected)}
                    raw(s.id,k,PolarSensorSetting(selected))
                }
            }
            sub.set(data.subscribe({frames->
                val host=System.currentTimeMillis();val stamp=android.os.SystemClock.elapsedRealtime()
                ui{if(subs[slot]===sub && frames.isNotEmpty()){
                    s.active.add(k)
                    service.receive(s,frames,host,stamp)
                }}
            },{failed()},{failed()}))
        }catch(e:Exception){failed()}
    }
    private fun raw(id:String,k:String,opts:PolarSensorSetting):Flowable<List<Frame>> = when(k){
        "ECG" -> api.startEcgStreaming(id,opts).map{d->d.samples.map{Frame.ecg(it)}}
        "PPG" -> api.startPpgStreaming(id,opts).map{d->d.samples.filter{it.channelSamples.isNotEmpty()}.map{Frame.optical(it.timeStamp,it.channelSamples)}}
        "ACC" -> api.startAccStreaming(id,opts).map{d->d.samples.map{Frame.axes(k,it.timeStamp,it.x,it.y,it.z)}}
        "GYRO" -> api.startGyroStreaming(id,opts).map{d->d.samples.map{Frame.axes(k,it.timeStamp,it.x,it.y,it.z)}}
        "MAG" -> api.startMagnetometerStreaming(id,opts).map{d->d.samples.map{Frame.axes(k,it.timeStamp,it.x,it.y,it.z)}}
        else -> Flowable.error(IllegalArgumentException("Unknown stream"))
    }
}
