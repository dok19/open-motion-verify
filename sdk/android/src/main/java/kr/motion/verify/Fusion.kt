package kr.motion.verify

import kotlin.math.*
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

enum class Sport { RUNNING,WALKING,HIKING,CYCLING }
enum class Status { VERIFIED,PENDING,EXCLUDED,PAUSED }
enum class Kind { RUN,WALK,HIKE,STAIRS,FLAT,CAR,MOTORCYCLE,BICYCLE,ELEVATOR,ESCALATOR,CABLE_CAR,REST,POOR_GPS,JUMP,UNCERTAIN }
data class Policy(val speed:Double,val cadence:Double,val grade:Double,val official:Boolean) {
 companion object {
  fun forSport(s:Sport)=when(s){
   Sport.HIKING->Policy(3.6,.55,.75,true)
   Sport.RUNNING->Policy(8.0,1.6,.42,true)
   Sport.WALKING->Policy(2.8,.65,.4,false)
   Sport.CYCLING->Policy(15.0,0.0,.5,false)
  }
 }
}
data class Window(val seconds:Double,val meters:Double?,val accuracy:Double?,val gpsZ:Double?=null,
 val verticalAccuracy:Double?=null,val pressure:Double?=null,val steps:Int?=null,val rms:Double?=null,
 val peaks:Int?=null,val gyro:Double?=null,val ar:String?=null,val mock:Boolean=false,
 val onTrail:Boolean?=null,val reportedSpeed:Double?=null,val msl:Boolean=false)
data class Verdict(val type:Kind,val status:Status,val reason:String,val confidence:Int)
data class Segment(val end:Double,val input:Window,val distance:Double,val rise:Double,val decision:Verdict)
data class Metrics(val id:String,val sport:Sport,val elapsed:Double=0.0,val distance:Double=0.0,
 val validDistance:Double=0.0,val altitude:Double?=null,val up:Double=0.0,val down:Double=0.0,
 val validUp:Double=0.0,val steps:Int?=null,val pace:Double?=null,val avgPace:Double?=null,
 val speed:Double?=null,val grade:Double?=null,val status:Status=Status.PENDING,val type:Kind=Kind.UNCERTAIN,
 val confidence:Int=0,val reason:String="warming_up",val msl:Boolean=false)
data class Summary(val metrics:Metrics,val segments:List<Segment>)
fun interface ActivityModel { fun suggest(window:Window):Kind? }
interface MotionVerify {
 fun startSession(sport:Sport):String
 fun pauseSession()
 fun resumeSession()
 fun stopSession():Summary
 fun getSessionMetrics():Metrics
 fun subscribeMetrics(f:(Metrics)->Unit):AutoCloseable
 fun subscribeVerificationEvents(f:(Segment)->Unit):AutoCloseable
 fun getVerificationStatus():Status
 fun exportSessionSummary():Summary
}

// Main-thread session. Each window contributes exactly once and never crosses a pause.
class Fusion(private val policy:(Sport)->Policy={Policy.forSport(it)},private val model:ActivityModel?=null):MotionVerify {
 private var m=Metrics("",Sport.HIKING)
 private val segments=mutableListOf<Segment>()
 private val subs=CopyOnWriteArrayList<(Metrics)->Unit>()
 private val events=CopyOnWriteArrayList<(Segment)->Unit>()
 private var active=false
 private var paused=false
 private var lastP:Double?=null
 private var lastZ:Double?=null
 private var gpsBase:Double?=null
 private var bucket=0.0
 private var lastMsl=false
 private var mean:Double?=null
 private var trend=0
 private fun reset(){lastP=null;lastZ=null;gpsBase=null;bucket=0.0;trend=0;mean=null;lastMsl=false}
 override fun startSession(sport:Sport):String {
  check(!active);active=true;paused=false;segments.clear();reset()
  m=Metrics(UUID.randomUUID().toString(),sport);publish();return m.id
 }
 override fun pauseSession(){check(active);paused=true;reset();m=m.copy(status=Status.PAUSED,speed=null,pace=null,type=Kind.REST,reason="manual");publish()}
 override fun resumeSession(){check(active);paused=false;reset();m=m.copy(status=Status.PENDING,type=Kind.UNCERTAIN,reason="warming_up");publish()}
 override fun stopSession():Summary{active=false;return exportSessionSummary()}
 override fun getSessionMetrics()=m
 override fun getVerificationStatus()=m.status
 override fun subscribeMetrics(f:(Metrics)->Unit):AutoCloseable{subs.add(f);return AutoCloseable{subs.remove(f)}}
 override fun subscribeVerificationEvents(f:(Segment)->Unit):AutoCloseable{events.add(f);return AutoCloseable{events.remove(f)}}
 override fun exportSessionSummary()=Summary(m,segments.toList())
 private fun publish(){subs.forEach{it(m)}}
 fun accept(w:Window):Metrics {
  check(active)
  if(paused)return m
  val t=w.seconds
  require(t.isFinite() && t>0 && listOfNotNull(w.meters,w.accuracy,w.gpsZ,w.verticalAccuracy,w.pressure,w.rms,w.gyro,w.reportedSpeed).all{it.isFinite()})
  val p=policy(m.sport)
  val gps=w.accuracy!=null && w.accuracy in 0.0..25.0 && w.meters!=null && w.meters>=0 && t in 2.0..20.0
  val d=if(gps && w.meters!!>=max(2.0,w.accuracy!!*.35)) w.meters else 0.0
  val v=d/t
  val sp=max(v,w.reportedSpeed?:0.0)
  val jump=w.mock || (gps && v>45.0)
  val cad=(w.steps?:0)/t
  val gait=w.rms!=null && w.rms in .38..8.5 && w.peaks!=null && w.peaks/t in .45..4.0 && (w.gyro?:0.0)<4.0
  val foot=gait && (if(w.steps!=null) cad in .50..4.5 else w.ar in listOf("WALKING","RUNNING","ON_FOOT"))
  val still=!foot && (w.steps?:0)==0 && (w.rms?:99.0)<.36
  val z=w.gpsZ?.takeIf{gps && !jump && w.verticalAccuracy!=null && w.verticalAccuracy in 0.0..12.0 && it in -600.0..9200.0}
  val pressure=w.pressure?.takeIf{it in 280.0..1100.0}
  if(z!=null && lastMsl!=w.msl){gpsBase=null;lastZ=null;lastMsl=w.msl}
  val oldP=lastP
  val dz=if(pressure!=null && oldP!=null && t<=20)44330.0*(1-(pressure/oldP).pow(.190295)) else null
  lastP=pressure
  val dzGps=if(z!=null && gpsBase!=null)z-gpsBase!! else null
  // Zero slow stationary weather drift. Nudge toward independent GPS without adding correction to gain.
  val old=lastZ
  val estimated=if(old!=null && dz!=null && abs(dz)<6*t)
   old+(if(still && d==0.0 && abs(dz)<.12*t)0.0 else dz)+
    (if(z!=null)((z-old-dz)*.035).coerceIn(-.15,.15) else 0.0) else z
  lastZ=estimated
  if(z!=null && gpsBase==null)gpsBase=z
  val vertical=dz?:dzGps?:0.0
  trend=if(vertical/t>.18)trend+1 else 0
  val ratio=if(d>0)vertical/d else 0.0
  val veh=w.ar=="IN_VEHICLE"
  val kind=when {
   cad>=2.2 || w.ar=="RUNNING" -> Kind.RUN
   abs(ratio)>.04 && m.sport==Sport.HIKING->Kind.HIKE
   abs(ratio)<=.04 ->Kind.FLAT
   else->Kind.WALK
  }
  val dec=when {
   jump ->Verdict(Kind.JUMP,Status.EXCLUDED,"mock_or_jump",0)
   t>20 ->Verdict(Kind.POOR_GPS,Status.PENDING,"time_gap",0)
   still && dz!=null && abs(dz)/t>=.85 && d<3 ->Verdict(Kind.ELEVATOR,Status.EXCLUDED,"vertical_without_stride",84)
   still && dz!=null && abs(dz)/t in .18.. .84 && d<4 ->Verdict(Kind.ESCALATOR,Status.PENDING,"slow_vertical",50)
   !gps ->Verdict(Kind.POOR_GPS,Status.PENDING,"location_quality",10)
   !foot && trend>=2 && sp>2 && w.onTrail!=true && (w.steps==0 || still) ->
    Verdict(Kind.CABLE_CAR,if(w.onTrail==false)Status.EXCLUDED else Status.PENDING,"sustained_lift",if(w.onTrail==false)85 else 55)
   w.ar=="ON_BICYCLE" && !foot && sp>1.8 ->Verdict(Kind.BICYCLE,if(m.sport==Sport.CYCLING)Status.PENDING else Status.EXCLUDED,"cycling_signal",85)
   !foot && veh && sp>3.5 ->Verdict(if((w.gyro?:0.0)>.6 && (w.rms?:0.0)>.7)Kind.MOTORCYCLE else Kind.CAR,Status.EXCLUDED,"vehicle_signal",70)
   still && d==0.0 && sp<.6->Verdict(Kind.REST,Status.PAUSED,"stationary",85)
   foot && dz!=null && abs(dz)>.18*t && (d<3 || abs(ratio)>p.grade) ->Verdict(Kind.STAIRS,Status.PENDING,"steep_or_indoor",65)
   sp>p.speed || veh || w.ar=="ON_BICYCLE" ->Verdict(Kind.UNCERTAIN,Status.PENDING,"speed_conflict",35)
   !foot || d==0.0 ->Verdict(model?.suggest(w)?:Kind.UNCERTAIN,Status.PENDING,"missing_corroboration",30)
   !p.official || (w.steps!=null && cad<p.cadence) || (m.sport==Sport.RUNNING && kind!=Kind.RUN) ->Verdict(kind,Status.PENDING,"policy",60)
   else->Verdict(kind,Status.VERIFIED,"gait_location",if(w.steps!=null && dz!=null)92 else 72)
  }
  val ok=dec.status==Status.VERIFIED
  if(dec.status!=m.status || !gps || jump){bucket=0.0;gpsBase=z}
  var rise=0.0
  if(!jump && t<=20 && dec.status!=Status.PAUSED){
   if(dz!=null && abs(dz)<=t*5){
    bucket+=dz
    if(abs(bucket)>=1.8){rise=bucket;bucket=0.0;gpsBase=z}
   } else if(z!=null && gpsBase!=null && abs(z-gpsBase!!)>=max(5.0,(w.verticalAccuracy?:12.0)*1.2)){
    rise=z-gpsBase!!;gpsBase=z
   }
  } else {bucket=0.0;gpsBase=z}
  val validRise=ok && m.status==Status.VERIFIED && rise>0 && rise<=min(t*1.15,d*p.grade+1) && (dzGps==null || dzGps>=-3.0) && (dz!=null || (w.verticalAccuracy?:99.0)<=6)
  val meters=if(!jump)d else 0.0
  val elapsed=m.elapsed+t
  val distance=m.distance+meters
  mean=if(gps&&!jump && v>.2)(mean?.let{.6*it+.4*v}?:v) else null
  m=Metrics(m.id,m.sport,elapsed,distance,m.validDistance+if(ok)meters else 0.0,estimated,
    m.up+max(0.0,rise),m.down+max(0.0,-rise),m.validUp+if(validRise)rise else 0.0,
    w.steps?.let{(m.steps?:0)+it}?:m.steps,mean?.let{1000/it},if(distance>=5)elapsed*1000/distance else null,
    if(gps&&!jump)v else null,if(d>0 && (dz!=null || dzGps!=null))ratio*100 else null,dec.status,dec.type,dec.confidence,dec.reason,lastMsl)
  val seg=Segment(elapsed,w,meters,if(validRise)rise else 0.0,dec)
  segments.add(seg);events.forEach{it(seg)};publish();return m
 }
}
