package org.fieldline.logger

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.net.Uri
import android.os.*
import android.provider.DocumentsContract
import java.io.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class RecorderService:Service(){
    inner class Local:Binder(){val service get()=this@RecorderService}
    private val binder=Local()
    private val main=Handler(Looper.getMainLooper())
    private val writer=Executors.newSingleThreadExecutor()
    private val pending=AtomicInteger()
    private val refresh=Executors.newSingleThreadExecutor()
    private val prefs by lazy{getSharedPreferences("preferences",MODE_PRIVATE)}
    internal var source:PolarSource?=null
    private var tone:ToneGenerator?=null
    private var wake:PowerManager.WakeLock?=null
    private var foreground=false
    val root get()=File(filesDir,"sessions")
    var sessions=emptyMap<String,String>()
        private set
    val devices=linkedMapOf<String,Sensor>()
    val found=linkedMapOf<String,String>()
    var scanning=false
    var pendingId=""
    var notice=""
    var focus=""
    val sensor get()=devices[focus]
    var highRate=false
    var keepOn=false
    var beep=false
    var saveData=true
    var folder=""
    var clientId=""
    var mqtt:Forwarder?=null
    var recording=false
        private set
    var saving=false
        private set
    val busy get()=recording||saving
    private var demo:Synthetic?=null
    val synthetic get()=demo!=null
    private var demoStart=0L
    private var start=0L
    private var lastDuration=0L
    private var rows=0L
    private var markers=0
    private var marker:String?=null
    private var slots=emptyMap<String,String>()
    private var file:Recording?=null
    private var activeKey:String?=null
    private var scanId=0
    private var sessionId=0
    private var ended=false
    private var finalCheck=""
    private var reviewFailed=false
    

    override fun onBind(i:Intent):IBinder=binder
    override fun onCreate(){
        super.onCreate()
        folder=prefs.getString("folder","").orEmpty()
        keepOn=prefs.getBoolean("screen",false)
        highRate=prefs.getBoolean("high",false)
        beep=prefs.getBoolean("beep",false)
        reload()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("sensor","Sensor connection",NotificationManager.IMPORTANCE_LOW))
    }
    fun preferences(){
        prefs.edit().putString("folder",folder).putBoolean("screen",keepOn).putBoolean("high",highRate)
            .putBoolean("beep",beep).apply()
    }
    fun reload(){
        val ignore=activeKey
        if(ended)return
        refresh.execute{
            val list=Archive.list(root,ignore)
            main.post{if(!ended)sessions=list.filterKeys{it!=activeKey}}
        }
    }
    override fun onStartCommand(i:Intent?,flags:Int,id:Int):Int{
        if(i?.action=="stop"){
            if(recording)stop("Stopped from notification") else if(!saving)disconnectAll()
        }
        return START_NOT_STICKY
    }
    private fun notification(){
        if(!foreground)return
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
        val stop=PendingIntent.getService(this,1,Intent(this,RecorderService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
        val label=when{saving->"Checking saved files";recording->"Recording sensor data";else->"Sensor preview"}
        val n=Notification.Builder(this,"sensor").setSmallIcon(UiIcon.notification(this))
            .setContentTitle("Fieldline").setContentText(label).setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(true)
            .addAction(Notification.Action.Builder(null,if(recording)"Stop recording" else "Disconnect",stop).build()).build()
        if(Build.VERSION.SDK_INT>=29) startForeground(61,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        else startForeground(61,n)
    }
    private fun startLive(){
        if(!foreground){
            startService(Intent(this,RecorderService::class.java))
            foreground=true
            try{notification()}catch(e:Exception){endLive();throw e}
        }
    }
    private fun endLive(){
        if(foreground){
            foreground=false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }
    fun visible(on:Boolean){
        if(!on)stopScan()
    }
    fun scan(){
        if(scanning){stopScan();return}
        if(busy||synthetic||pendingId.isNotBlank())return
        try{
            notice="";found.clear()
            val ble=source?:PolarSource(this,this).also{source=it}
            scanning=true;ble.search()
            val token=++scanId
            main.postDelayed({if(scanId==token && scanning){
                stopScan();if(found.isEmpty())notice="No sensors found. Wake the sensor and scan again."
            }},18000)
        }catch(e:Exception){stopScan();notice="Bluetooth unavailable. Check permissions and Bluetooth."}
    }
    fun stopScan(){scanId++;scanning=false;source?.endScan()}
    fun connect(id:String){
        if(busy||synthetic||pendingId.isNotEmpty()||id !in found||id in devices)return
        stopScan();pendingId=id
        try{
            startLive()
            source!!.connect(id)
            main.postDelayed({if(pendingId==id){source?.drop(id);lost(id)}},22000)
        }catch(e:Exception){lost(id)}
    }
    fun connected(s:Sensor){
        pendingId="";found.remove(s.id);focus=s.id;devices[s.id]=s;notice=""
        if(!busy)resetSummary()
    }
    private fun resetSummary(){lastDuration=0;rows=0;markers=0;finalCheck="";reviewFailed=false}
    fun lost(id:String){
        if(recording)stop("Interrupted · sensor disconnected")
        if(id==pendingId)pendingId=""
        devices.remove(id)
        if(focus==id)focus=devices.keys.firstOrNull().orEmpty()
        notice="A sensor disconnected. Reconnect to start a new segment."
        endIfIdle()
    }
    fun streamFailed(s:Sensor,k:String){
        if(recording)stop("Interrupted · $k ended on ${slots[s.id]}")
        notice="$k stopped. Check sensor support and try a lower sample rate."
    }
    fun radioOff(){
        if(synthetic)return
        if(recording)stop("Interrupted · Bluetooth off")
        disconnectAll()
        notice="Bluetooth is off. Turn it on and scan again."
    }
    private fun endIfIdle(){if(devices.isEmpty() && !busy && pendingId.isEmpty())endLive()}
    fun disconnect(){
        if(busy)return
        val id=pendingId.ifBlank{focus}
        if(synthetic){demo=null;main.removeCallbacks(simulate)} else source?.drop(id)
        if(id==pendingId)pendingId=""
        devices.remove(id)
        focus=devices.keys.firstOrNull().orEmpty()
        notice=""
        endIfIdle()
    }
    private fun disconnectAll(){
        stopScan()
        if(pendingId.isNotEmpty())source?.drop(pendingId)
        devices.keys.toList().forEach{source?.drop(it)}
        devices.clear();focus="";pendingId=""
        endIfIdle()
    }
    fun simulate(){
        if(busy || devices.isNotEmpty() || pendingId.isNotEmpty())return
        stopScan();found.clear()
        source?.finish();source=null
        demo=Synthetic()
        val s=Sensor("DEMO","Synthetic replay")
        s.available.addAll(ScreenState.STREAMS)
        s.selected.addAll(listOf("ECG","ACC"))
        s.active.addAll(s.selected)
        for(k in Frame.raw)s.settings[k]=when(k){"PPI"->"Simulated";"ECG"->"100 Hz · demo";else->"25 Hz · demo"}
        connected(s)
        demoStart=SystemClock.elapsedRealtime()
        simulate.run()
    }
    private val simulate=object:Runnable{
        override fun run(){
            val feed=demo?:return
            val s=sensor?:return
            val now=SystemClock.elapsedRealtime()
            receive(s,feed.tick(now-demoStart),System.currentTimeMillis(),now)
            main.postDelayed(this,100)
        }
    }
    fun toggle(k:String){
        val s=sensor?:return
        if(busy||k !in s.available)return
        if(!s.selected.remove(k))s.selected.add(k)
        if(k=="RR"||k=="HRV")s.intervals=Intervals()
        s.history.remove(k);s.last.remove(k);s.active.remove(k)
        if(synthetic){s.active.clear();s.active.addAll(s.selected)}else source?.sync(s)
    }

    fun receive(s:Sensor,frames:List<Frame>,host:Long,stamp:Long){
        if(devices[s.id]!==s || (recording && stamp<start))return
        val out=ArrayList<Frame>(frames.size)
        fun push(f:Frame){
            if(f.key !in s.selected || f.key !in s.available)return
            s.active.add(f.key);s.remember(f);out.add(f)
        }
        for(f in frames){
            push(f)
            if(f.key=="HR"){
                if("RR" in s.selected || "HRV" in s.selected){
                    for(ms in f.rr)for(derived in s.intervals.accept(ms,stamp))push(derived)
                }
                if(beep && s.id==focus && (f.rr.isNotEmpty()||f.y>0))runCatching{
                    val player=tone?:ToneGenerator(AudioManager.STREAM_MUSIC,35).also{tone=it}
                    player.startTone(ToneGenerator.TONE_PROP_BEEP,60)
                }
            }
        }
        if(out.isEmpty())return
        s.lastSeen=stamp
        if(!recording)return
        if(!saveData && mqtt?.connected!=true){stop("Forwarding interrupted");return}
        val slot=slots[s.id]?:return
        val elapsed=stamp-start
        if(saveData && pending.get()>256){stop("Interrupted · storage could not keep up");return}
        rows+=out.size
        if(saveData)write{it.packet(slot,host,elapsed,out)}
        mqtt?.enqueue(slot,host,elapsed,out,synthetic)
    }

    private fun write(block:(Recording)->Unit){
        val token=sessionId
        pending.incrementAndGet()
        writer.execute{
            try{file?.let(block)}catch(e:Exception){
                main.post{if(token==sessionId && recording)stop("Interrupted · storage error")}
            }finally{pending.decrementAndGet()}
        }
    }
    fun begin(){
        if(busy || pendingId.isNotBlank() || devices.isEmpty())return
        if(!saveData && mqtt?.connected!=true){notice="Enable local saving or connect a broker before recording.";return}
        if(devices.values.any{it.selected.intersect(it.active).isEmpty() || it.modePending}){
            notice="Wait for data from each sensor or select a live channel.";return
        }
        stopScan()
        slots=devices.keys.mapIndexed{i,k->k to "D${i+1}"}.toMap()
        val meta=devices.values.joinToString("\n"){s->
            "${slots[s.id]} · ${s.name.substringBefore(s.id).trim()} · ${s.selected.joinToString()} · ${s.settings} · SDK mode ${s.sdk}"
        }
        val host=System.currentTimeMillis()
        val simulated=synthetic
        val token=++sessionId
        resetSummary();notice=""
        devices.values.forEach{it.clear()}
        recording=true;start=SystemClock.elapsedRealtime()
        if(!simulated){
            wake=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Fieldline:record")
                .also{it.acquire(12*60*60*1000L)}
        }
        if(saveData)writer.execute{
            try{
                file=Recording(root,host,simulated,meta)
                val key=file!!.key
                main.post{if(sessionId==token)activeKey=key}
            }catch(e:Exception){
                main.post{if(sessionId==token && recording)stop("Could not create recording")}
            }
        }
        notification()
    }
    fun mark(text:String){
        if(!recording)return
        val label=marker?:Archive.safe(text).ifBlank{"Event ${markers+1}"}
        val event=if(marker==null)"START" else "END"
        if(marker==null){marker=label;markers++}else marker=null
        val host=System.currentTimeMillis();val elapsed=SystemClock.elapsedRealtime()-start
        if(saveData)write{it.event(host,elapsed,event,label)}
        else notice="Event is visible for this session only. Local saving is off."
    }
    fun stop(reason:String="Stopped by user"){
        if(!recording)return
        if(marker!=null)mark("")
        lastDuration=SystemClock.elapsedRealtime()-start
        recording=false
        if(wake?.isHeld==true)wake?.release()
        wake=null
        if(!saveData){
            notice="Stopped · local saving was off. No local recording."
            notification();endIfIdle();return
        }
        val expected=rows;val duration=lastDuration;val tree=folder
        saving=true;notification()
        writer.execute{
            val result=runCatching{
                val current=file?:error("Missing file")
                val check=current.close(duration,reason,expected)
                val copy=if(tree.isEmpty())"" else runCatching{
                    copyToTree(current,Uri.parse(tree));" · ZIP copied"
                }.getOrElse{" · folder copy failed, use Export"}
                check to (if(reason=="Stopped by user") "Saved$copy" else "$reason · saved$copy")
            }
            file=null
            main.post{
                saving=false;activeKey=null
                reviewFailed=result.isFailure
                finalCheck=result.getOrNull()?.first?:"File check failed · recording incomplete"
                notice=result.getOrNull()?.second?:"Recording incomplete. Inspect any partial files in Sessions."
                if(!ended){reload();notification();endIfIdle()}
            }
        }
    }
    private fun copyToTree(recording:Recording,tree:Uri){
        val dir=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
        val dest=DocumentsContract.createDocument(contentResolver,dir,"application/zip",recording.key+".zip")?:error("Destination unavailable")
        Archive.zip(recording.dir,contentResolver.openOutputStream(dest)?:error("Folder unavailable"))
    }
    fun snapshot():ScreenState {
        val now=SystemClock.elapsedRealtime()
        val out=ScreenState()
        val s=sensor
        out.scanning=scanning;out.connecting=pendingId.isNotEmpty()
        out.connected=s!=null;out.demo=synthetic
        out.saving=saving;out.recording=recording
        out.status=when{saving->"Checking files";recording->"Recording";out.connecting->"Connecting";scanning->"Searching nearby";s!=null->"Connected";else->"Ready to connect"}
        out.notice=notice;out.nearby.putAll(found);out.sessions.putAll(sessions)
        out.highRate=highRate;out.keepScreenOn=keepOn;out.beep=beep;out.saveData=saveData
        out.markerOpen=marker!=null;out.markers=markers
        if(folder.isNotEmpty())out.folder="Auto-copy ZIP · "+Uri.parse(folder).lastPathSegment.orEmpty().substringAfterLast(':')
        out.elapsed=if(recording)now-start else lastDuration
        out.rows=rows
        out.clientId=clientId
        mqtt?.let{out.mqtt=it.state;out.forward=true;out.host=it.host;out.port=it.port;out.user=it.user;out.topic=it.topic}
        for((id,d) in devices){
            out.sensors[id]=d.name+if(d.battery>=0)" · ${d.battery}%" else ""
            out.byDevice[id]=d.history.mapValues{it.value.copy()}
        }
        if(s!=null){
            out.deviceId=s.id;out.device=s.name;out.firmware=s.firmware;out.battery=s.battery
            out.available.addAll(s.available);out.selected.addAll(s.selected.intersect(s.available))
            out.active.addAll(s.active.intersect(s.selected));out.settings.putAll(s.settings)
            out.plots.putAll(out.byDevice.getValue(s.id));out.values.putAll(s.last.mapValues{it.value.readout()})
            s.last["HR"]?.let{sample->
                if("PPG" in s.available && !synthetic)out.values["QUALITY"]=sample.fields[2].toString()
                if(sample.fields[4].toInt()!=0)out.values["CONTACT"]=if(sample.fields[3].toInt()==1)"Detected" else "Not detected"
            }
            out.hr=s.last["HR"]?.y?.toInt()?:-1;out.rr=s.last["RR"]?.y?.toInt()?:-1
            out.sdkMode=s.sdk
            out.waiting=s.lastSeen<0 || now-s.lastSeen>10000
            out.checked=s.intervals.checked
            out.clockWarning=reviewFailed || s.intervals.broken
            out.clock=when {
                saving->"Reading back RR files"
                !recording && finalCheck.isNotBlank()->finalCheck
                out.clockWarning->"RR gap · started a new segment"
                s.selected.intersect(s.available).none{it=="RR"||it=="HRV"}->"RR timing off"
                out.checked>0->"${out.checked} RR steps match"
                else->"Waiting for RR intervals"
            }
        }
        return out
    }
    override fun onTaskRemoved(rootIntent:Intent?){
        if(!busy)disconnectAll()
        super.onTaskRemoved(rootIntent)
    }
    override fun onDestroy(){
        ended=true
        if(recording)stop("Interrupted · service stopped")
        main.removeCallbacksAndMessages(null)
        source?.finish();tone?.release();mqtt?.close()
        writer.shutdown();refresh.shutdown()
        super.onDestroy()
    }
}
