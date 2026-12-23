package dev.flowledger

import android.app.Activity
import android.content.Context
import android.view.WindowManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import java.time.*

private fun Bill.localDay()=Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
fun Bill.matchesFilters(q:String,type:String,day:Int):Boolean{
    if(day!=0 && localDay().dayOfMonth!=day)return false
    if(!(category+" "+note+" "+account+" "+target+" "+decimal(cents)+" "+decimal(net)).contains(q.trim(),true))return false
    return when(type){
        "全部"->true
        "支出"->target.isEmpty()&&cents>0
        "收入"->cents<0
        "转账"->target.isNotEmpty()
        "导入"->ref.isNotBlank()
        else->sources.getOrNull(source)==type
    }
}
@Composable fun CalendarView(m:YearMonth,bills:List<Bill>,select:(Int)->Unit){
    val sums=bills.groupBy{it.localDay().dayOfMonth}.mapValues{it.value.sumOf{r->r.net.coerceAtLeast(0)}}
    val peak=sums.values.maxOrNull()?.coerceAtLeast(1L)?:1L
    val offset=m.atDay(1).dayOfWeek.value-1
    Block{
        Text("消费日历",style=MaterialTheme.typography.titleMedium)
        Text("颜色越深支出越多。点日期查看当天明细。",fontSize=12.sp)
        Row{ "一二三四五六日".forEach{Box(Modifier.weight(1f),contentAlignment=Alignment.Center){Text(it.toString())}} }
        repeat((offset+m.lengthOfMonth()+6)/7){week->
            Row{
                repeat(7){i->
                    val day=week*7+i-offset+1
                    val n=sums[day]?:0L
                    val active=day in 1..m.lengthOfMonth()
                    Box(Modifier.weight(1f).padding(1.dp).height(38.dp).background(MaterialTheme.colorScheme.primary.copy(alpha=if(n==0L)0f else .08f+.34f*n/peak),MaterialTheme.shapes.small).clickable(enabled=active){select(day)},contentAlignment=Alignment.Center){
                        if(active)Text(day.toString())
                    }
                }
            }
        }
    }
}
@Composable fun Reports(rows:List<Bill>,m:YearMonth){
    var range by remember{mutableStateOf("月报")}
    val end=minOf(m.atEndOfMonth(),LocalDate.now())
    val start=when(range){
        "周报"->end.minusDays(6)
        "年报"->m.atDay(1).withDayOfYear(1)
        else->m.atDay(1)
    }
    val until=if(range=="年报")minOf(m.atEndOfMonth().withMonth(12).withDayOfMonth(31),LocalDate.now()) else end
    val data=rows.filter{it.state==1 && it.target.isBlank() && it.localDay() in start..until}
    val spending=data.filter{it.net>0}
    val top=spending.groupBy{it.category}.mapValues{it.value.sumOf{b->b.net}}.maxByOrNull{it.value}
    Block{
        Choices(listOf("周报","月报","年报"),range){range=it}
        Text("$start 至 $until",fontSize=13.sp)
        Text("收入 "+cash(-data.sumOf{it.net.coerceAtMost(0)})+"   支出 "+cash(spending.sumOf{it.net}))
        Text("结余 "+cash(-data.sumOf{it.net}))
        if(top!=null)Text("支出最多 · "+top.key+" "+cash(top.value))
        Text("下方图表仅展示所选月份",fontSize=12.sp)
    }
}
@Composable fun WindowPrivacy(a:Activity){
    val version=changed.intValue
    val secure=remember(version){a.settings().getBoolean("shield",false)||a.settings().getBoolean("lock",false)}
    SideEffect{
        if(secure)a.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else a.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
@Composable fun Recurring(c:Context,demo:Boolean){
    var name by remember{mutableStateOf("")}
    var day by remember{mutableStateOf("1")}
    var value by remember{mutableStateOf("")}
    val v=changed.intValue
    val prefix="sub:$demo:"
    val plans=remember(v,demo){c.settings().all.filterKeys{it.startsWith(prefix)}}
    val today=LocalDate.now()
    val n=Amount.parse(value,false)
    Block{
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("防截屏与录屏",Modifier.weight(1f))
            Switch(c.settings().getBoolean("shield",false),{c.settings().edit().putBoolean("shield",it).apply();changed.intValue++})
        }
        Text("应用锁启用时，防截屏同时生效。",fontSize=12.sp)
    }
    Spacer(Modifier.height(15.dp))
    Block{
        Text("固定支出与订阅",style=MaterialTheme.typography.titleMedium)
        Text("每月预计 "+cash(plans.values.sumOf{it.toString().substringAfter(":").toLong()})+" · 仅作计划，不自动扣费或入账",fontSize=13.sp)
        plans.forEach{(key,data)->
            val due=data.toString().substringBefore(":").toInt()
            val whenDue=today.withDayOfMonth(minOf(due,today.lengthOfMonth()))
            val next=if(whenDue>=today)whenDue else today.plusMonths(1).let{it.withDayOfMonth(minOf(it.lengthOfMonth(),due))}
            Text(key.removePrefix(prefix)+" · "+cash(data.toString().substringAfter(":").toLong())+" · "+next)
            TextButton({c.settings().edit().remove(key).apply();changed.intValue++}){Text("移除计划")}
        }
        OutlinedTextField(name,{name=it.take(20)},label={Text("名称")},singleLine=true)
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            OutlinedTextField(value,{value=it},label={Text("金额")},modifier=Modifier.weight(1f),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),singleLine=true)
            OutlinedTextField(day,{day=it.take(2)},label={Text("每月几号")},modifier=Modifier.weight(1f),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
        }
        TextButton({
            c.settings().edit().putString(prefix+name.trim(),"$day:$n").apply()
            name="";value="";changed.intValue++
        },enabled=name.isNotBlank()&&n>0&&(day.toIntOrNull()?:0) in 1..31){Text(if(prefix+name.trim() in plans)"更新计划" else "添加计划")}
    }
}
