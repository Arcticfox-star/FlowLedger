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

private data class Lesson(val title:String,val hint:String,val label:String,val value:String,val foot:String)
private val lessons=listOf(
    Lesson("从第一笔开始","点底部的 ＋，输入金额、选好分类，再点保存。想先练习，可以在首页右上角切换到模拟账本。",
        "餐饮   ·   午餐","− ¥ 26.00","首页   /   记一笔"),
    Lesson("自动记账，由你决定","在「我的 → 自动」按渠道选择模式。半自动会先放进待确认，全自动可直接入账。只有你主动授权后，拾账才能读取支付通知。",
        "微信支付   ·   半自动","待确认  1 笔","核对金额后，点确认入账"),
    Lesson("旧账也能带回来","在「我的 → 导入」选择微信或支付宝账单。先看预览，核对疑似重复项。需要撤销时，从导入历史选择批次。",
        "历史账单   ·   12 笔","新增  10 笔","另有 2 笔需要核对")
)

@Composable fun Welcome(replay:Boolean,finish:()->Unit){
    var step by rememberSaveable { mutableIntStateOf(0) }
    BackHandler { if(step>0) step-- else finish() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=24.dp)){
        Row(Modifier.fillMaxWidth().padding(top=12.dp),verticalAlignment=Alignment.CenterVertically){
            Text("拾账",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(finish){Text(if(replay)"关闭引导" else "跳过")}
        }
        Crossfade(step,Modifier.weight(1f),label="新手引导"){index->
            val lesson=lessons[index]
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical=20.dp),
                verticalArrangement=Arrangement.Center){
                MountainCard{
                    Text("示例    /    "+lesson.label,color=Color.White)
                    Spacer(Modifier.height(34.dp))
                    Text(lesson.value,color=Color.White,fontSize=28.sp,fontWeight=FontWeight.Bold)
                    Spacer(Modifier.height(30.dp))
                    Text(lesson.foot,color=Color.White,style=MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(32.dp))
                Text("0"+(index+1)+"   /   03",color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(lesson.title,style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                Text(lesson.hint,lineHeight=27.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.padding(vertical=18.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
            if(step>0) OutlinedButton({step--},Modifier.heightIn(min=52.dp)){Text("上一步")}
            Button({if(step<lessons.lastIndex) step++ else finish()},Modifier.weight(1f).heightIn(min=52.dp)){
                Text(if(step<lessons.lastIndex)"下一步" else if(replay)"完成" else "进入拾账")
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
