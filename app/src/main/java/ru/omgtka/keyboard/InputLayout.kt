package ru.omgtka.keyboard

import android.text.InputType

enum class InputKind { TEXT, NUMBER, PHONE, DATE }
data class InputLayout(val kind:InputKind=InputKind.TEXT,val decimal:Boolean=false,val signed:Boolean=false,val separator:String="."){
 companion object {
  fun from(type:Int,separator:String="."):InputLayout=when(type and InputType.TYPE_MASK_CLASS){
   InputType.TYPE_CLASS_NUMBER->InputLayout(InputKind.NUMBER,type and InputType.TYPE_NUMBER_FLAG_DECIMAL!=0,type and InputType.TYPE_NUMBER_FLAG_SIGNED!=0,separator)
   InputType.TYPE_CLASS_PHONE->InputLayout(InputKind.PHONE)
   InputType.TYPE_CLASS_DATETIME->InputLayout(InputKind.DATE)
   else->InputLayout()
  }
 }
 fun rows():List<List<KeyboardModel.Key>>{
  fun row(value:String)=value.map{KeyboardModel.Key(it.toString())}
  val last=when(kind){
   InputKind.PHONE->listOf(KeyboardModel.Key("*"),KeyboardModel.Key("0"),KeyboardModel.Key("#"),KeyboardModel.Key(KeyboardModel.DELETE,"⌫"))
   InputKind.DATE->listOf(KeyboardModel.Key("/"),KeyboardModel.Key("0"),KeyboardModel.Key(":"),KeyboardModel.Key(KeyboardModel.DELETE,"⌫"))
   else->{val keys=ArrayList<KeyboardModel.Key>();if(signed)keys.add(KeyboardModel.Key("-"));if(decimal)keys.add(KeyboardModel.Key(separator));if(keys.isEmpty())keys.add(KeyboardModel.Key("", ""));keys.add(KeyboardModel.Key("0"));keys.add(KeyboardModel.Key(KeyboardModel.DELETE,"⌫"));keys}
  }
  return listOf(row("123"),row("456"),row("789"),last)
 }
 fun alternatives(value:String):List<String> = when {
  kind==InputKind.PHONE&&value=="0"->listOf("0","+")
  kind==InputKind.DATE&&value=="/"->listOf("/","-",".")
  kind==InputKind.NUMBER&&decimal&&value==separator->listOf(separator,if(separator==".")","else ".")
  kind!=InputKind.TEXT->listOf(value)
  else->KeyboardModel.alternatives(value)
 }
}
object KeyboardMaterialPolicy {
 fun canBlur(api:Int,requested:Boolean,crossWindow:Boolean,powerSave:Boolean,windowHeight:Int,panelHeight:Int,density:Float):Boolean = api>=31&&requested&&crossWindow&&!powerSave&&panelHeight>0&&windowHeight>=panelHeight&&windowHeight<=panelHeight+(48*density).toInt()
}
