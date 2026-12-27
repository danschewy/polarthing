package org.fieldline.logger

import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.*
import java.util.zip.ZipInputStream
import org.fieldline.rr.RrClock

class RecordingTest{
    @get:Rule val folder=TemporaryFolder()
    @Test fun timingAndSegments(){
        val clock=Intervals()
        val rr=listOf(2147,2148,850,4295,6443,800)
        val rows=rr.map{clock.accept(it,9).first().fields[2].toLong()}
        assertEquals(listOf(0L,2147L,4295L,5145L,9440L,15883L),rows)
        assertEquals(5L,clock.checked)
        assertEquals(0L,clock.accept(400,20000L).first().fields[2])
        assertTrue(clock.broken)
        assertEquals(2,clock.segment)
        assertTrue(clock.accept(-1,20001).isEmpty())
        assertEquals(3,clock.segment)
        var acc=0L
        for(i in 1..65535)acc=RrClock.advanceNanos(acc,i)
        assertEquals(65535L*65536/2*1_000_000L,acc)
        assertThrows(ArithmeticException::class.java){RrClock.advanceNanos(Long.MAX_VALUE,1000)}
    }
    @Test fun variability(){
        val c=Intervals()
        assertEquals(1,c.accept(800,1).size)
        assertEquals(20f,c.accept(820,2).last().y,0f)
        assertEquals(20f,c.accept(800,3).last().y,0f)
        repeat(70){c.accept(800,4)}
        val v=c.accept(800,5).last()
        assertEquals(0f,v.y,0f)
        assertEquals(60,v.fields[1])
    }
    @Test fun independentFilesForEachSensor(){
        val root=folder.root
        val t=1700000000000L
        val rec=Recording(root,t,true,"test")
        val c=Intervals()
        val data=listOf(2147,2148,850).flatMap{c.accept(it,1)}
        rec.packet("D1",t,1,data)
        rec.packet("D2",t,1,Intervals().accept(825,2))
        rec.event(t,2,"START","=1;\nunsafe")
        val note=rec.close(6000,"test",6)
        assertEquals("2 RR steps verified on disk",note)
        assertTrue(File(rec.dir,"events.csv").readLines().last().endsWith("'=1  unsafe"))
        assertTrue(File(rec.dir,"D1_RR.csv").readLines().last().endsWith(";850;1;4295"))
        assertTrue(File(rec.dir,"D2_RR.csv").readLines().last().endsWith(";825;1;0"))
        assertTrue(Archive.list(root).containsKey(rec.key))
        assertThrows(IllegalArgumentException::class.java){Archive.folder(root,"../bad")}
        val buf=ByteArrayOutputStream()
        Archive.zip(rec.dir,buf)
        ZipInputStream(ByteArrayInputStream(buf.toByteArray())).use{z->
            val names=generateSequence{z.nextEntry?.name}.toSet()
            assertEquals(setOf("events.csv","D1_RR.csv","D1_HRV.csv","D2_RR.csv","session.txt","summary.txt"),names)
        }
    }
    @Test fun incompleteSessionIsNeverMarkedVerified(){
        val rec=Recording(folder.root,1700000000000L,true,"")
        rec.packet("D1",9,4,listOf(Frame("RR",850f,listOf(850,1,0)),Frame("RR",800f,listOf(800,1,400))))
        assertThrows(IllegalStateException::class.java){rec.close(5000,"test",2)}
        assertFalse(File(rec.dir,"summary.txt").isFile)
        assertTrue(Archive.list(folder.root)[rec.key]!!.contains("Interrupted"))
    }
    @Test fun fullDemo(){
        val f=Synthetic()
        val clock=Intervals()
        val rows=mutableListOf<Frame>()
        for(i in 0..250)for(frame in f.tick(i*100L)){
            rows.add(frame)
            for(rr in frame.rr)rows.addAll(clock.accept(rr,i*100L))
        }
        assertEquals(ScreenState.STREAMS.toSet(),rows.map{it.key}.toSet())
        rows.forEach{assertEquals(it.key,Frame.headers.getValue(it.key).split(';').size,it.payload().split(';').size)}
        assertTrue(rows.filter{it.key=="RR"}.any{it.y==2148f})
        assertEquals(2501,rows.count{it.key=="ECG"})
        assertEquals(626,rows.count{it.key=="ACC"})
    }
}
