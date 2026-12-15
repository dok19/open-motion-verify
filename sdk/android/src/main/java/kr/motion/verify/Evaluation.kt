package kr.motion.verify

/** Adapter boundary for an app-supplied LiteRT interpreter. No bundled/random weights.
 * Contract: 10 raw features in SI except hPa, then 10 presence masks. Class order supplied by model metadata.
 * A prediction is advisory only. It cannot promote an unverified segment.
 */
class LiteRtCandidate(private val labels:List<Kind>, private val infer:(FloatArray)->FloatArray,
 private val threshold:Float=.85f):ActivityModel{
 init{require(labels.isNotEmpty() && labels.distinct().size==labels.size && threshold in 0f..1f)}
 override fun suggest(window:Window):Kind?{
  val v=infer(features(window))
  if(v.size!=labels.size || v.any{!it.isFinite() || it !in 0f..1f} || kotlin.math.abs(v.sum()-1f)>.01f)return null
  val i=v.indices.maxBy{v[it]}
  return if(v[i]>=threshold)labels[i] else null
 }
 companion object{
  fun features(w:Window):FloatArray{
   val x=listOf<Number?>(w.seconds,w.meters,w.accuracy,w.verticalAccuracy,w.pressure,w.steps,w.rms,w.peaks,w.gyro,w.reportedSpeed)
   return FloatArray(x.size*2){i->if(i<x.size)x[i]?.toFloat()?:0f else if(x[i-x.size]==null)0f else 1f}
  }
 }
}
/** Optional in-memory evaluation. No collection by default. Withdraw destroys this buffer. */
class Evaluation {
 private var consent=false
 private val data=mutableListOf<Triple<Kind,Kind,FloatArray>>()
 fun allow(){consent=true}
 fun withdraw(){consent=false;data.clear()}
 fun record(observed:Kind,segment:Segment){
  if(consent)data.add(Triple(observed,segment.decision.type,LiteRtCandidate.features(segment.input)))
 }
 fun size()=data.size
 data class Rates(val observations:Int,val positives:Int,val falsePositive:Double?,val falseNegative:Double?)
 fun evaluate(kind:Kind):Rates{
  val positives=data.count{it.first==kind}
  val negatives=data.size-positives
  val fp=data.count{it.first!=kind && it.second==kind}
  val fn=data.count{it.first==kind && it.second!=kind}
  return Rates(data.size,positives,if(negatives==0)null else fp.toDouble()/negatives,if(positives==0)null else fn.toDouble()/positives)
 }
}
