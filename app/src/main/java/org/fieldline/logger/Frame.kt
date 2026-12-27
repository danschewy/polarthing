package org.fieldline.logger

import com.polar.sdk.api.model.*
import java.util.Locale
import kotlin.math.*

/** A single sensor sample. Device nanoseconds and host receipt clocks stay distinct. */
data class Frame(val key: String, val y: Float, val fields: List<Number>,
                 val sensorNs: String = "", val rr: List<Int> = emptyList()) {
    companion object {
        val raw = setOf("ECG","ACC","PPG","PPI","GYRO","MAG")
        val headers = mapOf(
            "HR" to "bpm;corrected_bpm;ppg_quality;contact;contact_supported;rr_available;rr_ms_list",
            "RR" to "rr_ms;segment;inferred_start_ms",
            "HRV" to "rmssd_ms;window_intervals;segment",
            "ECG" to "voltage_uv;bioz;status",
            "ACC" to "x_mg;y_mg;z_mg",
            "MAG" to "x_gauss;y_gauss;z_gauss",
            "GYRO" to "x_deg_s;y_deg_s;z_deg_s",
            "PPG" to "channel_count;raw_channels",
            "PPI" to "ppi_ms;error_ms;bpm;blocked;contact;contact_supported"
        )
        val units = mapOf("HR" to "bpm","RR" to "ms","HRV" to "ms","PPI" to "ms","ECG" to "µV","ACC" to "mg","MAG" to "G","GYRO" to "°/s","PPG" to "raw")
        fun bit(b:Boolean) = if (b) 1 else 0
        fun hr(bpm:Int, rr:List<Int>, corrected:Int=0, quality:Int=0, contact:Boolean=false, supported:Boolean=false, available:Boolean=rr.isNotEmpty()) =
            Frame("HR",bpm.toFloat(),listOf(bpm,corrected,quality,bit(contact),bit(supported),bit(available)),rr=rr)
        fun axes(k:String,t:Long,x:Number,y:Number,z:Number) = Frame(k,
            sqrt(x.toFloat().pow(2)+y.toFloat().pow(2)+z.toFloat().pow(2)),listOf(x,y,z),t.toString())
        fun optical(t:Long,values:List<Int>) = Frame("PPG", values.first().toFloat(), listOf(values.size)+values,t.toString())
        fun ppi(s:PolarPpiData.PolarPpiSample)=Frame("PPI",s.ppi.toFloat(),listOf(s.ppi,s.errorEstimate,s.hr,
            bit(s.blockerBit),bit(s.skinContactStatus),bit(s.skinContactSupported)),s.timeStamp.toString())
        fun ecg(s:PolarEcgDataSample):Frame = when(s) {
            is EcgSample -> Frame("ECG",s.voltage.toFloat(),listOf(s.voltage),s.timeStamp.toString())
            is FecgSample -> Frame("ECG",s.ecg.toFloat(),listOf(s.ecg,s.bioz,s.status.toInt()),s.timeStamp.toString())
        }
    }

    fun payload():String = when(key){
        "HR" -> fields.joinToString(";")+";"+rr.joinToString(",")
        "PPG" -> fields[0].toString()+";"+fields.drop(1).joinToString(",")
        "ECG" -> fields.joinToString(";")+if(fields.size==1) ";;" else ""
        else -> fields.joinToString(";")
    }

    fun readout():String {
        val value = if(key in setOf("HRV","MAG","GYRO")) String.format(Locale.US,"%.2f",y) else y.roundToInt().toString()
        return "$value ${units[key]}"
    }
}
