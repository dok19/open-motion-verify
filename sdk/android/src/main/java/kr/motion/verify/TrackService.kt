package kr.motion.verify

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.hardware.*
import android.location.*
import android.os.*
import org.json.*
import java.util.concurrent.Executors
import kotlin.math.*

fun capabilities(c:Context):JSONObject {
 val sm=c.getSystemService(SensorManager::class.java)
 val loc=c.getSystemService(LocationManager::class.java)
 return JSONObject().apply {
  for((name,type) in mapOf("pressure" to 6,"steps" to 19,"detector" to 18,"accel" to 1,"gyro" to 4))put(name,sm.getDefaultSensor(type)!=null)
  put("gps",loc.allProviders.contains("gps"))
  put("health",Build.VERSION.SDK_INT>=34 && c.getSystemService(android.health.connect.HealthConnectManager::class.java)!=null)
 }
}
fun Metrics.json()=JSONObject().apply{
 put("id",id);put("sport",sport.name);put("elapsed",elapsed);put("distance",distance);put("validDistance",validDistance)
 put("up",up);put("down",down);put("validUp",validUp);put("altitude",altitude);put("msl",msl);put("steps",steps)
 put("pace",pace);put("avgPace",avgPace);put("speed",speed);put("grade",grade);put("status",status.name)
 put("type",type.name);put("confidence",confidence);put("reason",reason)
}
fun Segment.json()=JSONObject().apply{
 val w=input
 put("t",w.seconds);put("d",distance);put("gain",rise);put("a",w.accuracy);put("z",w.gpsZ);put("va",w.verticalAccuracy)
 put("p",w.pressure);put("steps",w.steps);put("rms",w.rms);put("beats",w.peaks);put("gyro",w.gyro)
 put("msl",w.msl);put("ar",w.ar);put("mock",w.mock);put("speed",w.reportedSpeed);put("status",decision.status.name);put("kind",decision.type.name)
}
@SuppressLint("MissingPermission")
class TrackService:Service(),SensorEventListener,LocationListener{
 companion object {
  var current:TrackService?=null
  internal var waiting:AndroidMotion?=null
  fun command(c:Context,op:String,body:String="{}"){
   val i=Intent(c,TrackService::class.java).setAction(op).putExtra("config",body)
   if(op=="start")c.startForegroundService(i) else current?.handle(op)
  }
 }
 var engine=Fusion()
  private set
 private var owner:AndroidMotion?=null
 private val handler=Handler(Looper.getMainLooper())
 private val worker=Executors.newSingleThreadExecutor()
 private val sm by lazy{getSystemService(SensorManager::class.java)}
 private val lm by lazy{getSystemService(LocationManager::class.java)}
 private var last:Location?=null
 private var fix:Location?=null
 private var t0=0L
 private var began=0L
 private var base:Int?=null
 private var counter:Int?=null
 private var hasDetector=false
 private var hits=0
 private var peaks=0
 private var peakAt=0L
 private var high=false
 private var paused=false
 private var stopped=false
 private var sum=0.0;private var n=0
 private var gyr=0.0;private var gn=0
 private val pressures=ArrayDeque<Double>()
 private var pressureAt=0L
 private var config=JSONObject()
 private var sampleIndex=0
 private val observations=JSONArray()
 private var summitCatalog:SummitCatalog?=null
 private var account:String?=null
 private val timer=object:Runnable{
  override fun run(){if(stopped)return
   if(!paused)collect()
   handler.postDelayed(this,if(engine.getSessionMetrics().sport==Sport.RUNNING)3000L else 8000L)
  }
 }
 override fun onBind(i:Intent?)=null
 override fun onStartCommand(i:Intent?,flags:Int,id:Int):Int{
  if(i?.action!="start"){handle(i?.action?:"stop");return START_NOT_STICKY}
  if(current!=null)return START_NOT_STICKY
  config=JSONObject(i.getStringExtra("config")?:"{}")
  val sport=Sport.valueOf(config.optString("sport","HIKING"))
  if (waiting == null) { stopSelf(); return START_NOT_STICKY }
  val manager=getSystemService(NotificationManager::class.java)
  manager.createNotificationChannel(NotificationChannel("motion","Activity recording",NotificationManager.IMPORTANCE_LOW))
  val finish=PendingIntent.getService(this,2,Intent(this,TrackService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
  val open=packageManager.getLaunchIntentForPackage(packageName)?.let{PendingIntent.getActivity(this,1,it,PendingIntent.FLAG_IMMUTABLE)}
  val label=applicationInfo.loadLabel(packageManager)
  val exercise=when(sport){Sport.RUNNING->"running";Sport.WALKING->"walking";Sport.CYCLING->"cycling";Sport.HIKING->"hiking"}
  val notification=Notification.Builder(this,"motion").setSmallIcon(android.R.drawable.ic_menu_mylocation)
   .setContentTitle("$label · Recording $exercise")
   .setContentText("Activity sensor summary is recorded").setContentIntent(open).setOngoing(true)
   .addAction(Notification.Action.Builder(null,"Stop recording",finish).build()).build()
  owner=waiting
  try{startForeground(110,notification)}catch(e:RuntimeException){owner?.failed();stopSelf();return START_NOT_STICKY}
  current=this;began=System.currentTimeMillis()
  engine=owner?.claim(config.optString("client"))?:Fusion().apply{startSession(sport)}
  account=owner?.account
  summitCatalog=owner?.summits?.takeIf{sport==Sport.HIKING}
  reset()
  for(type in listOf(Sensor.TYPE_STEP_COUNTER,Sensor.TYPE_STEP_DETECTOR,Sensor.TYPE_PRESSURE,Sensor.TYPE_ACCELEROMETER,Sensor.TYPE_GYROSCOPE)){
   val sensor=sm.getDefaultSensor(type)?:continue
   val ok=runCatching{sm.registerListener(this,sensor,SensorManager.SENSOR_DELAY_GAME)}.getOrDefault(false)
   if(type==Sensor.TYPE_STEP_DETECTOR)hasDetector=ok
  }
  runCatching{lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,1800L,0f,this)}
  handler.postDelayed(timer,3000)
  owner?.onReady?.invoke()
  return START_NOT_STICKY
 }
 override fun onLocationChanged(l:Location){
  if(paused||stopped||!l.hasAccuracy()||SystemClock.elapsedRealtime()-l.elapsedRealtimeNanos/1000000 !in 0..5000)return
  val old=fix
  if(old!=null && (l.elapsedRealtimeNanos<=old.elapsedRealtimeNanos || l.elapsedRealtimeNanos-old.elapsedRealtimeNanos<800000000 && l.accuracy>old.accuracy))return
  fix=Location(l)
  if(Build.VERSION.SDK_INT>=34 && l.hasAltitude() && !l.hasMslAltitude()){
   worker.execute {runCatching{
    val converted=Location(l)
    android.location.altitude.AltitudeConverter().addMslAltitudeToLocation(applicationContext,converted)
    handler.post{if(fix?.elapsedRealtimeNanos==l.elapsedRealtimeNanos)fix=converted}
   }}
  }
 }
 @Deprecated("legacy") override fun onStatusChanged(p:String?,s:Int,e:Bundle?){}
 override fun onProviderDisabled(p:String){}
 override fun onProviderEnabled(p:String){}
 override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int){}
 override fun onSensorChanged(e:SensorEvent){
  if(stopped)return
  val a=e.values
  if(e.sensor.type==Sensor.TYPE_STEP_COUNTER){counter=a[0].toInt();if(base==null)base=counter}
  if(paused)return
  fun norm()=sqrt((a[0]*a[0]+a[1]*a[1]+a[2]*a[2]).toDouble())
  when(e.sensor.type){
   Sensor.TYPE_STEP_DETECTOR->hits++
   Sensor.TYPE_PRESSURE->{pressures.addLast(a[0].toDouble());if(pressures.size>25)pressures.removeFirst();pressureAt=SystemClock.elapsedRealtime()}
   Sensor.TYPE_ACCELEROMETER->{
    val dyn=norm()-SensorManager.GRAVITY_EARTH
    n++;sum+=dyn*dyn
    if(!high && dyn>1.0 && e.timestamp-peakAt>230000000){peaks++;peakAt=e.timestamp;high=true}
    if(dyn<.15)high=false
   }
   Sensor.TYPE_GYROSCOPE->{gyr+=norm().pow(2);gn++}
  }
 }
 private fun reset(){n=0;gn=0;sum=0.0;gyr=0.0;peaks=0;hits=0;base=counter;t0=SystemClock.elapsedRealtime()}
 private fun collect(){
  val now=SystemClock.elapsedRealtime()
  val dt=(now-t0)/1000.0
  if(dt<2)return
  val l=fix?.takeIf{now-it.elapsedRealtimeNanos/1000000<=4500}
  val prev=last
  val d=if(l!=null && prev!=null && l.elapsedRealtimeNanos>prev.elapsedRealtimeNanos)l.distanceTo(prev).toDouble() else null
  val steps=if(hasDetector)hits else counter?.let{v->base?.let{(v-it).coerceAtLeast(0)}}
  val msl=Build.VERSION.SDK_INT>=34 && l!=null && l.hasMslAltitude() && l.hasMslAltitudeAccuracy()
  val z=if(msl && Build.VERSION.SDK_INT>=34)l!!.mslAltitudeMeters else l?.takeIf{it.hasAltitude()}?.altitude
  val va=if(msl && Build.VERSION.SDK_INT>=34)l!!.mslAltitudeAccuracyMeters.toDouble() else l?.takeIf{it.hasVerticalAccuracy()}?.verticalAccuracyMeters?.toDouble()
  val w=Window(dt,d,l?.accuracy?.toDouble(),z,va,pressures.sorted().getOrNull(pressures.size/2)?.takeIf{now-pressureAt<4000},steps,
   if(n>10)sqrt(sum/n) else null,if(n>10)peaks else null,if(gn>10)sqrt(gyr/gn) else null,null,
   l?.isFromMockProvider==true,l?.let{owner?.trail?.matches(it.latitude,it.longitude,it.accuracy.toDouble())},l?.takeIf{it.hasSpeed()}?.speed?.toDouble(),msl)
  val m=engine.accept(w)
  val peaks = summitCatalog
  if (peaks != null && l != null && m.status == Status.VERIFIED && msl && z != null && va != null &&
      l.accuracy <= peaks.horizontalAccuracy && va <= peaks.verticalAccuracy) {
   val closest = peaks.points.map { peak ->
    val distance = FloatArray(1)
    Location.distanceBetween(l.latitude, l.longitude, peak.latitude, peak.longitude, distance)
    peak to distance[0].toDouble()
   }.filter { (peak, distance) ->
    distance <= peaks.visitRadius && abs(z - peak.height) < peaks.visitTolerance
   }.minByOrNull { it.second }
   closest?.let { (peak, distance) ->
    observations.put(JSONObject().put("index", sampleIndex).put("at", System.currentTimeMillis())
     .put("peak", peak.id).put("distance", distance))
   }
  }
  sampleIndex++
  last=l?.takeIf{it.accuracy<=25 && !w.mock && m.type!=Kind.JUMP}
  reset()
  if (m.elapsed >= 14_400 || sampleIndex >= 12_999) handle("stop", collectFinal = false)
 }
 private fun complete() {
  val summary = engine.stopSession()
  val subject = account
  val completion = owner?.onEvidence
  if (subject == null) return
  val body = JSONObject()
   .put("version", 1)
   .put("id", summary.metrics.id)
   .put("account", subject)
   .put("sport", summary.metrics.sport.name)
   .put("began", began)
   .put("endedAt", System.currentTimeMillis())
   .put("elapsed", summary.metrics.elapsed)
   .put("segments", JSONArray(summary.segments.map { it.json() }))
  if (observations.length() > 0) body.put("observations", observations)
  worker.execute {
   val result = runCatching { EvidenceOutbox(applicationContext).record(body) }
   handler.post { completion?.invoke(result) }
  }
 }

 fun handle(op:String, collectFinal:Boolean=true) {
  if (stopped) return
  when (op) {
   "pause" -> if (!paused) { engine.pauseSession(); paused = true }
   "resume" -> if (paused) {
    fix = null
    last = null
    reset()
    engine.resumeSession()
    paused = false
   }
   "stop" -> {
    stopped = true
    if (!paused && collectFinal) collect()
    complete()
    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
   }
  }
 }
 override fun onDestroy(){
  handler.removeCallbacks(timer);sm.unregisterListener(this);lm.removeUpdates(this)
  owner?.finished();if(current===this)current=null
  worker.shutdown();super.onDestroy()
 }
}
