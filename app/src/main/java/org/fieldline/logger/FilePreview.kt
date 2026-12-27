package org.fieldline.logger

import android.app.*
import android.view.*
import android.widget.*
import java.io.InputStream

/** Bounded plain-text preview, no URI execution, spreadsheet features or clock inference. */
object FilePreview {
    data class Data(val header:List<String>,val rows:List<List<String>>,val truncated:Boolean)
    fun read(input:InputStream):Data{
        input.buffered().use{stream->
            val bytes=ByteArray(2*1024*1024)
            var n=0
            while(n<bytes.size){
                val read=stream.read(bytes,n,bytes.size-n)
                if(read<0)break
                n+=read
            }
            val capped=stream.read()!=-1
            val body=String(bytes,0,n,Charsets.UTF_8).removePrefix("\uFEFF")
            require('\u0000' !in body)
            val lines=body.lineSequence().filter{it.isNotBlank()}.take(10002).toList()
            require(lines.size>=2 && lines.first().length<1024)
            val delimiter=if(';' in lines.first())';' else ','
            val heading=lines.first().split(delimiter)
            require(heading.size in 2..40)
            val rows=lines.drop(1).take(10000).mapNotNull{line->
                if(line.length<=4096)line.split(delimiter,limit=heading.size+1).takeIf{it.size==heading.size} else null
            }
            require(rows.isNotEmpty())
            return Data(heading,rows,capped||lines.size>10001)
        }
    }
    fun show(a:Activity,d:Data){
        val theme=UiTheme(a)
        val stack=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL;setPadding(32,26,32,28);setBackgroundColor(theme.sheet)}
        val channels=d.header.indices.filter{i->d.rows.take(200).any{it[i].substringBefore(',').toFloatOrNull()?.isFinite()==true}}
        stack.addView(theme.small("${d.rows.size} readable rows"+if(d.truncated)" · partial preview" else ""))
        if(channels.isNotEmpty()){
            val choose=Spinner(a)
            choose.adapter=ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,channels.map{d.header[it]})
            val plot=UiPlot(a,theme)
            stack.addView(choose)
            stack.addView(plot,LinearLayout.LayoutParams(-1,theme.dp(188f)))
            stack.addView(theme.small("By row · first value for lists · missing values skipped"))
            choose.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
                override fun onNothingSelected(parent:AdapterView<*>?){}
                override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){
                    val k=channels[position]
                    val values=d.rows.mapNotNull{it[k].substringBefore(',').toFloatOrNull()?.takeIf{v->v.isFinite()&&kotlin.math.abs(v)<1e30f}}
                    plot.show(d.header[k],"",listOf(values.toFloatArray()),listOf(theme.sum))
                }
            }
            val skip=setOf("host_unix_ms","elapsed_ms","sensor_ns","channel_count")
            choose.setSelection(channels.indexOfFirst{d.header[it] !in skip}.coerceAtLeast(0))
        }
        stack.addView(theme.small("First ${minOf(d.rows.size,40)} rows"),theme.wide(18f))
        val table=TextView(a).apply{
            setTextColor(theme.ink);setTextSize(13f);typeface=android.graphics.Typeface.MONOSPACE
            text=(listOf(d.header)+d.rows.take(40)).joinToString("\n"){it.joinToString("   "){v->v.take(68)}}
        }
        stack.addView(HorizontalScrollView(a).apply{addView(table)})
        AlertDialog.Builder(a).setTitle("File preview").setView(ScrollView(a).apply{addView(stack)})
            .setPositiveButton("Done",null).show()
    }
}
