package org.fieldline.logger

import org.eclipse.paho.client.mqttv3.*
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.*
import java.util.UUID
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HttpsURLConnection

/** Opt-in MQTT 3.1.1. Never queue data for later delivery to a different broker. */
class Forwarder(val host:String,val port:Int,val topic:String,val user:String,client:String,password:String) {
    val id=client.ifBlank{"fl-"+UUID.randomUUID().toString().take(16)}
    @Volatile private var mqtt:MqttClient?=null
    private val worker=ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,ArrayBlockingQueue(128))
    private val dropped=AtomicLong()
    @Volatile private var closed=false
    @Volatile private var status="Connecting"
    val connected:Boolean get()=!closed && mqtt?.isConnected==true
    val state:String get()=status+if(dropped.get()>0)" · ${dropped.get()} packets unsent" else ""
    init {
        require(host.matches(Regex("[A-Za-z0-9][A-Za-z0-9.-]{0,252}")) && port in 1..65535)
        require(topic.matches(Regex("[a-zA-Z0-9_/-]{1,160}")) && !topic.endsWith('/'))
        require(id.matches(Regex("[a-zA-Z0-9._-]{1,64}")))
        require(password.isEmpty()||user.isNotBlank())
        val secret=password.toCharArray()
        worker.execute{
            try{
                val connection=MqttClient("ssl://$host:$port",id,MemoryPersistence())
                mqtt=connection
                connection.setCallback(object:MqttCallback {
                    override fun connectionLost(t:Throwable?){status="Disconnected · reconnect in settings"}
                    override fun deliveryComplete(token:IMqttDeliveryToken?){}
                    override fun messageArrived(t:String?,m:MqttMessage?){}
                })
                val config=MqttConnectOptions().apply{
                    isCleanSession=true
                    mqttVersion=MqttConnectOptions.MQTT_VERSION_3_1_1
                    connectionTimeout=8
                    keepAliveInterval=30
                    isHttpsHostnameVerificationEnabled=true
                    sslHostnameVerifier=HttpsURLConnection.getDefaultHostnameVerifier()
                    if(user.isNotBlank())userName=user
                    if(secret.isNotEmpty())this.password=secret
                }
                connection.timeToWait=12000
                if(!closed)connection.connect(config)
                status="Connected · TLS"
            }catch(e:Exception){status="Connection failed · check TLS and login"}
            finally{secret.fill('\u0000')}
        }
    }

    fun enqueue(slot:String,hostMs:Long,elapsed:Long,frames:List<Frame>,demo:Boolean){
        if(!connected){dropped.incrementAndGet();return}
        try{
            worker.execute{
                if(!closed)try{
                    for((key,group) in frames.groupBy{it.key}){
                        val payload=packet(id,slot,hostMs,elapsed,key,group,demo)
                        mqtt!!.publish("$topic/${key.lowercase()}",payload.toByteArray(),0,false)
                    }
                }catch(e:Exception){dropped.incrementAndGet()}
            }
        }catch(e:RejectedExecutionException){dropped.incrementAndGet()}
    }
    fun close(){
        if(closed)return
        closed=true
        worker.queue.clear()
        worker.execute{
            val conn=mqtt?:return@execute
            runCatching{if(conn.isConnected)conn.disconnect(1500)}
            runCatching{conn.close(true)}
        }
        worker.shutdown()
    }
    companion object {
        fun packet(id:String,slot:String,hostMs:Long,elapsed:Long,key:String,frames:List<Frame>,demo:Boolean):String {
            val samples=JSONArray()
            for(f in frames) samples.put(JSONObject().put("sensor_ns",f.sensorNs).put("values",f.payload().split(";").let{JSONArray(it)}))
            return JSONObject().put("clientId",id).put("sensor",slot).put("synthetic",demo)
                .put("host_unix_ms",hostMs).put("elapsed_ms",elapsed).put("stream",key)
                .put("columns",JSONArray(Frame.headers.getValue(key).split(";"))).put("samples",samples).toString()
        }
    }
}
