package dev.flowledger

import android.content.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import org.json.*

val cats=listOf("餐饮","交通","购物","居家","娱乐","其他")
private val defaults=mapOf("餐饮美食" to "餐饮","交通出行" to "交通","日用百货" to "购物","文化休闲" to "娱乐","住房物业" to "居家","咖啡" to "餐饮","外卖" to "餐饮","地铁" to "交通","打车" to "交通","超市" to "购物","电影" to "娱乐",
    "瑞幸" to "餐饮","星巴克" to "餐饮","麦当劳" to "餐饮","肯德基" to "餐饮","蜜雪冰城" to "餐饮","餐厅" to "餐饮",
    "滴滴" to "交通","公交" to "交通","停车费" to "交通","加油站" to "交通","铁路12306" to "交通",
    "便利店" to "购物","京东商城" to "购物","电费" to "居家","燃气费" to "居家","物业费" to "居家","影院" to "娱乐")
fun Context.rules()=settings().all.filterKeys{it.startsWith("rule:")}.mapKeys{it.key.removePrefix("rule:")}.mapValues{it.value.toString()}
fun classify(text:String,custom:Map<String,String>):String{
    for(map in listOf(custom,defaults)){
        val hit=map.keys.sorted().sortedByDescending{it.length}.firstOrNull{text.contains(it,true)}
        if(hit!=null)return map.getValue(hit)
    }
    return "未分类"
}

@Composable fun Choices(names:List<String>,selected:String,modifier:Modifier=Modifier,pick:(String)->Unit){
    Row(Modifier.padding(vertical=4.dp).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(10.dp)){
        names.forEach{n->FilterChip(selected==n,{pick(n)},{Text(n)},modifier=if(n=="导入")modifier else Modifier)}
    }
}
@Composable fun MoveMoney(close:()->Unit,save:(String,String,Long)->Unit){
    val accounts=androidx.compose.ui.platform.LocalContext.current.wallets()
    var from by remember{mutableStateOf("银行卡")}
    var to by remember{mutableStateOf("信用卡")}
    var value by remember{mutableStateOf("")}
    val n=Amount.parse(value,false)
    AlertDialog(onDismissRequest=close,title={Text("转账 · 今天")},text={
        Column(Modifier.verticalScroll(rememberScrollState())){
            Text("转出账户")
            Choices(accounts.drop(1),from){from=it}
            Text("转入账户")
            Choices(accounts.drop(1),to){to=it}
            OutlinedTextField(value,{value=it},label={Text("金额（元）")},singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
            Text(if(from==to)"请选择不同账户" else "$from → $to，不计收支")
        }
    },confirmButton={Button({save(from,to,n)},enabled=n>0 && from!=to){Text("确认转账")}},dismissButton={TextButton(close){Text("取消")}})
}
@Composable fun Rules(c:Context){
    var key by remember{mutableStateOf("")}
    var category by remember{mutableStateOf(cats.first())}
    val version=changed.intValue
    val rules=remember(version){c.rules()}
    Block{
        Text("商户关键词",style=MaterialTheme.typography.titleMedium)
        Text("新通知优先匹配自定义词，较长的词优先。两个账本共用。",fontSize=13.sp)
        OutlinedTextField(key,{key=it.take(24)},singleLine=true,label={Text("例如 便利店")})
        Choices(cats+c.labels("category"),category){category=it}
        TextButton({
            c.settings().edit().putString("rule:"+key.trim(),category).apply()
            changed.intValue++
            key=""
        },enabled=key.isNotBlank()){Text(if(key.trim() in rules)"更新规则" else "添加规则")}
        rules.forEach{(term,cat)->TextButton({
            c.settings().edit().remove("rule:$term").apply()
            changed.intValue++
        }){Text("$term → $cat    移除")}}
    }
}

fun snapshot(db:Ledger,demo:Boolean,c:Context):String{
    val sql=db.writableDatabase
    sql.beginTransaction()
    try{return encodeLedger(db,demo,c).also{sql.setTransactionSuccessful()}}
    finally{sql.endTransaction()}
}
private fun encodeLedger(db:Ledger,demo:Boolean,c:Context):String{
    val rows=JSONArray()
    val tags=mutableMapOf<Long,JSONArray>()
    db.readableDatabase.rawQuery("SELECT t.bill,t.shop,t.chosen,t.seq FROM merchant_tags t JOIN bills b ON t.bill=b.id WHERE b.demo=? AND b.state>=0",arrayOf(if(demo)"1" else "0")).use{cur->
        while(cur.moveToNext())tags[cur.getLong(0)]=JSONArray(listOf(cur.getString(1),cur.getString(2),cur.getLong(3)))
    }
    db.rows(demo).forEach{r->rows.put(JSONArray(listOf(r.time,r.source,r.cents,r.state,r.similar,r.category,r.note,r.account,r.target,r.refund,r.ref,tags[r.id])))}
    val prefs=JSONObject()
    c.settings().all.forEach{(key,value)->if(key.startsWith("opening:$demo:")||key.startsWith("budget:$demo:")||key.startsWith("sub:$demo:")||key.startsWith("rule:")||key=="learning:$demo") prefs.put(key,value)}
    return JSONObject().put("wallet",JSONArray(c.labels("wallet"))).put("category",JSONArray(c.labels("category"))).put("format","flow-1").put("demo",demo).put("rows",rows).put("settings",prefs).toString()
}
fun restore(db:Ledger,demo:Boolean,c:Context,json:String):Int{
    val data=JSONObject(json)
    require(data.getString("format")=="flow-1" && data.getBoolean("demo")==demo)
    val rows=data.getJSONArray("rows")
    val prefs=data.getJSONObject("settings")
    val editor=c.settings().edit()
    fun names(group:String):List<String>{
        val items=data.optJSONArray(group)?:return c.labels(group)
        require(items.length()<=2000)
        val labels=c.labels(group)+(0 until items.length()).map{items.getString(it).also{name->require(validLabel(name)&&name !in accounts)}}
        editor.putStringSet(group,labels.toSet())
        return labels.distinct()
    }
    names("category")
    val accounts=dev.flowledger.accounts+names("wallet")
    for(k in prefs.keys()){
        if(k.startsWith("sub:$demo:")){
            val plan=prefs.getString(k)
            require(k.substringAfterLast(":").length<=20 && plan.substringBefore(":").toInt() in 1..31 && plan.substringAfter(":").toLong() in 1L..9999999999L)
            if(!c.settings().contains(k))editor.putString(k,plan)
            continue
        }
        if(k.startsWith("rule:")){
            val label=prefs.getString(k)
            require(k.removePrefix("rule:").trim().length in 1..24 && validLabel(label))
            if(!c.settings().contains(k))editor.putString(k,label)
            continue
        }
        if(k=="learning:$demo"){editor.putBoolean(k,prefs.getBoolean(k));continue}
        val v=prefs.getLong(k)
        require(v in -9999999999L..9999999999L)
        require((k.startsWith("opening:$demo:") && k.substringAfterLast(":") in accounts.drop(1)) ||
            (k.startsWith("budget:$demo:") && v>=0 && java.time.YearMonth.parse(k.substringAfterLast(":")).year in 1..9999))
        editor.putLong(k,v)
    }
    val sql=db.writableDatabase
    sql.beginTransaction()
    try{
        require(db.rows(demo,true).isEmpty())
        require(c.settings().all.none{(k,v)->(k.startsWith("opening:$demo:")||k.startsWith("budget:$demo:")) && v!=0L})
        val pendingTags=sortedMapOf<Long,Triple<Long,String,String>>()
        for(i in 0 until rows.length()){
            val a=rows.getJSONArray(i)
            val n=a.getLong(2)
            val from=a.getString(7)
            val to=a.getString(8)
            val refund=a.getLong(9)
            require(a.getLong(0) in 0L..253402300799999L && a.getInt(1) in 0..3 && a.getInt(3) in 0..1)
            require(n!=0L && n in -9999999999L..9999999999L && from in accounts && refund in 0L..maxOf(0L,n))
            require(to.isEmpty() || (to in accounts.drop(1) && from in accounts.drop(1) && from!=to && n>0 && refund==0L && a.getInt(3)==1))
            require(a.getString(5).length<=24 && a.getString(6).length<=60)
            sql.execSQL("INSERT INTO bills(stamp,source,cents,state,similar,demo,category,note,account,target,refund,ref) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                arrayOf(a.getLong(0),a.getInt(1),n,a.getInt(3),if(a.getBoolean(4))1 else 0,if(demo)1 else 0,a.getString(5),a.getString(6),from,to,refund,a.optString(10,"").also{require(it.isEmpty()||it.matches(Regex("(id|fp):[a-f0-9]{64}"))) }))
            a.optJSONArray(11)?.let{tag->
                val name=tag.getString(0)
                val choice=tag.getString(1)
                val seq=tag.getLong(2)
                require(name.isNotBlank() && Merchants.clean(name)==name && choice.length<=24)
                require(seq>0 && seq !in pendingTags && (choice.isEmpty() || choice==a.getString(5)))
                val id=sql.compileStatement("SELECT last_insert_rowid()").use{it.simpleQueryForLong()}
                pendingTags[seq]=Triple(id,name,choice)
            }
        }
        pendingTags.values.forEach{(id,name,choice)->Learning.tag(sql,id,name,choice)}
        sql.setTransactionSuccessful()
    }finally{sql.endTransaction()}
    check(editor.commit()){"账单已恢复，设置写入失败"}
    return rows.length()
}

@Composable fun HabitPanel(ledger:Ledger,demo:Boolean,shops:Shops){
    val context=androidx.compose.ui.platform.LocalContext.current
    val enabled=ledger.learning(demo)
    var open by remember(demo){mutableStateOf(false)}
    var forget by remember(demo){mutableStateOf<String?>(null)}
    Block{
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            Text("分类习惯 · "+if(demo)"模拟" else "真实",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            Switch(enabled,{on->
                context.settings().edit().putBoolean("learning:$demo",on).apply()
                changed.intValue++
            })
        }
        Text("自定义关键词优先。最近 5 笔主动选分类的已确认支出中，最新选择至少出现两次且占三分之二，才用于新账。两个账本独立学习。",fontSize=13.sp)
        if(enabled)TextButton({open=true}){Text("查看习惯 · "+shops.habits.size+" 家商户")}
        else Text("已暂停学习和使用习惯，原有记录保留。")
    }
    if(open)AlertDialog(onDismissRequest={open=false},title={Text("商户分类习惯")},text={
        androidx.compose.foundation.lazy.LazyColumn{
            if(shops.habits.isEmpty())item{Text("记账时填写商户并点选分类，确认入账后即可积累样本。")}
            shops.habits.forEach{(name,h)->item{
                Text(name+" → "+h.category+" · "+h.votes+"/"+h.total)
                TextButton({forget=name}){Text((if(h.active)"已生效" else "学习中")+" · 忘记此商户")}
            }}
        }
    },confirmButton={TextButton({open=false}){Text("关闭")}},
      dismissButton={if(shops.habits.isNotEmpty())TextButton({forget=""}){Text("全部忘记")}})
    forget?.let{key->
        AlertDialog(onDismissRequest={forget=null},title={Text("忘记"+key.ifBlank{"本账本全部"}+"的分类习惯？")},
            text={Text("历史账单和分类不变。之后可以重新学习。")},
            confirmButton={TextButton({
                Learning.forget(ledger.writableDatabase,demo,key.ifBlank{null})
                forget=null
                changed.intValue++
            }){Text("确认忘记")}},dismissButton={TextButton({forget=null}){Text("取消")}})
    }
}

@Composable fun RecycleBin(db:Ledger,demo:Boolean){
    var open by remember(demo){mutableStateOf(false)}
    OutlinedButton({open=true},Modifier.fillMaxWidth()){Text("回收站")}
    if(open){
        val deleted=remember(demo,changed.intValue){db.trash(demo)}
        AlertDialog(onDismissRequest={open=false},title={Text("回收站 · "+deleted.size+" 笔")},text={
            androidx.compose.foundation.lazy.LazyColumn{
                item{Text("已删除的记录不计入统计或备份。恢复前请核对是否已补记。")}
                deleted.forEach{(id,label)->item(key=id){
                    Text(label)
                    TextButton({db.recover(id,demo);changed.intValue++}){Text("恢复此笔")}
                }}
            }
        },confirmButton={TextButton({open=false}){Text("关闭")}})
    }
}
