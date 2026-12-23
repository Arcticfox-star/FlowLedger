package dev.flowledger

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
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
    Lesson(0,"欢迎使用拾帐","上方查看本月收支和预算。点右上角「自动记账」记录新消费，也可以点底部 ＋ 手动记一笔。"),
    Lesson(2,"先开启支付通知监听","在「我的 → 自动」点「了解并授权」，在系统中允许拾帐读取通知。按渠道选择半自动（先确认）或全自动（直接入账）。"),
    Lesson(2,"有旧账？按需导入","在「我的 → 导入」选择解压后的微信 XLSX、CSV 或支付宝 CSV。预览并核对重复项后再确认。只记新消费可跳过。"),
    Lesson(3,"查看消费趋势","在「统计」切换月份，点日历中的日期查看当天明细。"),
    Lesson(4,"核对账户余额","在「资产」设置期初余额、记录转账。以后可从「我的 → 偏好」重新查看引导。")
)

@Composable internal fun GuideOverlay(step:Int,move:(Int)->Unit,finish:(Boolean)->Unit){
    val lesson=lessons[step]
    androidx.compose.ui.window.Dialog(
        onDismissRequest={if(step>0)move(step-1) else finish(false)},
        properties=androidx.compose.ui.window.DialogProperties(
            dismissOnClickOutside=false,usePlatformDefaultWidth=false)
    ){
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(14.dp),contentAlignment=Alignment.BottomCenter){
            Surface(Modifier.widthIn(max=480.dp).fillMaxWidth(),shape=RoundedCornerShape(24.dp),shadowElevation=10.dp){
                Column(Modifier.padding(horizontal=20.dp,vertical=12.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text("${step+1} / ${lessons.size}",color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        TextButton({finish(false)}){Text("跳过")}
                    }
                    key(step){
                        Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())){
                            Text(lesson.title,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Text(lesson.hint,lineHeight=23.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top=12.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        if(step>0) TextButton({move(step-1)}){Text("上一步")}
                        val last=step==lessons.lastIndex
                        Button({if(last)finish(true) else move(step+1)},Modifier.weight(1f)){
                            Text(if(last)"去设置自动记账" else "下一步")
                        }
                    }
                }
            }
        }
    }
}

@Composable fun LedgerNav(panel:Int,select:(Int)->Unit){
    NavigationBar(containerColor=MaterialTheme.colorScheme.surface,windowInsets=WindowInsets(0)){
        listOf("首页" to 0,"统计" to 3,"记一笔" to -1,"资产" to 4,"我的" to 2).forEach{(label,id)->
            if(id<0) FloatingActionButton({select(id)},containerColor=pine,contentColor=Color.White,
                elevation=FloatingActionButtonDefaults.elevation(2.dp)){
                Icon(Icons.Default.Add,label,Modifier.size(30.dp))
            } else NavigationBarItem(
                selected=panel==id || (id==0 && panel==1),onClick={select(id)},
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
