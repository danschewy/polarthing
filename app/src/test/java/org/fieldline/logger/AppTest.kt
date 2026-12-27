package org.fieldline.logger

import android.app.*
import android.content.*
import android.graphics.*
import android.os.Looper
import android.view.*
import android.widget.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*
import org.json.JSONObject
import java.io.*
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w408dp-h864dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppTest {
    private val loop get()=shadowOf(Looper.getMainLooper())
    private fun advance(ms:Long){loop.idleFor(Duration.ofMillis(ms))}
    private fun all(v:View):List<TextView>{
        if(v.visibility!=View.VISIBLE)return emptyList()
        if(v is TextView)return listOf(v)
        if(v !is ViewGroup)return emptyList()
        return (0 until v.childCount).flatMap{all(v.getChildAt(it))}
    }
    private fun tap(a:Activity,label:String){
        val nodes=all(a.findViewById(android.R.id.content))
        val found=nodes.firstOrNull{it.text.toString()==label && it.isClickable}
        if(found==null)error("Missing $label among "+nodes.map{it.text.toString().take(32)})
        assertTrue(found.isEnabled)
        assertTrue(found.performClick())
        advance(360)
    }
    private fun shot(a:Activity,name:String,w:Int=816,h:Int=1728){
        val root=a.findViewById<View>(android.R.id.content)
        root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
        root.layout(0,0,w,h)
        val bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        System.getProperty("screens")?.let{dir->
            File(dir,"$name.png").outputStream().use{assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,it))}
        }
        bmp.recycle()
    }
    private fun scenario(name:String,w:Int,h:Int,full:Boolean){
        val app=RuntimeEnvironment.getApplication()
        val ctrl=Robolectric.buildService(RecorderService::class.java).create()
        val svc=ctrl.get()
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app,RecorderService::class.java),svc.onBind(Intent()))
        Robolectric.buildActivity(MainActivity::class.java).setup().use{activity->
            val a=activity.get()
            advance(1500)
            shot(a,name+"-home",w,h)
            tap(a,"Start demonstration")
            advance(1600)
            shot(a,name+"-preview",w,h)
            assertTrue(svc.synthetic)
            tap(a,"Start recording")
            assertTrue(svc.recording)
            advance(3500)
            tap(a,"Marker")
            assertTrue(svc.snapshot().markerOpen)
            advance(5200)
            shot(a,name+"-live",w,h)
            tap(a,"End marker")
            tap(a,"Stop")
            assertFalse(svc.recording)
            val deadline=System.nanoTime()+10_000_000_000L
            while((svc.saving || svc.sessions.isEmpty())&&System.nanoTime()<deadline){Thread.sleep(25);advance(100)}
            assertFalse(svc.saving)
            val saved=Archive.folder(svc.root,svc.sessions.keys.first())
            assertTrue(File(saved,"events.csv").readLines().size==3)
            assertTrue(File(saved,"D1_RR.csv").readText().contains(";2148;"))
            assertTrue(File(saved,"summary.txt").readText().contains("verified on disk"))
            assertTrue(File(saved,"session.txt").readText().contains("SYNTHETIC"))
            if(full){
                advance(500)
                tap(a,"Sessions")
                shot(a,name+"-sessions",w,h)
                tap(a,"Settings")
                shot(a,name+"-settings",w,h)
                tap(a,"Measure")
                tap(a,"End demonstration")
                assertFalse(svc.synthetic)
            }
        }
        ctrl.destroy()
    }
    @Test fun vertical()=scenario("phone",816,1728,true)
    @Test @Config(qualifiers="w864dp-h408dp-land-night-xhdpi")
    fun landscape()=scenario("landscape",1728,816,true)
    @Test @Config(qualifiers="w320dp-h640dp-xhdpi")
    fun compact()=scenario("compact",640,1280,false)

    @Test fun packetAndViewer(){
        val text=Forwarder.packet("review","D1",10L,2L,"HR",listOf(Frame.hr(64,listOf(2148,811))),true)
        val json=JSONObject(text)
        assertTrue(json.getBoolean("synthetic"))
        assertEquals("2148,811",json.getJSONArray("samples").getJSONObject(0).getJSONArray("values").getString(6))
        assertThrows(IllegalArgumentException::class.java){Forwarder("bad/host",8883,"test","","","")}
        assertThrows(IllegalArgumentException::class.java){Forwarder("localhost",8883,"#","","","")}
        val f=FilePreview.read("a;b\n1;2\n3;5\n".byteInputStream())
        assertEquals(2,f.rows.size)
        assertThrows(IllegalArgumentException::class.java){FilePreview.read(byteArrayOf(0,1,2).inputStream())}
    }
}
