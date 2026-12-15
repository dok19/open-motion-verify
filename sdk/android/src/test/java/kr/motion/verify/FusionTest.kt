package kr.motion.verify
import org.junit.Assert.*
import org.junit.Test
class FusionTest {
 private fun begin(s:Sport=Sport.HIKING)=Fusion().apply{startSession(s)}
 val walk=Window(8.0,11.0,4.0,100.0,4.0,1010.0,14,1.4,14,.3,"WALKING")
 val rest=walk.copy(meters=0.0,rms=.05,steps=0,peaks=0,ar="STILL")
 @Test fun hill(){val f=begin();repeat(20){f.accept(walk.copy(gpsZ=100.0+it*3,pressure=1010.0-it*.36))}
  val m=f.getSessionMetrics();assertEquals(220.0,m.validDistance,.01);assertTrue(m.validUp in 54.0..60.0);assertEquals(Kind.HIKE,m.type)}
 @Test fun run(){val f=begin(Sport.RUNNING);assertEquals(Status.PENDING,f.accept(walk).status)
  assertEquals(Status.VERIFIED,f.accept(walk.copy(meters=30.0,steps=24,ar="RUNNING")).status)}
 @Test fun lift(){val f=begin();f.accept(rest);assertEquals(Kind.ELEVATOR,f.accept(rest.copy(pressure=1008.0)).type)
  assertEquals(0.0,f.getSessionMetrics().validUp,0.0)}
 @Test fun escalator(){val f=begin();f.accept(rest);assertEquals(Kind.ESCALATOR,f.accept(rest.copy(pressure=1009.6)).type)}
 @Test fun stairs(){val f=begin();f.accept(walk);assertEquals(Kind.STAIRS,f.accept(walk.copy(meters=2.0,pressure=1009.5)).type)}
 @Test fun cable(){val f=begin();repeat(3){f.accept(rest.copy(meters=32.0,pressure=1010.0-it*.7,onTrail=false))}
  assertEquals(Kind.CABLE_CAR,f.getSessionMetrics().type);assertEquals(Status.EXCLUDED,f.getVerificationStatus())}
 @Test fun weak(){val f=begin();assertEquals(Kind.POOR_GPS,f.accept(walk.copy(accuracy=88.0)).type)
  assertEquals(Kind.JUMP,f.accept(walk.copy(meters=980.0)).type);assertEquals(0.0,f.getSessionMetrics().distance,0.0)}
 @Test fun missing(){val f=begin();val m=f.accept(Window(8.0,18.0,4.0));assertNull(m.steps);assertNull(m.altitude);assertEquals(Status.PENDING,m.status)}
 @Test fun vehicle(){val f=begin();val car=rest.copy(meters=98.0,ar="IN_VEHICLE")
  assertEquals(Kind.CAR,f.accept(car).type);assertEquals(Kind.MOTORCYCLE,f.accept(car.copy(gyro=1.0,rms=1.0)).type)
  assertEquals(Kind.BICYCLE,f.accept(car.copy(ar="ON_BICYCLE")).type)}
 @Test fun pause(){val f=begin();var n=0;val sub=f.subscribeVerificationEvents{n++}
  f.accept(walk);f.pauseSession();f.accept(walk);assertEquals(Status.PAUSED,f.getVerificationStatus());sub.close()
  f.resumeSession();f.accept(walk.copy(pressure=995.0));assertEquals(1,n);val s=f.stopSession()
  assertEquals(16.0,s.metrics.elapsed,0.0);assertEquals(0.0,s.metrics.validUp,0.0);assertEquals(2,s.segments.size)}
 @Test fun drift(){val f=begin();repeat(250){f.accept(rest.copy(pressure=1010.0-it*.005,gpsZ=100.0+it%4))}
  assertEquals(0.0,f.getSessionMetrics().up,0.0);assertEquals(Status.PAUSED,f.getVerificationStatus())}
 @Test fun flatAndWeather(){val f=begin();repeat(60){f.accept(walk.copy(pressure=1010.0+(it%2)*.02))}
  assertEquals(Kind.FLAT,f.getSessionMetrics().type);assertEquals(0.0,f.getSessionMetrics().validUp,0.0)}
 @Test fun provisional(){for(s in listOf(Sport.WALKING,Sport.CYCLING))assertEquals(Status.PENDING,begin(s).accept(walk).status)}
}
