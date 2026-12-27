package org.fieldline.logger

import org.fieldline.rr.RrClock
import java.util.ArrayDeque
import kotlin.math.*

class Trace(private val capacity:Int=800) {
    private val values=FloatArray(capacity)
    private var n=0
    fun push(y:Float){values[n%capacity]=y; n++; if(n==Int.MAX_VALUE)n=capacity+n%capacity}
    fun copy():FloatArray {
        val len=min(n,capacity)
        return FloatArray(len){values[(n-len+it)%capacity]}
    }
}

/** Per-device derived signals. Never mix intervals across a loss or another device. */
class Intervals {
    var segment=1; private set
    var nextNs=0L; private set
    var checked=0L; private set
    var broken=false; private set
    private var lastPacket=-1L
    private val window=ArrayDeque<Int>()
    private var prior=-1L
    private var priorRR=0
    fun gap(){
        broken=true
        segment++
        nextNs=0; prior=-1; priorRR=0; window.clear();lastPacket=-1
    }
    fun accept(rr:Int,received:Long):List<Frame>{
        if(rr<=0){gap();return emptyList()}
        if(lastPacket>=0 && (received<lastPacket || received-lastPacket>10_000)) gap()
        lastPacket=received
        val start=nextNs/1_000_000L
        if(prior>=0){
            check(start-prior==priorRR.toLong())
            checked++
        }
        nextNs=RrClock.advanceNanos(nextNs,rr)
        prior=start;priorRR=rr
        window.addLast(rr)
        if(window.size>60)window.removeFirst()
        val out=mutableListOf(Frame("RR",rr.toFloat(),listOf(rr,segment,start)))
        if(window.size>1){
            var prev=-1
            var squares=0.0
            for(v in window){
                if(prev>=0) squares+=(v.toDouble()-prev).pow(2)
                prev=v
            }
            val rmssd=sqrt(squares/(window.size-1))
            out.add(Frame("HRV",rmssd.toFloat(),listOf(rmssd,window.size,segment)))
        }
        return out
    }
}

class Sensor(val id:String,val name:String) {
    var battery=-1
    var firmware=""
    var sdk=false
    var modePending=false
    val available=linkedSetOf<String>()
    val selected=linkedSetOf("HR","RR","HRV")
    val active=linkedSetOf<String>()
    val settings=linkedMapOf<String,String>()
    val history=linkedMapOf<String,Trace>()
    val last=linkedMapOf<String,Frame>()
    var intervals=Intervals()
    var lastSeen=-1L
    fun remember(f:Frame){
        last[f.key]=f
        history.getOrPut(f.key){Trace(if(f.key in setOf("HR","RR","HRV","PPI")) 120 else 900)}.push(f.y)
    }
    fun clear(){
        history.clear();last.clear();intervals=Intervals();lastSeen=-1
    }
}

/** Deterministic exercise of the exact acquisition path without a sensor. */
class Synthetic {
    private var beat=0
    private var nextBeat=0L
    private var cursor=0L
    fun tick(milliseconds:Long):List<Frame>{
        val frames=ArrayList<Frame>()
        val until=min(milliseconds,cursor+500)
        val intervals=intArrayOf(820,800,837,812,776,806,2147,2148,867,824,790,852,802,774,832,861,790,803,2300,811)
        while(cursor<=until){
            if(cursor>=nextBeat){
                val rr=intervals[beat++%intervals.size]
                nextBeat+=rr
                frames.add(Frame.hr((60000.0/rr).roundToInt(),listOf(rr),contact=true,supported=true))
                frames.add(Frame("PPI",rr.toFloat(),listOf(rr,3,60000/rr,0,1,1),(cursor*1000000).toString()))
            }
            val t=cursor/1000.0
            val ns=cursor*1_000_000
            val p=(nextBeat-cursor).toDouble()
            val voltage=(970*exp(-((p-55)/15).pow(2))-270*exp(-((p-28)/17).pow(2))+175*exp(-((p-470)/75).pow(2))+18*sin(t*4)).roundToInt()
            frames.add(Frame("ECG",voltage.toFloat(),listOf(voltage),ns.toString()))
            if(cursor%40L==0L){
                frames.add(Frame.axes("ACC",ns,(68*sin(t*2)).toInt(),(72*cos(t)).toInt(),(983+55*cos(t*5)).toInt()))
                frames.add(Frame.axes("GYRO",ns,12*sin(t),4*cos(t),sin(t*8)))
                frames.add(Frame.axes("MAG",ns,.26+.02*cos(t*1.3),.15+.01*sin(t),-.36))
                val v=3200+(280*sin(t*7)+70*sin(t*14)).roundToInt()
                frames.add(Frame.optical(ns,listOf(v,v+17,v-81,185)))
            }
            cursor+=10
        }
        return frames
    }
}
