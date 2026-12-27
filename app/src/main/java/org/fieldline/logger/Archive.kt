package org.fieldline.logger

import java.io.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.*
import java.util.zip.*

object Archive {
    val label: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss", Locale.ROOT).withZone(ZoneOffset.UTC)
    fun safe(text:String):String{
        val value=text.replace(Regex("[;\\p{Cntrl}]")," ").trim().take(180)
        return if(value.firstOrNull() in listOf('=','+','-','@')) "'$value" else value
    }
    fun folder(root:File,key:String):File {
        require(key.matches(Regex("FL_[0-9]{13}_[a-f0-9]{8}(_demo)?")))
        return File(root,key).also{require(it.isDirectory && it.canonicalFile.parentFile==root.canonicalFile)}
    }
    fun list(root:File,exclude:String?=null):Map<String,String> {
        val out=linkedMapOf<String,String>()
        for(dir in root.listFiles().orEmpty().filter{it.isDirectory && it.name!=exclude}.sortedByDescending{it.name}){
            runCatching {
                val key=dir.name
                folder(root,key)
                val prefix=if(key.endsWith("_demo")) "Demo · " else ""
                val stamp=label.format(Instant.ofEpochMilli(key.substring(3,16).toLong()))
                val summary=File(dir,"summary.txt")
                val info=if(summary.isFile) summary.bufferedReader().use{it.readLine()} else "Interrupted · check files"
                val size=dir.listFiles().orEmpty().sumOf{it.length()}
                out[key]="$prefix$stamp UTC · $info · ${(size+1023)/1024} KiB"
            }
        }
        return out
    }
    fun zip(dir:File,dest:OutputStream){
        ZipOutputStream(BufferedOutputStream(dest)).use{zip->
            for(f in dir.listFiles().orEmpty().filter{it.isFile}.sortedBy{it.name}){
                require(f.canonicalFile.parentFile==dir.canonicalFile)
                zip.putNextEntry(ZipEntry(f.name))
                f.inputStream().use{it.copyTo(zip)}
                zip.closeEntry()
            }
        }
    }
}

/** All I/O for a recording is ordered on the recorder's single worker. */
class Recording(root:File, val started:Long, val synthetic:Boolean, metadata:String) {
    val key="FL_${started}_${UUID.randomUUID().toString().take(8)}"+if(synthetic)"_demo" else ""
    val dir=File(root,key)
    private val open=linkedMapOf<String,BufferedWriter>()
    private var flushed=0L
    private var count=0L
    private var rrRows=0L
    private var failed=false
    private val columns="host_unix_ms;elapsed_ms;sensor_ns;"

    init{
        check(dir.mkdirs()){"Unable to create private recording"}
        File(dir,"session.txt").writeText("""
            Fieldline 1.0 review
            Source: ${if(synthetic) "SYNTHETIC DEMO" else "Polar BLE SDK 6.5.0"}
            Host start UTC: ${Instant.ofEpochMilli(started)}
            Host time is packet receipt. Elapsed time uses Android elapsedRealtime.
            Sensor ns is the original device field. Zero or empty can mean unavailable.
            Device epoch where supported is 2000-01-01. Synchronization is unverified.
            RR start is the sum of earlier whole-ms durations in that segment only.
            HRV is RMSSD over up to 60 consecutive RR values, without artifact filtering.
            Each device has its own files. Suffixes D1, D2, etc. refer only to this session.
        """.trimIndent()+"\n"+metadata+"\n")
    }

    private fun writer(name:String,header:String):BufferedWriter=open.getOrPut(name){
        File(dir,name).bufferedWriter().also{it.appendLine(header)}
    }
    fun packet(slot:String,host:Long,elapsed:Long,frames:List<Frame>){
        check(!failed)
        try{
            for(f in frames){
                val name="${slot}_${f.key}.csv"
                writer(name,columns+Frame.headers.getValue(f.key)).apply{
                    append(host.toString());append(';');append(elapsed.toString());append(';')
                    append(f.sensorNs);append(';');appendLine(f.payload())
                }
                if(f.key=="RR")rrRows++
                count++
            }
            if(elapsed-flushed>=1000){open.values.forEach{it.flush()};flushed=elapsed}
        }catch(e:Exception){failed=true;throw e}
    }
    fun event(t:Long,elapsed:Long,type:String,label:String){
        try{writer("events.csv","host_unix_ms;elapsed_ms;event;label").apply{
            appendLine("$t;$elapsed;$type;${Archive.safe(label)}")
            flush()
        }}catch(e:Exception){failed=true;throw e}
    }
    fun close(duration:Long,reason:String,expected:Long):String {
        open.values.forEach{try{it.close()}catch(e:IOException){failed=true}}
        check(!failed && count==expected){"File write interrupted. Review partial files."}
        var verified=0L
        var rows=0L
        for(name in open.keys.filter{it.endsWith("_RR.csv")}){
            var segment=0
            var next=0L
            File(dir,name).bufferedReader().use{reader->
                check(reader.readLine()==columns+Frame.headers.getValue("RR"))
                reader.forEachLine{line->
                    val fields=line.split(';')
                    check(fields.size==6)
                    val current=fields[4].toInt()
                    if(current!=segment){check(current>segment);segment=current;next=0L}
                    else verified++
                    check(fields[5].toLong()==next){"RR timing discrepancy"}
                    val interval=fields[3].toLong()
                    check(interval>0)
                    next=Math.addExact(next,interval)
                    rows++
                }
            }
        }
        check(rows==rrRows)
        val time=String.format(Locale.ROOT,"%d:%02d:%02d",duration/3600000,duration/60000%60,duration/1000%60)
        val note=if(verified==0L) "No RR steps to check" else "$verified RR steps verified on disk"
        val summary="$time · $count rows\n$reason\n$note\n"
        val tmp=File(dir,"summary.tmp")
        tmp.writeText(summary)
        check(tmp.renameTo(File(dir,"summary.txt")))
        return note
    }
}
