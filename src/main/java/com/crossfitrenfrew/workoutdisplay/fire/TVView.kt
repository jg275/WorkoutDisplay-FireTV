package com.crossfitrenfrew.workoutdisplay.fire

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout as TextAlignment
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.*

/**
 * Native Android view using one deterministic remote-driven focus model.
 * Logical 1080p coordinates are scaled by output height, not by workout text.
 * The pane's font changes only when the coach presses Left/Right in controls.
 */
class TVView(private val model: MainActivity): View(model) {
    private val lime=Color.rgb(186,232,92)
    private val normalPanel=Color.rgb(82,82,82)
    private val selectedPanel=Color.rgb(217,217,217)
    private val frame=Color.rgb(26,26,26)
    private val border=Color.rgb(89,89,89)
    private val muted=Color.rgb(160,160,160)
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp=TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val regular=Typeface.create("sans-serif",Typeface.NORMAL)
    private val bold=Typeface.create("sans-serif",Typeface.BOLD)
    private val medium=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    private var wheelOffset=0f
    private var animator: ValueAnimator?=null
    private var classStart=0
    private var trackStart=0
    private val unit get() = if(height>0) height/1080f else 1f
    private val w get() = if(width>0) width/unit else 1920f
    private val h=1080f

    init { isFocusable=true; isFocusableInTouchMode=true; setBackgroundColor(Color.BLACK); requestFocus() }

    private fun fill(c: Canvas,r: RectF,color:Int,radius:Float=0f) {
        p.color=color;p.style=Paint.Style.FILL
        if(radius>0) c.drawRoundRect(r,radius,radius,p) else c.drawRect(r,p)
    }
    private fun stroke(c: Canvas,r: RectF,color:Int,width:Float=1f,radius:Float=0f) {
        p.color=color;p.style=Paint.Style.STROKE;p.strokeWidth=width
        if(radius>0) c.drawRoundRect(r,radius,radius,p) else c.drawRect(r,p)
        p.style=Paint.Style.FILL
    }
    private fun line(c: Canvas,x1:Float,y1:Float,x2:Float,y2:Float,color:Int,weight:Float) {
        p.color=color;p.strokeWidth=weight;p.strokeCap=Paint.Cap.ROUND
        c.drawLine(x1,y1,x2,y2,p);p.strokeCap=Paint.Cap.BUTT
    }
    private fun circle(c: Canvas,x:Float,y:Float,r:Float,color:Int,outline:Float=0f) {
        p.color=color;p.style=if(outline>0) Paint.Style.STROKE else Paint.Style.FILL;p.strokeWidth=outline
        c.drawCircle(x,y,r,p);p.style=Paint.Style.FILL
    }
    private fun text(c:Canvas,value:String,x:Float,y:Float,size:Float,color:Int=Color.WHITE,
                     heavy:Boolean=false,center:Boolean=false,maxWidth:Float=Float.MAX_VALUE,
                     typeface:Typeface?=null) {
        tp.color=color;tp.textSize=size;tp.typeface=typeface ?: if(heavy) bold else regular
        val fitted=if(maxWidth<Float.MAX_VALUE) TextUtils.ellipsize(value,tp,maxWidth.coerceAtLeast(1f),TextUtils.TruncateAt.END).toString() else value
        tp.textAlign=if(center) Paint.Align.CENTER else Paint.Align.LEFT
        c.drawText(fitted,x,y-(tp.ascent()+tp.descent())/2,tp)
        tp.textAlign=Paint.Align.LEFT
    }
    private fun dateHeading(c: Canvas, day: String, y: Float, strip: MenuGeometry.ClassStrip,
                            maxWidth: Float) {
        text(c,Dates.label(day,"EEEE, MMMM d"),w/2,y,strip.dateFontSize,
            Color.rgb(199,199,199),center=true,maxWidth=maxWidth,typeface=medium)
    }
    private fun loadingSpinner(c: Canvas, x: Float, y: Float, size: Float) {
        val radius = size*.38f
        p.color = muted; p.style = Paint.Style.STROKE
        p.strokeWidth = max(2f,size*.09f); p.strokeCap = Paint.Cap.ROUND
        val angle = (SystemClock.uptimeMillis() % 1000L)*.36f
        c.drawArc(RectF(x-radius,y-radius,x+radius,y+radius),angle,250f,false,p)
        p.style = Paint.Style.FILL; p.strokeCap = Paint.Cap.BUTT
        postInvalidateOnAnimation()
    }
    private fun textBlock(c:Canvas,value:String,x:Float,y:Float,width:Float,size:Float,color:Int=muted) {
        val layout=makeLayout(value,width,size,color,false,false)
        c.save();c.translate(x,y);layout.draw(c);c.restore()
    }
    private fun button(c:Canvas,r:RectF,active:Boolean,inset:Float=5f) {
        fill(c,r,frame,7f)
        val inner=RectF(r).apply { this.inset(inset,inset) }
        fill(c,inner,if(active) selectedPanel else normalPanel,3f)
        stroke(c,r,if(active) lime else border,1.8f,7f)
    }
    // Same 20 x 84 point elongated chevron as the Apple targets; transpose
    // coordinates for the up/down version. x/y is the outer bounds origin.
    private fun overflowChevron(c:Canvas,x:Float,y:Float,leading:Boolean,vertical:Boolean=false) {
        val outer=if(leading) 17f else 3f
        val tip=if(leading) 3f else 17f
        val path=Path().apply {
            fun point(a:Float,b:Float,first:Boolean) {
                val px=x+if(vertical) b else a
                val py=y+if(vertical) a else b
                if(first) moveTo(px,py) else lineTo(px,py)
            }
            point(outer,3f,true);point(tip,42f,false);point(outer,81f,false)
        }
        p.color=Color.rgb(140,140,140);p.style=Paint.Style.STROKE
        p.strokeWidth=5f;p.strokeCap=Paint.Cap.ROUND;p.strokeJoin=Paint.Join.ROUND
        c.drawPath(path,p)
        p.style=Paint.Style.FILL;p.strokeCap=Paint.Cap.BUTT;p.strokeJoin=Paint.Join.MITER
    }
    private fun ink(active:Boolean) = if(active) Color.BLACK else Color.WHITE
    private fun headerIcon(c:Canvas,x:Float,y:Float,size:Float,active:Boolean,refresh:Boolean) {
        if(active) button(c,RectF(x,y,x+size,y+size),true,size*.1f)
        val color=if(active) Color.BLACK else Color.rgb(140,140,140)
        val cx=x+size/2;val cy=y+size/2;val r=size*.23f
        if(refresh) {
            p.style=Paint.Style.STROKE;p.color=color;p.strokeWidth=size*.048f;p.strokeCap=Paint.Cap.ROUND
            val a=RectF(cx-r,cy-r,cx+r,cy+r)
            c.drawArc(a,205f,153f,false,p);c.drawArc(a,25f,153f,false,p)
            p.style=Paint.Style.FILL;p.strokeCap=Paint.Cap.BUTT
            for(angle in listOf(358.0,178.0)) {
                val theta=Math.toRadians(angle)
                val tx=cx+r*cos(theta).toFloat();val ty=cy+r*sin(theta).toFloat()
                val dx=-sin(theta).toFloat(); val dy=cos(theta).toFloat()
                val tail=size*.13f
                val arrow=Path().apply {
                    moveTo(tx+dx*tail*.5f,ty+dy*tail*.5f)
                    lineTo(tx-dx*tail-dy*tail*.6f,ty-dy*tail+dx*tail*.6f)
                    lineTo(tx-dx*tail+dy*tail*.6f,ty-dy*tail-dx*tail*.6f);close()
                }
                p.color=color;c.drawPath(arrow,p)
            }
        } else {
            // Standard gear silhouette: eight teeth and a hollow center.
            val path=Path().apply {
                fillType=Path.FillType.EVEN_ODD
                for(i in 0 until 32) {
                    val angle=i*2.0*PI/32
                    val rad=if(i%4==1 || i%4==2) r*1.25f else r
                    val xx=cx+rad*cos(angle).toFloat();val yy=cy+rad*sin(angle).toFloat()
                    if(i==0) moveTo(xx,yy) else lineTo(xx,yy)
                }
                close();addCircle(cx,cy,r*.43f,Path.Direction.CW)
            }
            p.color=color;p.style=Paint.Style.FILL;c.drawPath(path,p)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        canvas.save();canvas.scale(unit,unit)
        when(model.screen) {
            Screen.TODAY -> today(canvas)
            Screen.ROSTER -> roster(canvas)
            Screen.PROGRAMMING -> programming(canvas)
            Screen.LAYOUT -> wheel(canvas)
            Screen.DISPLAY -> workout(canvas)
            Screen.SETTINGS -> settings(canvas)
        }
        canvas.restore()
    }
    private fun today(c:Canvas) {
        val strip=MenuGeometry.classes(w)
        val edge=MenuGeometry.EDGE;val bodyWidth=strip.width;val start=(w-bodyWidth)/2
        val count=strip.count;val gap=strip.gap
        val tileWidth=strip.tileWidth
        val scale=strip.scale
        val cs=scale*1.15f*MenuGeometry.CLASS_SHRINK
        val icon=strip.headerHeight
        val sideReserve=128f*scale
        dateHeading(c,model.today,edge+icon/2,strip,max(1f,w-2*edge-2*sideReserve))
        headerIcon(c,w-edge-icon,edge,icon,model.todayFocus==TodayFocus.SETTINGS,false)
        headerIcon(c,w-edge-icon*2-14*scale,edge,icon,model.todayFocus==TodayFocus.REFRESH,true)
        if(model.todayFocus==TodayFocus.REFRESH) {
            if(model.busy) loadingSpinner(c,edge+14*scale,edge+icon/2,28*scale)
            else if(model.message.isNotEmpty()) text(c,model.message,edge,edge+icon/2,14*scale,muted,maxWidth=114f*scale)
        }

        val y=strip.top
        val tileHeight=128*cs
        if(model.classes.isEmpty()) text(c,"No classes today",w/2,y+tileHeight/2,24*scale,muted,center=true)
        else {
            val window=MenuGeometry.rowWindow(model.classes.size,model.classIndex,classStart,count)
            classStart=window.start
            val cy=y+(tileHeight-MenuGeometry.CHEVRON_LENGTH)/2
            if(window.hasPrevious) overflowChevron(c,start-MenuGeometry.CHEVRON_OUTSET,cy,true)
            if(window.hasNext) overflowChevron(c,start+bodyWidth+MenuGeometry.CHEVRON_OUTSET-MenuGeometry.CHEVRON_THICKNESS,cy,false)
            for(i in window.start until window.end) {
                val item=model.classes[i]
                val x=start+(i-classStart)*(tileWidth+gap)
                val active=model.todayFocus==TodayFocus.CLASSES && model.classIndex==i
                button(c,RectF(x,y,x+tileWidth,y+tileHeight),active,5*cs)
                val cx=x+tileWidth/2
                text(c,item.time,cx,y+tileHeight*.27f,24*cs,ink(active),true,true,tileWidth-10*cs)
                text(c,item.name,cx,y+tileHeight*.51f,20.4f*cs,ink(active),false,true,tileWidth-10*cs)
                text(c,"${item.members.size} / ${item.capacity}",cx,y+tileHeight*.74f,17.6f*cs,ink(active),true,true)
            }
        }
        val wy=y+tileHeight+24*scale
        val active=model.todayFocus==TodayFocus.WORKOUT
        val height=68*scale
        button(c,RectF(start,wy,start+bodyWidth,wy+height),active,5*scale)
        text(c,"Workout",w/2,wy+height/2,24*scale,ink(active),true,true)
    }

    private fun roster(c:Canvas) {
        val session=model.selectedClass ?: return
        val edge=32f
        val scale=((w-64)/1120).coerceIn(.65f,1.5f)
        text(c,"${session.time} · ${session.name}",edge,edge+24*scale,32*scale,heavy=true,maxWidth=w*.61f)
        text(c,Dates.label(model.today,"EEEE, MMMM d"),edge,edge+55*scale,16*scale,muted)
        val count="${session.members.count { it.checkedIn }} / ${session.members.size} checked in"
        tp.textSize=20*scale;tp.typeface=bold
        text(c,count,w-edge-tp.measureText(count),edge+24*scale,20*scale,lime,true)
        val sample="Sample attendance";tp.textSize=14*scale;tp.typeface=regular
        text(c,sample,w-edge-tp.measureText(sample),edge+52*scale,14*scale,muted)
        val top=edge+83*scale
        val gh=h-top-edge
        if(session.members.isEmpty()) {
            text(c,"No members registered",w/2,top+gh/2,26*scale,muted,center=true);return
        }
        val grid=Grid.fit(session.members.size,w-2*edge,gh)
        val gx=(w-grid.width)/2;val gy=top+(gh-grid.height)/2
        session.members.forEachIndexed { i,member ->
            val side=grid.side;val x=gx+i%grid.columns*(side+grid.gap);val y=gy+i/grid.columns*(side+grid.gap)
            c.save();c.clipRect(x,y,x+side,y+side)
            fill(c,RectF(x,y,x+side,y+side),if(member.checkedIn) Color.rgb(33,46,23) else Color.rgb(15,15,15))
            val r=side*.32f;val cx=x+side/2;val cy=y+side*.38f
            val avatarBg=if(member.checkedIn) Color.rgb(51,51,51) else Color.rgb(32,32,32)
            val fg=if(member.checkedIn) Color.rgb(184,184,184) else Color.rgb(110,110,110)
            circle(c,cx,cy,r,avatarBg)
            circle(c,cx,cy-r*.26f,r*.23f,fg)
            p.color=fg;p.style=Paint.Style.FILL
            c.drawOval(RectF(cx-r*.48f,cy-r*.02f,cx+r*.48f,cy+r*.53f),p)
            circle(c,cx,cy,r,if(member.checkedIn) muted else Color.rgb(95,95,95),side*.014f)
            text(c,member.firstName,cx,y+side*.84f,side*.15f,if(member.checkedIn) Color.WHITE else Color.rgb(153,153,153),true,true,side*.9f)
            c.restore()
        }
    }

    private fun programming(c:Canvas) {
        val strip=MenuGeometry.dates(w)
        val width=strip.width;val x=(w-width)/2;val dateTop=strip.top;val gap=strip.gap
        val box=strip.tileWidth
        val scale=strip.trackScale
        val dateScale=strip.scale
        val dateHeight=strip.tileHeight
        model.dates.forEachIndexed { i,date ->
            val left=x+i*(box+gap);val active=model.date==date
            button(c,RectF(left,dateTop,left+box,dateTop+dateHeight),active,5*dateScale)
            val cx=left+box/2
            text(c,Dates.label(date,"EEE").uppercase(),cx,dateTop+dateHeight*.22f,13*dateScale,ink(active),true,true)
            text(c,Dates.label(date,"d"),cx,dateTop+dateHeight*.50f,32*dateScale,ink(active),true,true)
            text(c,Dates.label(date,"MMM").uppercase(),cx,dateTop+dateHeight*.79f,11*dateScale,ink(active),false,true)
        }
        val status=if(!model.busy && model.message.isNotEmpty())
            makeLayout(model.message,width,16*scale,muted,false,false) else null
        val statusHeight=if(model.busy) 28*scale else min(status?.height?.toFloat() ?: 0f,h*.25f)
        val rows=MenuGeometry.tracks(strip,h,statusHeight)
        val selected=model.tracks.indexOfFirst { it.id==model.trackID }.coerceAtLeast(0)
        val window=MenuGeometry.rowWindow(model.tracks.size,selected,trackStart,rows.capacity)
        trackStart=window.start
        for(i in window.start until window.end) {
            val track=model.tracks[i];val y=rows.top+(i-trackStart)*(rows.rowHeight+rows.gap);val active=track.id==model.trackID
            button(c,RectF(x,y,x+width,y+rows.rowHeight),active,5*scale)
            text(c,track.name,x+20*scale,y+rows.rowHeight/2,24*scale,ink(active),active,maxWidth=width-40*scale)
        }
        val cx=(w-MenuGeometry.CHEVRON_LENGTH)/2
        if(window.hasPrevious) overflowChevron(c,cx,rows.top-MenuGeometry.CHEVRON_OUTSET,true,true)
        if(window.hasNext) overflowChevron(c,cx,rows.top+rows.height(window.count)+MenuGeometry.CHEVRON_OUTSET-MenuGeometry.CHEVRON_THICKNESS,false,true)
        val statusBottom=h-rows.bottomReserve
        if(model.busy) loadingSpinner(c,w/2,statusBottom-statusHeight/2,28*scale)
        else if(status!=null) {
            c.save();c.clipRect(x,statusBottom-statusHeight,x+width,statusBottom)
            c.translate(x,statusBottom-statusHeight);status.draw(c);c.restore()
        }
    }

    fun animateWheel(direction:Int) {
        animator?.cancel()
        wheelOffset=direction.toFloat()
        animator=ValueAnimator.ofFloat(wheelOffset,0f).apply {
            duration=200;interpolator=AccelerateDecelerateInterpolator()
            addUpdateListener { wheelOffset=it.animatedValue as Float;invalidate() }
            start()
        }
    }
    private fun wheel(c:Canvas) {
        val slot=min(180f,min(h*.18f,w*.45f));val iconH=slot*.72f;val iconW=iconH*16/9
        val center=h/2;val top=center-slot*2.5f
        c.save();c.clipRect(0f,top,w,top+slot*5)
        for(i in -3..3) {
            val layout=Layout.at(model.layoutPosition+i)
            val y=center+(i+wheelOffset)*slot-iconH/2
            val x=(w-iconW)/2
            val active=i==0
            val faded=abs(i)==2 && !active
            val rect=RectF(x,y,x+iconW,y+iconH)
            fill(c,rect,frame,iconH*.09f)
            stroke(c,rect,if(active)lime else border,1.8f,iconH*.09f)
            val inset=iconH*.075f;val gap=iconH*.045f
            val pw=(iconW-2*inset-(layout.columns-1)*gap)/layout.columns
            val ph=(iconH-2*inset-(layout.rows-1)*gap)/layout.rows
            for(row in 0 until layout.rows) for(col in 0 until layout.columns) {
                val px=x+inset+col*(pw+gap);val py=y+inset+row*(ph+gap)
                fill(c,RectF(px,py,px+pw,py+ph),if(active) selectedPanel else if(faded) Color.rgb(54,54,54) else normalPanel,iconH*.034f)
            }
        }
        c.restore()
    }

    private fun settings(c:Canvas) {
        val width=min(820f,w-64);val x=(w-width)/2
        val scale=1.25f;var y=36f
        text(c,"Settings",x,y+24*scale,32*scale,heavy=true)
        y+=54*scale
        text(c,"Programming source",x,y+14*scale,18*scale,muted)
        y+=34*scale
        val labels=listOf("Local sample data","Google Drive","BTWB","Configure Google Drive")
        labels.forEachIndexed { i,label ->
            val active=model.settingRow==i
            val height=58*scale
            button(c,RectF(x,y,x+width,y+height),active,5*scale)
            text(c,label,x+20*scale,y+height/2,23*scale,ink(active),true,maxWidth=width-180)
            val selected=i==model.provider.ordinal
            val right=when { selected -> "✓"; i==2 -> "Not available"; i==3 -> "›"; else -> "" }
            tp.textSize=if(i==2) 15*scale else 24*scale;tp.typeface=regular
            text(c,right,x+width-22*scale-tp.measureText(right),y+height/2,tp.textSize,ink(active))
            y+=height+14*scale
        }
        if(model.busy) loadingSpinner(c,x+14*scale,y+14*scale,28*scale)
        else if(model.message.isNotEmpty()) textBlock(c,model.message,x,y,width,17*scale)
        text(c,"Attendance source: Local sample data",x,y+70*scale,15*scale,muted)
    }

    private data class TextKey(val id:String,val title:String,val body:String,val font:Float,val width:Int)
    private data class PaneText(val title:StaticLayout?,val body:StaticLayout,val gap:Float) {
        private val lineTops = List(body.lineCount) { body.getLineTop(it).toFloat() }
        fun scrollGeometry(paneHeight:Float) = PaneScrollGeometry.fitting(
            paneHeight, (title?.height ?: 0).toFloat(), gap, body.height.toFloat(), lineTops)
    }
    private val layouts=object:LinkedHashMap<TextKey,PaneText>(16,.75f,true) {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<TextKey,PaneText>?):Boolean = size>30
    }
    private fun makeLayout(text:String,width:Float,size:Float,color:Int,boldText:Boolean,lineSpacing:Boolean):StaticLayout {
        val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color=color;textSize=size;typeface=if(boldText)bold else regular
        }
        return StaticLayout.Builder.obtain(text,0,text.length,paint,width.toInt().coerceAtLeast(1))
            .setAlignment(TextAlignment.Alignment.ALIGN_NORMAL).setIncludePad(false)
            .setLineSpacing(if(lineSpacing)size*.14f else 0f,1f).build()
    }
    private fun paneText(page:WorkoutPage,font:Float,width:Float):PaneText {
        val key=TextKey(page.id,page.title,page.text,font,width.toInt())
        return layouts.getOrPut(key) {
            val title=if(page.title.isNotEmpty()) makeLayout(page.title,width,font*1.1f,lime,true,false) else null
            PaneText(title,makeLayout(page.text,width,font,Color.WHITE,false,true),if(title!=null)font*.55f else 0f)
        }
    }
    private val workoutHeaderHeight get() = MenuGeometry.classes(w).headerHeight
    private val workoutHeaderGap = 20f
    private fun paneRect(index:Int):RectF {
        val layout=model.display.layout;val outer=24f;val gap=20f
        val pw=(w-2*outer-(layout.columns-1)*gap)/layout.columns
        val paneTop=outer+workoutHeaderHeight+workoutHeaderGap
        val ph=(h-paneTop-outer-(layout.rows-1)*gap)/layout.rows
        val x=outer+index%layout.columns*(pw+gap);val y=paneTop+index/layout.columns*(ph+gap)
        return RectF(x,y,x+pw,y+ph)
    }
    fun measureSelectedPane():PaneScrollGeometry? {
        val state=model.display;val index=state.selected
        val page=state.page(index)?:return null
        val pane=state.panes[index];val rect=paneRect(index)
        if(state.layout.count>1) rect.inset(12f,12f)
        val layout=paneText(page,pane.position.font,rect.width()-24f)
        return layout.scrollGeometry(rect.height())
    }
    private fun workout(c:Canvas) {
        val state=model.display
        val strip=MenuGeometry.classes(w)
        dateHeading(c,model.workoutDate,24f+workoutHeaderHeight/2,strip,w-48f)
        if(state.pages.isEmpty()) {
            text(c,"No programming for this date.",w/2,(h+workoutHeaderHeight+workoutHeaderGap)/2,26f,muted,center=true);return
        }
        for(i in 0 until state.layout.count) {
            val page=state.page(i)?:continue
            val pane=state.panes[i];val edge=paneRect(i)
            val pad=if(state.layout.count>1)12f else 0f
            val rect=RectF(edge).apply { inset(pad,pad) }
            val layout=paneText(page,pane.position.font,rect.width()-24)
            val scroll=layout.scrollGeometry(rect.height())
            pane.position.scroll=scroll.snapped(pane.position.scroll)
            // Draw the pinned title at the same location regardless of scroll.
            layout.title?.let { title ->
                c.save();c.clipRect(rect.left,rect.top,rect.right-24,rect.bottom)
                c.translate(rect.left,rect.top)
                title.draw(c);c.restore()
            }
            // Clip body text to the space below the header so it can never
            // pass over the title while scrolling.
            if(scroll.viewport>0f) {
                val bodyY=rect.top+scroll.bodyTop
                c.save();c.clipRect(rect.left,bodyY,rect.right-24,rect.bottom)
                c.translate(rect.left,bodyY-pane.position.scroll)
                layout.body.draw(c);c.restore()
            }
            val adjusting=state.selected==i && state.adjusting
            if(state.layout.count>1 || adjusting) {
                val outline=RectF(edge)
                if(state.layout.count==1) outline.inset(-12f,-12f)
                stroke(c,outline,if(adjusting)lime else Color.rgb(96,96,96),1f)
            }
            if(state.selected==i && !adjusting) {
                val count=state.pages.size
                val diameter=min(9f,max(1f,(rect.height()-8)/(count*2)))
                val spacing=min(7f,diameter)
                val pageIndex=state.pages.indexOfFirst { it.id==page.id }
                val dx=rect.right-2-diameter/2
                for(n in 0 until count) circle(c,dx,rect.top+3+diameter/2+n*(diameter+spacing),
                    diameter/2,if(n==pageIndex)Color.rgb(184,184,184) else Color.rgb(94,94,94))
            }
        }
    }
}
