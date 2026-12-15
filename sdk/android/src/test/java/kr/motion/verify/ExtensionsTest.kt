package kr.motion.verify
import org.junit.Assert.*
import org.junit.Test
class ExtensionsTest {
 private val hike=Window(8.0,12.0,5.0,100.0,3.0,1000.0,14,1.4,14,.15,"WALKING")
 @Test fun bicycleConflictIsNotRewarded(){
  val f=Fusion();f.startSession(Sport.HIKING)
  val m=f.accept(hike.copy(ar="ON_BICYCLE"))
  assertEquals(Status.PENDING,m.status);assertEquals(0.0,m.validDistance,.001)
 }
 @Test fun noTrailEvidenceDoesNotExcludeCable(){
  val f=Fusion();f.startSession(Sport.HIKING)
  repeat(3){f.accept(hike.copy(meters=32.0,steps=0,rms=.1,peaks=0,ar="STILL",pressure=1000.0-it*.7))}
  assertEquals(Kind.CABLE_CAR,f.getSessionMetrics().type);assertEquals(Status.PENDING,f.getVerificationStatus())
 }
 @Test fun noStepHardwareUsesRecognitionButNotInventedSteps(){
  val f=Fusion();f.startSession(Sport.HIKING)
  val m=f.accept(hike.copy(steps=null))
  assertEquals(Status.VERIFIED,m.status);assertNull(m.steps)
  assertEquals(Status.PENDING,f.accept(hike.copy(steps=null,ar=null)).status)
 }
 @Test fun gradeAndPaceUseSI(){
  val f=Fusion();var notices=0;val sub=f.subscribeMetrics{notices++}
  val a=f.startSession(Sport.HIKING);f.accept(hike)
  val m=f.accept(hike.copy(pressure=999.7,gpsZ=102.5))
  assertEquals(1.5,m.speed!!,.01);assertEquals(666.67,m.pace!!,.01)
  assertEquals(666.67,m.avgPace!!,.01);assertTrue(m.grade!! in 20.0..22.0)
  assertEquals(28,m.steps);assertEquals(3,notices)
  sub.close();f.stopSession();val b=f.startSession(Sport.RUNNING)
  assertNotEquals(a,b);assertEquals(3,notices);assertNull(f.getSessionMetrics().steps)
 }
 @Test fun areaLimits(){
  val index=TrailIndex("synthetic",listOf(listOf(1.0 to 1.0,1.01 to 1.01)),0.0,0.0,2.0,2.0)
  assertEquals(true,index.matches(1.005,1.005,8.0))
  assertEquals(false,index.matches(1.0,1.01,5.0))
  assertNull(index.matches(5.0,3.0,4.0));assertNull(index.matches(1.0,1.0,35.0))
 }
 @Test fun modelCannotGrant(){
  val f=Fusion(model=LiteRtCandidate(listOf(Kind.HIKE),{x->assertEquals(0f,x[15],.001f);floatArrayOf(1f)}))
  f.startSession(Sport.HIKING)
  val m=f.accept(Window(8.0,13.0,5.0))
  assertEquals(Kind.HIKE,m.type);assertEquals(Status.PENDING,m.status);assertEquals(0.0,m.validDistance,.001)
 }
 @Test fun consent(){
  val f=Fusion();f.startSession(Sport.RUNNING);f.accept(Window(8.0,null,null))
  val sample=f.stopSession().segments.first();val e=Evaluation()
  e.record(Kind.RUN,sample);assertEquals(0,e.size());assertNull(e.evaluate(Kind.RUN).falsePositive)
  e.allow();e.record(Kind.RUN,sample);assertEquals(1,e.size());e.withdraw();assertEquals(0,e.size())
 }
 @Test fun pressureMissingAndAltitudeNoise(){
  val f=Fusion();f.startSession(Sport.HIKING)
  repeat(100){i->f.accept(Window(8.0,11.0,3.0,100.0+i%3,4.0,null,14,1.1,14,.3))}
  assertEquals(0.0,f.getSessionMetrics().validUp,.001)
 }
 @Test fun longGapAndRecovery(){
  val f=Fusion();f.startSession(Sport.HIKING)
  val valid=Window(8.0,10.0,3.0,10.0,4.0,1000.0,14,1.1,14,.3)
  f.accept(valid);f.accept(valid.copy(seconds=120.0,pressure=970.0))
  assertEquals(Status.PENDING,f.getVerificationStatus())
  f.accept(valid.copy(pressure=969.9))
  assertEquals(Status.VERIFIED,f.getVerificationStatus())
  assertEquals(0.0,f.getSessionMetrics().validUp,.001)
 }
}
