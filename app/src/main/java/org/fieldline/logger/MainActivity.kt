package org.fieldline.logger

import android.Manifest
import android.app.*
import android.content.*
import android.net.Uri
import android.os.*
import android.content.pm.PackageManager
import android.provider.DocumentsContract
import android.view.*
import android.widget.*
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.content.FileProvider
import java.io.*
import java.util.concurrent.Executors

class MainActivity:Activity() {
    private lateinit var screen:LoggerScreen
    private val handler=Handler(Looper.getMainLooper())
    private var service:RecorderService?=null
    private var bound=false
    private var pendingExport=""
    private var selectedDevice=""
    private var visible=false
    private val files=Executors.newSingleThreadExecutor()

    private val connection=object:ServiceConnection {
        override fun onServiceConnected(name:ComponentName,binder:IBinder){
            service=(binder as RecorderService.Local).service
            service?.visible(visible)
            render()
        }
        override fun onServiceDisconnected(name:ComponentName){
            service=null
            screen.update(ScreenState().apply{notice="Sensor service stopped. Check partial files."})
        }
    }
    private val tick=object:Runnable{
        override fun run(){render();if(visible)handler.postDelayed(this,320)}
    }
    private fun render(){
        val s=service?:return
        screen.update(s.snapshot())
        if(s.keepOn)window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        pendingExport=state?.getString("export").orEmpty()
        selectedDevice=state?.getString("sensor").orEmpty()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        screen=LoggerScreen(this,Actions())
        val box=object:FrameLayout(this){
            private val paint=Paint()
            override fun onDraw(canvas:Canvas){
                canvas.drawColor(screen.topColor())
                paint.color=screen.bottomColor()
                canvas.drawRect(0f,(height-paddingBottom).toFloat(),width.toFloat(),height.toFloat(),paint)
            }
        }
        box.setWillNotDraw(false)
        box.addView(screen.root(),FrameLayout.LayoutParams(-1,-1))
        if(Build.VERSION.SDK_INT>=30)window.setDecorFitsSystemWindows(false)
        else window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        window.statusBarColor=0;window.navigationBarColor=0
        box.setOnApplyWindowInsetsListener{v,i->
            if(Build.VERSION.SDK_INT>=30){
                val p=i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(p.left,p.top,p.right,p.bottom)
            }else v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,i.systemWindowInsetRight,i.systemWindowInsetBottom)
            i
        }
        setContentView(box)
        if(!UiTheme.night(this)){
            if(Build.VERSION.SDK_INT>=30)window.insetsController?.setSystemBarsAppearance(
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
            else window.decorView.systemUiVisibility=window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        if(Build.VERSION.SDK_INT>=33){
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT){
                if(!screen.back())moveTaskToBack(true)
            }
        }
        screen.update(ScreenState())
        bound=bindService(Intent(this,RecorderService::class.java),connection,BIND_AUTO_CREATE)
    }
    override fun onStart(){super.onStart();visible=true;service?.visible(true);tick.run()}
    override fun onStop(){visible=false;handler.removeCallbacks(tick);service?.visible(false);super.onStop()}
    override fun onDestroy(){
        if(bound)unbindService(connection)
        service=null;files.shutdown()
        super.onDestroy()
    }
    override fun onSaveInstanceState(out:Bundle){super.onSaveInstanceState(out);out.putString("export",pendingExport);out.putString("sensor",selectedDevice)}
    override fun onBackPressed(){if(!screen.back())super.onBackPressed()}
    private fun message(text:String){service?.notice=text;render()}
    private fun toast(text:String)=Toast.makeText(this,text,Toast.LENGTH_LONG).show()
    private fun confirm(title:String,description:String,button:String,ok:()->Unit){
        AlertDialog.Builder(this).setTitle(title).setMessage(description).setNegativeButton("Cancel",null)
            .setPositiveButton(button){_,_->ok();render()}.show()
    }
    private fun requestScan(){
        val needed=if(Build.VERSION.SDK_INT>=31)listOf(Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT)
            else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if(needed.any{checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED}){
            val explanation=if(Build.VERSION.SDK_INT>=31)"Allow nearby devices so Fieldline can find and connect to your sensors."
                else "Android requires location permission and location services for a Bluetooth scan. Fieldline does not read your coordinates."
            confirm("Find nearby sensors",explanation,"Continue"){requestPermissions(needed.toTypedArray(),10)}
        }else service?.scan()
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,results:IntArray){
        super.onRequestPermissionsResult(code,permissions,results)
        if(code==10){
            if(results.isNotEmpty() && results.all{it==PackageManager.PERMISSION_GRANTED})service?.scan()
            else message("Scan permission denied. Allow access in Android Settings or try the demo.")
        }
        if(code==11){service?.connect(selectedDevice);selectedDevice=""}
    }
    private fun pick(i:Intent,request:Int){
        try{startActivityForResult(i,request)}catch(e:Exception){toast("No compatible app found.")}
    }
    private fun options(key:String,all:Map<String,List<Int>>,current:Map<String,Int>,sensor:Sensor){
        if(!visible||isFinishing || isDestroyed || service?.sensor!==sensor || service?.busy!=false)return
        val form=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(44,18,44,18)}
        val fields=all.mapValues{(k,items)->
            form.addView(TextView(this).apply{text=when(k){"SAMPLE_RATE"->"Sample rate (Hz)";"RESOLUTION"->"Resolution (bits)";"CHANNELS"->"Channels";else->"Range"}})
            Spinner(this).also{sp->
                sp.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,items)
                sp.setSelection(items.indexOf(current[k]).coerceAtLeast(0))
                form.addView(sp)
            }
        }
        val remember=CheckBox(this).apply{text="Remember for this sensor"}
        form.addView(remember)
        AlertDialog.Builder(this).setTitle("$key settings").setView(ScrollView(this).apply{addView(form)})
            .setPositiveButton("Apply"){_,_->
                val srv=service
                if(srv!=null && srv.sensor===sensor && !srv.busy)
                    srv.source?.configure(sensor,key,fields.mapValues{it.value.selectedItem as Int},remember.isChecked)
            }.setNegativeButton("Cancel",null).show()
    }
    private fun task(label:String,work:()->Unit){
        files.execute{
            try{work()}catch(e:Exception){
                runOnUiThread{if(!isDestroyed)toast("$label failed. Check access and free space.")}
            }
        }
    }
    override fun onActivityResult(code:Int,result:Int,data:Intent?){
        super.onActivityResult(code,result,data)
        if(result!=RESULT_OK || data==null)return
        val uri=data.data?:return
        if(uri.scheme!="content")return
        when(code){
            12->try{
                val flags=Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                contentResolver.takePersistableUriPermission(uri,flags)
                service?.let{it.folder=uri.toString();it.preferences()}
                toast("A ZIP copy will be saved here after each recording.")
            }catch(e:Exception){toast("Could not keep access to that folder.")}
            13->{
                val key=pendingExport
                task("Export"){
                    val dir=Archive.folder(File(filesDir,"sessions"),key)
                    Archive.zip(dir,contentResolver.openOutputStream(uri,"wt")?:error("Missing destination"))
                    runOnUiThread{toast("ZIP saved.")}
                }
            }
            14->task("Open file"){
                val view=FilePreview.read(contentResolver.openInputStream(uri)?:error("Missing file"))
                runOnUiThread{if(!isDestroyed && !isFinishing)FilePreview.show(this,view)}
            }
        }
    }
    private fun showFolder(s:RecorderService){
        if(s.folder.isEmpty()){screen.showSessions();return}
        try{
            val tree=Uri.parse(s.folder)
            val doc=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(doc,DocumentsContract.Document.MIME_TYPE_DIR)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }catch(e:Exception){screen.showSessions();toast("Use Android Files to open the selected copy folder.")}
    }
    private fun shareSession(s:RecorderService,key:String){
        task("Sharing"){
            val dir=Archive.folder(s.root,key)
            val cache=File(cacheDir,"exports").apply{mkdirs()}
            cache.listFiles().orEmpty().filter{it.lastModified()<System.currentTimeMillis()-86400000}.forEach{it.delete()}
            val zip=File(cache,"$key.zip")
            Archive.zip(dir,zip.outputStream())
            val uri=FileProvider.getUriForFile(this,"$packageName.exports",zip)
            runOnUiThread{
                if(!isFinishing && !isDestroyed){
                    val send=Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM,uri)
                        .apply { clipData=ClipData.newRawUri("Recording",uri) }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching{startActivity(Intent.createChooser(send,"Share recording ZIP"))}
                        .onFailure{toast("No compatible app found.")}
                }
            }
        }
    }
    private fun reviewSession(s:RecorderService,key:String){
        task("Review"){
            val dir=Archive.folder(s.root,key)
            val data=dir.listFiles().orEmpty().filter{it.isFile&&it.extension=="csv"}.sortedBy{it.name}
            val summary=listOf("summary.txt","session.txt").map{File(dir,it)}.filter{it.isFile}.joinToString("\n"){it.readText()}
            runOnUiThread{
                if(!isDestroyed && !isFinishing){
                    val list=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(40,18,40,18)}
                    list.addView(TextView(this).apply{text=summary.ifBlank{"Incomplete recording"}})
                    data.forEach{f->list.addView(Button(this).apply{
                        text=f.name;isAllCaps=false
                        setOnClickListener{task("Open signal"){
                            val plot=FilePreview.read(f.inputStream())
                            runOnUiThread{if(!isDestroyed && !isFinishing)FilePreview.show(this@MainActivity,plot)}
                        }}
                    })}
                    AlertDialog.Builder(this).setTitle(if(key.endsWith("_demo"))"Synthetic recording" else "Saved recording")
                        .setView(ScrollView(this).apply{addView(list)}).setPositiveButton("Close",null).show()
                }
            }
        }
    }
    private inner class Actions:ScreenState.Actions {
        private fun apply(block:(RecorderService)->Unit){
            val srv=service?:return
            try{block(srv)}catch(e:Exception){srv.notice="Could not complete the action. Check device access."}
            render()
        }
        override fun scan()=requestScan()
        override fun connect(id:String)=apply{
            if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED &&
                !getPreferences(MODE_PRIVATE).getBoolean("asked",false)){
                selectedDevice=id
                getPreferences(MODE_PRIVATE).edit().putBoolean("asked",true).apply()
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),11)
            }else it.connect(id)
        }
        override fun demo()=apply{it.simulate()}
        override fun disconnect()=apply{it.disconnect()}
        override fun toggle(stream:String)=apply{it.toggle(stream)}
        override fun highRate(max:Boolean)=apply{if(!it.busy){it.highRate=max;it.preferences();it.source?.ratesChanged()}}
        override fun keepScreenOn(keep:Boolean)=apply{it.keepOn=keep;it.preferences()}
        override fun record()=apply{if(it.recording)it.stop() else it.begin()}
        override fun mark(label:String)=apply{it.mark(label)}
        override fun share(key:String)=apply{srv->
            confirm("Share recording?","The ZIP includes private signals, timestamps and event notes. Choose a trusted recipient.","Choose app"){shareSession(srv,key)}
        }
        override fun export(key:String)=apply{
            pendingExport=key
            pick(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE,"$key.zip"),13)
        }
        override fun remove(key:String)=apply{s->
            confirm("Delete local recording?","This permanently removes the private session and cached share copy. Exported copies stay where you saved them.","Delete"){
                task("Deletion"){
                    check(Archive.folder(s.root,key).deleteRecursively())
                    File(cacheDir,"exports/$key.zip").delete()
                    runOnUiThread{service?.reload()}
                }
            }
        }
        override fun review(key:String)=apply{reviewSession(it,key)}
        override fun checkRR(){startActivity(Intent(this@MainActivity,org.fieldline.rr.MainActivity::class.java))}
        override fun broker(enabled:Boolean,host:String,port:Int,topic:String,user:String,password:String)=apply{s->
            if(!enabled){
                s.mqtt?.close();s.mqtt=null
                if(s.recording&&!s.saveData)s.stop("Forwarding disabled")
            }else{
                confirm("Forward recording data?","When recording, send selected signals and times to $host:$port over MQTT/TLS. This includes any synthetic demonstration you record. Only continue if you control or trust this broker.","Connect"){
                    runCatching{Forwarder(host.trim(),port,topic.trim(),user,s.clientId,password)}.onSuccess{
                        s.mqtt?.close();s.mqtt=it
                    }.onFailure{toast("Check the broker host, topic, client ID and credentials.")}
                }
            }
        }
        override fun dismissNotice()=apply{it.notice=""}
        override fun focus(id:String)=apply{if(it.devices.containsKey(id))it.focus=id}
        override fun settings(stream:String)=apply{s->
            val d=s.sensor?:return@apply
            if(s.synthetic)toast("The demo uses fixed sample rates.")
            else if(!s.busy)s.source?.options(d,stream){all,current->options(stream,all,current,d)}
        }
        override fun beep(on:Boolean)=apply{it.beep=on;it.preferences()}
        override fun sdkMode(on:Boolean)=apply{s->
            val d=s.sensor?:return@apply
            if(s.synthetic)toast("SDK mode is available on supported physical sensors.")
            else if(!s.busy)s.source?.mode(d,on)
        }
        override fun saveData(on:Boolean)=apply{if(!it.busy)it.saveData=on}
        override fun chooseFolder()=apply{s->
            val chooser=Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            AlertDialog.Builder(this@MainActivity).setTitle("Where should copies go?")
                .setMessage("Each session stays in the app. A folder can also receive ZIP copies of private signals and times. A cloud folder may sync them.")
                .setPositiveButton("Choose folder"){_,_->pick(chooser,12)}
                .setNeutralButton("Private only"){_,_->s.folder="";s.preferences();render()}
                .setNegativeButton("Cancel",null).show()
        }
        override fun openFolder()=apply{showFolder(it)}
        override fun viewFile(){pick(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true),14)}
        override fun clientId(id:String)=apply{it.clientId=id.trim()}
        override fun exit()=apply{s->
            if(s.busy)toast("Finish and save the recording before exiting.")
            else{stopService(Intent(this@MainActivity,RecorderService::class.java));finishAndRemoveTask()}
        }
    }
}
