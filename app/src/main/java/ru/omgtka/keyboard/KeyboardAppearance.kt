package ru.omgtka.keyboard

import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.text.style.ReplacementSpan

/** Shared by the IME and the sample in Settings. All colours are sRGB. */
internal class KeyboardAppearance private constructor(
    val top:Int, val bottom:Int, val ink:Int, val secondary:Int,
    val key:Int, val modifier:Int, val pressed:Int, val action:Int, val link:Int,
    val recommendation:Int, val tintedText:Int, val undo:Int, val shade:Int
) {
    companion object {
        val light = KeyboardAppearance(
            0xFFD6D9E1.toInt(),0xFFD0D3DA.toInt(),0xFF0D0E11.toInt(),0xFF454953.toInt(),
            Color.WHITE,Color.WHITE,0xFFC1C6D1.toInt(),0xFF0067DC.toInt(),0xFF0051B6.toInt(),
            0xFFFCFDFF.toInt(),0xFF004DAD.toInt(),0xFFE9F2FF.toInt(),0x19525E72)
        val dark = KeyboardAppearance(
            0xFF303138.toInt(),0xFF212227.toInt(),Color.WHITE,0xFFD0D2DC.toInt(),
            0xFF52535B.toInt(),0xFF44454D.toInt(),0xFF70737D.toInt(),0xFF096ADD.toInt(),0xFF9AC7FF.toInt(),
            0xFF434F64.toInt(),0xFFDFEDFF.toInt(),0xFF344359.toInt(),0x33000000)
        fun of(darkMode:Boolean)=if(darkMode)dark else light
    }

    fun background(density:Float,glass:Boolean,allCorners:Boolean=false):GradientDrawable {
        val mask=if(glass)0xD4FFFFFF.toInt() else -1
        val radius=23f*density
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(top and mask,bottom and mask)).apply{
            if(allCorners)cornerRadius=radius
            else cornerRadii=floatArrayOf(radius,radius,radius,radius,0f,0f,0f,0f)
        }
    }

    // A common corner radius keeps the three columns of controls and
    // letters visually aligned, including on the short landscape layout.
    fun radius(width:Float,height:Float,d:Float):Float =
        minOf(8.35f*d,width*.35f,height*.25f)
}

/** Draw each symbol in the same 24-unit space, including on narrow one-handed layouts. */
internal class KeySymbols {
    private val path=Path()
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        strokeCap=Paint.Cap.ROUND
        strokeJoin=Paint.Join.ROUND
    }

    fun draw(c:Canvas, value:String,x:Float,y:Float,scale:Float,color:Int,shift:Int=0) {
        val save=c.save()
        c.translate(x,y)
        c.scale(scale,scale)
        pen.color=color
        pen.style=Paint.Style.STROKE
        pen.strokeWidth=1.75f
        path.rewind()
        when(value){
            KeyboardModel.SHIFT->{
                if(shift==2)c.translate(0f,-1.7f)
                path.moveTo(-9.4f,-.5f)
                path.lineTo(-.8f,-9.2f)
                path.quadTo(0f,-10.1f,.8f,-9.2f)
                path.lineTo(9.4f,-.5f)
                path.quadTo(10.3f,.6f,8.85f,.6f)
                path.lineTo(5.1f,.6f)
                path.lineTo(5.1f,7.3f)
                path.quadTo(5.1f,8.7f,3.8f,8.7f)
                path.lineTo(-3.8f,8.7f)
                path.quadTo(-5.1f,8.7f,-5.1f,7.3f)
                path.lineTo(-5.1f,.6f)
                path.lineTo(-8.85f,.6f)
                path.quadTo(-10.3f,.6f,-9.4f,-.5f)
                path.close()
                if(shift>0)pen.style=Paint.Style.FILL_AND_STROKE
                c.drawPath(path,pen)
                if(shift==2){
                    pen.style=Paint.Style.FILL
                    c.drawRoundRect(-6f,11.1f,6f,13.2f,1f,1f,pen)
                }
            }
            KeyboardModel.DELETE->{
                path.moveTo(-10.3f,-1.2f)
                path.lineTo(-5.65f,-6.8f)
                path.quadTo(-4.9f,-7.8f,-3.3f,-7.8f)
                path.lineTo(8f,-7.8f)
                path.quadTo(10.8f,-7.8f,10.8f,-5f)
                path.lineTo(10.8f,5f)
                path.quadTo(10.8f,7.8f,8f,7.8f)
                path.lineTo(-3.3f,7.8f)
                path.quadTo(-4.9f,7.8f,-5.65f,6.8f)
                path.lineTo(-10.3f,1.2f)
                path.quadTo(-11.25f,0f,-10.3f,-1.2f)
                path.close()
                c.drawPath(path,pen)
                c.drawLine(-1f,-3.2f,5.4f,3.2f,pen)
                c.drawLine(-1f,3.2f,5.4f,-3.2f,pen)
            }
            KeyboardModel.ENTER->{
                path.moveTo(9f,-6.8f)
                path.lineTo(9f,-.5f)
                path.quadTo(9f,1.6f,6.9f,1.6f)
                path.lineTo(-9f,1.6f)
                path.lineTo(-3.6f,-3.8f)
                path.moveTo(-9f,1.6f)
                path.lineTo(-3.6f,7f)
                c.drawPath(path,pen)
            }
            KeyboardModel.EMOJI->{
                pen.strokeWidth=1.65f
                c.drawCircle(0f,0f,9.7f,pen)
                path.moveTo(-4.8f,1.8f)
                path.cubicTo(-3.2f,6.2f,3.2f,6.2f,4.8f,1.8f)
                c.drawPath(path,pen)
                pen.style=Paint.Style.FILL
                for(i in -1..1 step 2){
                    val k=i*3.1f
                    c.drawOval(k-1.05f,-4.25f,k+1.05f,-1.4f,pen)
                }
            }
            KeyboardModel.LANGUAGE->{
                pen.strokeWidth=1.55f
                c.drawCircle(0f,0f,10.2f,pen)
                c.drawOval(-4.6f,-10.2f,4.6f,10.2f,pen)
                c.drawLine(-10f,0f,10f,0f,pen)
                path.moveTo(-8.2f,-5.8f)
                path.quadTo(0f,-4.8f,8.2f,-5.8f)
                path.moveTo(-8.2f,5.8f)
                path.quadTo(0f,4.8f,8.2f,5.8f)
                c.drawPath(path,pen)
            }
            KeyboardModel.VOICE->{
                c.drawRoundRect(-3.65f,-10.5f,3.65f,3f,3.65f,3.65f,pen)
                path.moveTo(-7.3f,-.4f)
                path.cubicTo(-7.3f,9.5f,7.3f,9.5f,7.3f,-.4f)
                c.drawPath(path,pen)
                c.drawLine(0f,7.25f,0f,10.5f,pen)
                c.drawLine(-3.6f,10.5f,3.6f,10.5f,pen)
            }
        }
        c.restoreToCount(save)
    }
}

/** The action icon shares the text baseline and shrinks with the word on smaller phones. */
internal class SuggestionMark(private val undo:Boolean):ReplacementSpan(){
    private val icon=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        style=Paint.Style.STROKE
        strokeJoin=Paint.Join.ROUND
        strokeCap=Paint.Cap.ROUND
    }
    private val path=Path()

    override fun getSize(paint:Paint,text:CharSequence,start:Int,end:Int,fm:Paint.FontMetricsInt?):Int =
        kotlin.math.ceil(paint.textSize*1.25f).toInt()

    override fun draw(canvas:Canvas,text:CharSequence,start:Int,end:Int,x:Float,top:Int,y:Int,bottom:Int,paint:Paint){
        val save=canvas.save()
        canvas.translate(x+paint.textSize*.5f,y-paint.textSize*.36f)
        canvas.scale(paint.textSize/16f,paint.textSize/16f)
        icon.color=paint.color
        icon.strokeWidth=1.65f
        if(undo){
            path.rewind()
            path.moveTo(-1.5f,-5.6f)
            path.lineTo(-5.8f,-1.5f)
            path.lineTo(-1.5f,2.6f)
            path.moveTo(-5.5f,-1.5f)
            path.lineTo(2.1f,-1.5f)
            path.cubicTo(6.9f,-1.5f,7.4f,5.65f,1.8f,5.65f)
            path.lineTo(.1f,5.65f)
            canvas.drawPath(path,icon)
        }else{
            canvas.drawLine(0f,-5.1f,0f,5.1f,icon)
            canvas.drawLine(-5.1f,0f,5.1f,0f,icon)
        }
        canvas.restoreToCount(save)
    }
}
