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
  if(!x.isFinite()||!y.isFinite()||!density.isFinite()||density<=0f||
     !width.isFinite()||!height.isFinite()||width<=0f||height<=0f||
     x< -10*density||x>width+10*density||y<0||y>height)return null
  var best:T?=null;var distance=Float.MAX_VALUE
  val rowMargin=5*density
  val keys=targets
  for(index in keys.indices){
   val target=keys[index]
   if(y<target.top-rowMargin||y>target.bottom+rowMargin)continue
   // Split each gap between the two painted edges, even when the keys have unequal widths.
   val next=when {
    x<target.left -> target.left-x
    x>target.right -> x-target.right
    // Nothing beats a direct hit. The first target still wins an exact tie.
    else -> return target.value
   }
   if(next<distance){distance=next;best=target.value}
  }
  return best
 }
}
