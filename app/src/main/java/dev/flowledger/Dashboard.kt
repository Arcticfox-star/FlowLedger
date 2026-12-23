package dev.flowledger

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import java.time.*
import java.util.Locale
import kotlin.math.abs

val accounts=listOf("未分配","现金","微信零钱","支付宝余额","银行卡","信用卡")
fun decimal(n:Long)=String.format(Locale.ROOT,"%d.%02d",abs(n)/100,abs(n)%100)
private val palette=listOf(0xff0f9e82,0xffee9960,0xff698eda,0xffad83ce,0xffd17589,0xff67bac1,0xff819284).map{Color(it)}

@Composable fun Landscape(){
    Canvas(Modifier.fillMaxSize()){
        val w=size.width
        val h=size.height
        drawCircle(Color(0xffffdc98),h*.109f,Offset(w*.84f,h*.43f))
        listOf(0xff429d89,0xff237c6d,0xff105c51).forEachIndexed{i,c->
            val y=h*(.44f+i*.15f)
            drawPath(Path().apply{
                moveTo(w,y)
                cubicTo(w*.86f,y-h*.02f,w*.76f,y+h*.31f,w*.52f,y+h*.27f)
                lineTo(0f,h)
                lineTo(w,h)
                close()
            },Color(c))
        }
    }
}
@Composable fun Breakdown(bills:List<Bill>,month:YearMonth){
    val expense=bills.filter{it.cents>0}
    val total=expense.sumOf{it.cents}
    if(total==0L){Block{Text("这个月还没有支出")};return}
    val groups=expense.groupBy{it.category}.mapValues{it.value.sumOf{b->b.cents}}.toList().sortedByDescending{it.second}
    val daily=LongArray(month.lengthOfMonth())
    expense.forEach{daily[Instant.ofEpochMilli(it.time).atZone(ZoneId.systemDefault()).dayOfMonth-1]+=it.cents}
    val peak=daily.maxOrNull()!!
    Block{
        Text("每日支出",style=MaterialTheme.typography.titleMedium)
        Text("最高  "+(daily.indexOf(peak)+1)+" 日    "+cash(peak))
        Canvas(Modifier.fillMaxWidth().height(96.dp)){
            val step=size.width/daily.size
            daily.forEachIndexed{i,n->
                val height=size.height*n/peak
                drawRect(if(n==peak)Color(0xff149c81) else Color(0xff84ccba),Offset(step*i,size.height-height),Size(step*.72f,height))
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            listOf(1,8,15,22,daily.size).forEach{Text("$it 日",fontSize=11.sp)}
        }
    }
    Spacer(Modifier.height(15.dp))
    Block{
        Text("支出构成",style=MaterialTheme.typography.titleMedium)
        Box(Modifier.fillMaxWidth().padding(12.dp),contentAlignment=Alignment.Center){
            Canvas(Modifier.size(148.dp)){
                var start= -90f
                groups.forEachIndexed{i,g->
                    val sweep=360f*g.second/total
                    drawArc(palette[i%palette.size],start,sweep,false,style=Stroke(15.dp.toPx()))
                    start+=sweep
                }
            }
            Text(cash(total),fontSize=14.sp)
        }
        groups.forEachIndexed{i,g->
            Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
                Text("●  ",color=palette[i%palette.size])
                Text(g.first,Modifier.weight(1f))
                Text(String.format(Locale.ROOT,"%.1f%%    ",g.second*100.0/total))
                Text(cash(g.second))
            }
        }
    }
}

@Composable fun SetValue(title:String,value:Long,signed:Boolean,close:()->Unit,maximum:Long?=null,save:(Long)->Unit){
    var amount by remember{mutableStateOf(if(value==0L)"" else decimal(value))}
    var debt by remember{mutableStateOf(value<0)}
    val cents=Amount.parse(amount,debt)
    AlertDialog(onDismissRequest=close,title={Text(title)},text={
        Column{
            OutlinedTextField(amount,{amount=it},label={Text("金额（元）")},singleLine=true,
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
            if(signed) Row(verticalAlignment=Alignment.CenterVertically){Checkbox(debt,{debt=it});Text("期初为负债")}
            Text(if(maximum!=null)"冲减原账单月份。填 0 取消退款。" else if(signed)"输入第一笔账单之前的余额。" else "仅设置所选月份。输入 0 取消预算。",fontSize=13.sp)
        }
    },confirmButton={Button({save(cents)},enabled=(maximum==null || cents<=maximum) && (cents!=0L || amount in listOf("0","0.0","0.00"))){Text("保存")}},
    dismissButton={TextButton(close){Text("取消")}})
}

@Composable fun Reconcile(name:String, balance:Long){
    var show by remember(name){mutableStateOf(false)}
    TextButton({show=true}){Text("核对余额")}
    if(show){
        var amount by remember{mutableStateOf("")}
        var debt by remember{mutableStateOf(balance<0)}
        val actual=Amount.parse(amount,debt)
        AlertDialog(onDismissRequest={show=false},title={Text(name+" · 对账")},text={
            Column{
                Text("账面余额 "+cash(balance))
                OutlinedTextField(amount,{amount=it},label={Text("实际金额")},singleLine=true,
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(debt,{debt=it});Text("实际为负债")}
                if(actual!=0L || amount in listOf("0","0.0","0.00")){
                    Text(if(actual==balance)"余额一致" else "实际减账面  "+cash(actual-balance))
                    Text("只核对，不改账。请检查待确认、未分配、退款和期初余额。",fontSize=13.sp)
                }
            }
        },confirmButton={TextButton({show=false}){Text("关闭")}})
    }
}
