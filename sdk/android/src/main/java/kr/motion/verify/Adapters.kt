package kr.motion.verify

import android.content.Context
import android.health.connect.*
import android.health.connect.datatypes.StepsRecord
import android.os.*
import java.time.Instant

object Supplemental {
 // This count can include other apps and is deliberately never added to verified steps.
 @android.annotation.TargetApi(34)
 fun readSteps(c:Context,start:Instant,end:Instant,result:(Long?)->Unit) {
  if(Build.VERSION.SDK_INT<34 || c.checkSelfPermission("android.permission.health.READ_STEPS")!=0){result(null);return}
  val manager=c.getSystemService(HealthConnectManager::class.java)?:return result(null)
  val filter=TimeInstantRangeFilter.Builder().setStartTime(start).setEndTime(end).build()
  val request=AggregateRecordsRequest.Builder<Long>(filter).addAggregationType(StepsRecord.STEPS_COUNT_TOTAL).build()
  runCatching{manager.aggregate(request,c.mainExecutor,object:OutcomeReceiver<AggregateRecordsResponse<Long>,HealthConnectException>{
   override fun onResult(r:AggregateRecordsResponse<Long>){result(r.get(StepsRecord.STEPS_COUNT_TOTAL))}
   override fun onError(e:HealthConnectException){result(null)}
  })}.onFailure{result(null)}
 }
}
