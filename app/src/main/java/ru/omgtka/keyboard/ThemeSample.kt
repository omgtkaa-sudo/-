package ru.omgtka.keyboard

import android.content.Context
import android.graphics.*
import android.view.View

/** Static miniature for the theme picker. No connection to an input method or editor. */
internal class ThemeSample(context:Context, private val dark:Boolean, lang:String, selected:Boolean, accent:Int):View(context){
    private val palette=KeyboardAppearance.of(dark)
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{textAlign=Paint.Align.CENTER}
    private val outline=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        color=accent
        style=Paint.Style.STROKE
        strokeWidth=2.3f*resources.displayMetrics.density
    }
    private val scale=resources.displayMetrics.density
    private val keys=KeyboardModel.rows(lang,0,0,"↵").take(2).map{it.filter{key->key.label.length==1}.take(5)}
    private val backdrop=palette.background(scale*.52f,false,allCorners=true)
    private val symbols=KeySymbols()

    init{
        isSelected=selected
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        val m=(scale*4f).toInt()
        backdrop.setBounds(m,m,w-m,h-m)
    }

    override fun onDraw(canvas:Canvas){
        val w=width.toFloat()
        val h=height.toFloat()
        val d=minOf(w/104f,h/88f)
        if(d<=0f)return
        val b=outline.strokeWidth
        if(isSelected)canvas.drawRoundRect(b,b,w-b,h-b,d*16f,d*16f,outline)
        backdrop.draw(canvas)
        val dx=7f*scale
        val dy=9f*scale
        val pitch=(w-2*dx)/5f
        val step=(h-2*dy)/3f
        if(pitch<5*d || step<6*d)return
        pen.textSize=minOf(12f*d,pitch*.68f,step*.6f)
        val base=-(pen.ascent()+pen.descent())*.5f
        for(i in 0..2)for(j in 0..4){
            if(i==2 && j in 2..3)continue
            val wide=i==2 && j==1
            val left=dx+j*pitch+d
            val right=left+(if(wide)3f else 1f)*pitch-2*d
            val top=dy+i*step+d*1.6f
            val bottom=top+step-d*3.2f
            val radius=palette.radius(right-left,bottom-top,.5f*d)
            pen.color=palette.shade
            canvas.drawRoundRect(left,top+d,right,bottom+d,radius,radius,pen)
            pen.color=if(i!=2||wide)palette.key else palette.modifier
            canvas.drawRoundRect(left,top,right,bottom,radius,radius,pen)
            val x=(left+right)*.5f
            val y=(top+bottom)*.5f
            if(i!=2){
                pen.color=palette.ink
                canvas.drawText(keys[i][j].label,x,y+base,pen)
            }else if(!wide){
                val enter=j==4
                symbols.draw(canvas,if(enter)KeyboardModel.ENTER else KeyboardModel.EMOJI,x,y,d*.51f,palette.ink)
            }
        }
    }
}

/** A single accessible choice. Only the text and the selected state are read by TalkBack. */
internal class ThemeCheck(context:Context, private val tint:Int, private val faded:Int, selected:Boolean):View(context){
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply{strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND}
    private val path=Path()
    init{
        isSelected=selected
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    override fun onDraw(canvas:Canvas){
        val save=canvas.save()
        val d=minOf(width,height)/24f
        canvas.translate(width*.5f,height*.5f)
        canvas.scale(d,d)
        pen.strokeWidth=1.5f
        pen.color=if(isSelected)tint else faded
        pen.style=if(isSelected)Paint.Style.FILL else Paint.Style.STROKE
        canvas.drawCircle(0f,0f,10f,pen)
        if(isSelected){
            pen.color=Color.WHITE
            pen.style=Paint.Style.STROKE
            pen.strokeWidth=2.1f
            path.rewind()
            path.moveTo(-4.4f,0f)
            path.lineTo(-1.3f,3.2f)
            path.lineTo(4.5f,-3.3f)
            canvas.drawPath(path,pen)
        }
        canvas.restoreToCount(save)
    }
}
