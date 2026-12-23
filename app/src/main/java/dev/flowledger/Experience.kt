package dev.flowledger

import androidx.activity.compose.BackHandler
import androidx.compose.ui.layout.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import kotlin.math.roundToInt
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

private val pine=Color(0xff087763)
@Composable fun ledgerColors() = if(isSystemInDarkTheme()) darkColorScheme(
    primary=Color(0xff87e4cb),onPrimary=Color(0xff00382e),
    secondaryContainer=Color(0xff204c43),onSecondaryContainer=Color(0xffbef7e6),
    background=Color(0xff0b1816),onBackground=Color(0xffe0eee9),
    surface=Color(0xff142623),onSurface=Color(0xffe0eee9),onSurfaceVariant=Color(0xffb1c8c1),
    surfaceContainer=Color(0xff192e29),surfaceContainerHigh=Color(0xff203731),
    outline=Color(0xff809891),outlineVariant=Color(0xff384d47)
) else lightColorScheme(
    primary=pine,onPrimary=Color.White,secondaryContainer=Color(0xffd9f3e9),
    onSecondaryContainer=Color(0xff075447),background=Color(0xfff2f6f4),
    onBackground=Color(0xff183933),surface=Color.White,onSurface=Color(0xff183933),
    onSurfaceVariant=Color(0xff536b66),surfaceContainer=Color(0xffeaf3ee),
    surfaceContainerHigh=Color(0xfff5faf7),outline=Color(0xff728a83),outlineVariant=Color(0xffceded7)
)

@Composable fun MountainCard(content:@Composable ColumnScope.()->Unit){
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
        .background(Brush.linearGradient(listOf(Color(0xff073f39),pine)))){
        Box(Modifier.matchParentSize()){Landscape()}
        Column(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=16.dp),content=content)
    }
}

internal data class Lesson(val panel:Int,val title:String,val hint:String)
internal val lessons=listOf(
    Lesson(0,"自动记账","点这里管理支付通知。你可以为每个渠道单独选择半自动或全自动。"),
    Lesson(2,"通知使用权","点「了解并授权」，阅读说明后再决定是否允许拾帐读取通知。"),
    Lesson(2,"导入旧账","在这里多选同一平台的截图，或按教程导入账单文件。确认前先检查重复。"),
    Lesson(0,"手动补记","点加号录入收支，也能修改日期、账户和分类。"),
    Lesson(3,"查看统计","在消费日历点选日期，查看当天明细。"),
    Lesson(4,"管理资产","在这里设置期初余额、核对账户和记录转账。")
)

@Composable internal fun GuideOverlay(step:Int,target:Rect?,access:Boolean,move:(Int)->Unit,finish:(Boolean)->Unit){
    val lesson=lessons[step]
    val hint=if(step!=1 || !access) lesson.hint else if(connected)
        "通知服务已连接。半自动需要确认，全自动会直接记下可信且不重复的支出。"
        else "已授权，正在等待系统连接。若长时间未连接，点这里检查通知使用权。"
    BackHandler { if(step>0)move(step-1) else finish(false) }
    var origin by remember{mutableStateOf(Offset.Zero)}
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned{origin=it.positionInRoot()}
        .pointerInput(Unit){awaitPointerEventScope{while(true)awaitPointerEvent().changes.forEach{it.consume()}}}){
        val density=androidx.compose.ui.platform.LocalDensity.current
        val w=constraints.maxWidth
        val h=constraints.maxHeight
        val gap=with(density){12.dp.roundToPx()}
        val point=target?.center?.minus(origin)?:Offset(w/2f,0f)
        val radius=if(target==null)0f else minOf(target.size.maxDimension/2+gap*.55f,w*.45f,h*.25f)
        val inset=minOf(radius+gap*.15f,w/2f,h/2f)
        val center=Offset(point.x.coerceIn(inset,w-inset),point.y.coerceIn(inset,h-inset))
        Canvas(Modifier.fillMaxSize()){
            val hole=Path().apply{addOval(Rect(center,radius))}
            clipPath(hole,ClipOp.Difference){
                drawRect(Color.Black.copy(alpha=.56f))
            }
            if(radius>0)drawCircle(Color(0xff94f6ce),radius,center,style=Stroke(3.dp.toPx()))
        }
        val below=center.y<h/2f
        val edge=if(below)center.y+radius+gap else center.y-radius-gap
        val room=if(below)h-edge else edge
        val available=with(density){(room-gap).coerceAtLeast(1f).toDp()}
        key(step){
            Surface(Modifier.padding(horizontal=12.dp)
                .layout{measurable,c->
                    val box=measurable.measure(c.copy(minWidth=0,minHeight=0))
                    val x=(center.x-box.width/2-gap).roundToInt().coerceIn(0,(w-box.width-2*gap).coerceAtLeast(0))
                    val y=(if(below)edge else edge-box.height).roundToInt().coerceIn(0,(h-box.height).coerceAtLeast(0))
                    layout(c.maxWidth,c.maxHeight){box.place(x,y)}
                }.widthIn(max=300.dp).heightIn(max=available)
                .semantics{paneTitle=lesson.title},shape=RoundedCornerShape(20.dp),shadowElevation=5.dp){
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=16.dp,vertical=6.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text("${step+1}/${lessons.size}   "+lesson.title,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                        TextButton({finish(false)}){Text("跳过")}
                    }
                    Text(hint,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth().padding(top=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        if(step>0)TextButton({move(step-1)}){Text("上一步")}
                        val last=step==lessons.lastIndex
                        Button({if(last)finish(false) else move(step+1)},Modifier.weight(1f)){Text(if(last)"完成" else "下一步")}
                    }
                }
            }
        }
    }
}

@Composable fun LedgerNav(panel:Int,anchor:(Int)->Modifier,select:(Int)->Unit){
    NavigationBar(containerColor=MaterialTheme.colorScheme.surface,windowInsets=WindowInsets(0)){
        listOf("首页" to 0,"统计" to 3,"记一笔" to -1,"资产" to 4,"我的" to 2).forEach{(label,id)->
            if(id<0) FloatingActionButton({select(id)},modifier=anchor(3),containerColor=pine,contentColor=Color.White,
                elevation=FloatingActionButtonDefaults.elevation(2.dp)){
                Icon(Icons.Default.Add,label,Modifier.size(30.dp))
            } else NavigationBarItem(
                modifier=when(id){3->anchor(4);4->anchor(5);else->Modifier},selected=panel==id || (id==0 && panel==1),onClick={select(id)},
                icon={NavIcon(id)},label={Text(label)}
            )
        }
    }
}

@Composable private fun NavIcon(id:Int){
    val ink=LocalContentColor.current
    when(id){
        3->Canvas(Modifier.size(24.dp)){
            val u=size.width/24
            listOf(11f,4f,8f).forEachIndexed{i,y->
                drawRoundRect(ink,Offset((3+7*i)*u,y*u),Size(4*u,(21-y)*u),CornerRadius(u))
            }
        }
        4->Canvas(Modifier.size(24.dp)){
            val u=size.width/24
            drawRoundRect(ink,Offset(2*u,5*u),Size(19*u,15*u),CornerRadius(3*u),style=Stroke(2*u))
            drawLine(ink,Offset(3*u,9*u),Offset(21*u,9*u),2*u)
            drawCircle(ink,1.6f*u,Offset(16*u,14.5f*u))
        }
        else->Icon(if(id==0)Icons.Default.Home else Icons.Default.Person,null)
    }
}
