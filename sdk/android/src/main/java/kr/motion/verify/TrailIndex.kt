package kr.motion.verify

import kotlin.math.*

/** Opt-in offline polyline matching. The caller supplies licensed source data with an explicit coverage area. */
class TrailIndex(val source:String,private val lines:List<List<Pair<Double,Double>>>,
 private val south:Double,private val west:Double,private val north:Double,private val east:Double){
 init{
  require(source.isNotBlank()&&south<north&&west<east)
  require(lines.isNotEmpty()&&lines.all{it.size>=2 && it.all{p->p.first in south..north && p.second in west..east}})
 }
 fun matches(lat:Double,lon:Double,accuracy:Double):Boolean? {
  if(lat !in south..north || lon !in west..east || accuracy !in 0.0..18.0)return null
  val k=111320*cos(Math.toRadians(lat))
  val cutoff=max(24.0,2*accuracy)
  for(line in lines)for(i in 1 until line.size){
   val a=line[i-1];val b=line[i]
   val x=(a.second-lon)*k;val y=(a.first-lat)*111320
   val dx=(b.second-a.second)*k;val dy=(b.first-a.first)*111320
   val t=(-(x*dx+y*dy)/max(dx*dx+dy*dy,.000001)).coerceIn(0.0,1.0)
   if(hypot(x+t*dx,y+t*dy)<=cutoff)return true
  }
  return false
 }
}
