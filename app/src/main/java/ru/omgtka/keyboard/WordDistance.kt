package ru.omgtka.keyboard

/** Optimal-string-alignment distance, retaining the previous adjacent-transposition rule. */
object WordDistance {
 fun between(a:String,b:String):Int {
  if(a==b)return 0
  if(a.isEmpty())return b.length
  if(b.isEmpty())return a.length
  val longer=if(a.length>=b.length)a else b
  val shorter=if(a.length>=b.length)b else a
  var older=IntArray(shorter.length+1)
  var previous=IntArray(shorter.length+1){it}
  var row=IntArray(shorter.length+1)
  for(i in 1..longer.length){
   row[0]=i
   for(j in 1..shorter.length){
    row[j]=minOf(previous[j]+1,row[j-1]+1,previous[j-1]+if(longer[i-1]==shorter[j-1])0 else 1)
    if(i>1&&j>1&&longer[i-1]==shorter[j-2]&&longer[i-2]==shorter[j-1])row[j]=minOf(row[j],older[j-2]+1)
   }
   val spare=older;older=previous;previous=row;row=spare
  }
  return previous[shorter.length]
 }
}