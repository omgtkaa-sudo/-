package ru.omgtka.keyboard

/** Hit testing is independent of drawing, animation and input commits. */
class KeyHitDetector<T> {
 data class Target<T>(
  val value:T, val centerX:Float, val top:Float, val bottom:Float,
  val left:Float=centerX, val right:Float=centerX
 )
 private var targets:List<Target<T>> = emptyList()
 fun update(values:List<Target<T>>){targets=values.toList()}
 fun nearest(x:Float,y:Float,width:Float,height:Float,density:Float):T? {
  if(!x.isFinite()||!y.isFinite()||x< -10*density||x>width+10*density||y<0||y>height)return null
  var best:T?=null;var distance=Float.MAX_VALUE
  for(target in targets){
   if(y<target.top-5*density||y>target.bottom+5*density)continue
   // Split each gap between the two painted edges, even when the keys have unequal widths.
   val next=when {
    x<target.left -> target.left-x
    x>target.right -> x-target.right
    else -> 0f
   }
   if(next<distance){distance=next;best=target.value}
  }
  return best
 }
}