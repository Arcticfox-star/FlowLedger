package dev.flowledger

import android.content.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val shortTime=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")
private fun date(t:Long)=Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())
private fun show(t:Long)=shortTime.format(date(t))
internal data class Candidate(val e:Statement.Entry,val matches:List<Bill>,val review:Boolean,val category:String,val reason:String,val shop:String)
internal class Preview @JvmOverloads constructor(val file:Statement,val old:List<Bill>,rules:Map<String,String>,val shops:Shops=Shops()){
    val items=mutableListOf<Candidate>()
    val skipped=file.skipped.toMutableList()
    init {
        val ids=old.filter{it.ref.isNotEmpty()}.groupBy{it.ref}
        val byAmount=old.filter{it.state>=0 && it.target.isEmpty()}.groupBy{it.cents to (it.time/600000)}
        val copies=file.entries.groupingBy{it.key}.eachCount()

        val uncertain=mutableSetOf<Int>()
        val recent=mutableMapOf<Pair<Long,String>,Statement.Entry>()
        val minuteAmounts=mutableMapOf<Pair<Long,Long>,Int>()
        for(row in file.entries.sortedBy{it.time}){
            if(row.key.startsWith("fp:") && row.hint=="截图"){
                val first=minuteAmounts.put(row.cents to (row.time/60000),row.line)
                if(first!=null){uncertain.add(first);uncertain.add(row.line)}
            }
            val group=row.cents to Merchants.key(row.merchant.orEmpty())
            val last=recent.put(group,row)
            if(last!=null && row.time-last.time<=600000 && (last.key.startsWith("fp:")||row.key.startsWith("fp:"))){
                uncertain.add(last.line)
                uncertain.add(row.line)
            }
        }
        for(e in file.entries){
            val exact=ids[e.key].orEmpty()
            if(exact.any{it.state==-2}){
                skipped.add("第 "+e.line+" 行 · 回收站已有该记录，可前往恢复")
                continue
            }
            if(e.key.startsWith("id:") && exact.isNotEmpty()){
                skipped.add("第 "+e.line+" 行 · 已有相同订单"+if(exact.first().cents!=e.cents)"，金额变化请查原单" else "")
                continue
            }
            val shop=Merchants.clean(e.merchant.orEmpty())
            val slot=e.time/600000
            val matches=(slot-1..slot+1).asSequence().flatMap{byAmount[e.cents to it].orEmpty().asSequence()}.filter{
                abs(it.time-e.time)<=600000 && !(it.ref.startsWith("id:")&&e.key.startsWith("id:") && it.source==file.source)
            }.sortedWith(compareByDescending<Bill>{it.ref.isBlank()}.thenByDescending{Merchants.same(shop,shops.names[it.id].orEmpty())}
                .thenBy{abs(it.time-e.time)}).take(6).toList()
            val cat=if(e.cents<0)Suggestion("其他","收入") else Merchants.suggest(shop,e.note+" "+e.hint,rules,shops.habits)
            items.add(Candidate(e,matches, e.line in uncertain||matches.isNotEmpty()||exact.isNotEmpty()||copies.getValue(e.key)>1,cat.category,cat.reason,shop))
        }
    }
}

// Negative choice skips, zero inserts, positive links a single selected existing row.
private fun commit(db:Ledger,demo:Boolean,p:Preview,choices:Map<Int,Long>):YearMonth{
    val sql=db.writableDatabase
    val used=mutableSetOf<Long>()
    var latest=0L
    sql.beginTransaction()
    try{
        check(db.rows(demo,true)==p.old)
        val batch=History.begin(sql,demo,p.file.source,choices.values)
        for(row in p.items){
            val e=row.e
            val action=choices.getValue(e.line)
            if(action<0)continue
            latest=maxOf(latest,e.time)
            val v=ContentValues().apply{put("ref",e.key)}
            if(action==0L){
                v.apply{
                    put("demo",if(demo)1 else 0);put("stamp",e.time);put("source",p.file.source)
                    put("cents",e.cents);put("state",1);put("similar",0);put("account",e.account)
                    put("note",e.note);put("category",row.category)
                }
                val id=sql.insertOrThrow("bills",null,v)
                if(row.shop.isNotBlank())Learning.tag(sql,id,row.shop)
                sql.execSQL(History.inserted,arrayOf(batch,id))
            }else{
                check(used.add(action))
                val b=row.matches.single{it.id==action && it.ref.isBlank()}
                sql.compileStatement(History.capture).use{
                    it.bindLong(1,batch);it.bindLong(2,action)
                    check(it.executeInsert()!=-1L)
                }
                if(row.shop.isNotBlank() && action !in p.shops.names){
                    Learning.tag(sql,action,row.shop)
                    sql.execSQL("INSERT INTO linked_shops(batch,bill) VALUES(?,?)",arrayOf(batch,action))
                }
                if(b.note.isBlank())v.put("note",e.note)
                if(b.category=="未分类")v.put("category",row.category)
                if(b.account=="未分配")v.put("account",e.account)
                v.put("state",1)
                v.put("source",p.file.source)
                check(sql.update("bills",v,"id=?",arrayOf(action.toString()))==1)
                // The import update itself is part of this batch, not a later edit.
                sql.execSQL("UPDATE changes SET dirty=0 WHERE batch=? AND bill=?",arrayOf(batch,action))
                latest=maxOf(latest,b.time)
            }
        }
        check(latest>0)
        sql.setTransactionSuccessful()
    }finally{sql.endTransaction()}
    return YearMonth.from(date(latest))
}

@Composable fun importControl(demo:Boolean,done:(YearMonth)->Unit):@Composable ColumnScope.()->Unit{
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    var preview by remember{mutableStateOf<Preview?>(null)}
    var busy by remember{mutableStateOf(false)}
    var info by remember(demo){mutableStateOf("")}
    var previous by remember{mutableStateOf<ScanBatch?>(null)}
    var drafts by remember{mutableStateOf<ScanBatch?>(null)}
    val imagePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(uris.size>10)info="一次最多选择 10 张，请分批导入。"
        else if(uris.isNotEmpty()){
            busy=true
            info=""
            scope.launch{
                try{ drafts=withContext(Dispatchers.IO){readScreens(c,uris)} }
                catch(e:Exception){
                    info=if(e is IllegalArgumentException && e.message?.startsWith("请")==true)e.message!! else "截图读取失败，请分批重试。"
                }finally{busy=false}
            }
        }
    }
    drafts?.let{rows->
        ReceiptReview(rows,{drafts=null}){file,edited->
            previous=edited
            drafts=null
            busy=true
            scope.launch{
                try{
                    preview=withContext(Dispatchers.IO){
                        Ledger(c).use{Preview(file,it.rows(demo,true),c.rules(),it.shops(demo))}
                    }
                }catch(e:Exception){previous=null;info="预览失败，未写入账本。请重试。"}
                finally{busy=false}
            }
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null){
            busy=true
            scope.launch{
                try{
                    preview=withContext(Dispatchers.IO){
                        val file=requireNotNull(c.contentResolver.openInputStream(uri)).use{Statement.parse(it)}
                        Ledger(c).use{Preview(file,it.rows(demo,true),c.rules(),it.shops(demo))}
                    }
                }catch(e:Exception){
                    info=if(e is IllegalArgumentException && e.message?.startsWith("请")==true)e.message!! else "文件读取失败。请选择已解压的微信 XLSX / CSV 或支付宝 CSV，限 12 MB、3 万行。"
                }finally{busy=false}
            }
        }
    }
    if(busy)AlertDialog(onDismissRequest={},confirmButton={},text={Text("正在本机处理账单…")})
    preview?.let{p->
        val choices=remember(p){mutableStateMapOf<Int,Long>().apply{p.items.forEach{put(it.e.line,if(it.review)-1L else 0L)}}}
        var tab by remember(p){mutableStateOf(when{p.items.isEmpty()->"已跳过";p.items.any{it.review}->"核对";else->"新增"})}
        val selected=p.items.filter{choices.getValue(it.e.line)>=0}
        val added=selected.filter{choices[it.e.line]==0L}
        val links=selected.size-added.size
        val newMoney=selected.filter{r->choices[r.e.line]==0L||r.matches.any{it.id==choices[r.e.line]&&it.state==0}}
        val spend=newMoney.sumOf{it.e.cents.coerceAtLeast(0)}
        val income=newMoney.sumOf{(-it.e.cents).coerceAtLeast(0)}
        fun closePreview(){ if(!busy){preview=null;drafts=previous;previous=null} }
        Dialog(onDismissRequest={closePreview()},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize()){
                Column(Modifier.safeDrawingPadding().padding(16.dp)){
                    Text(sources[p.file.source]+" · "+if(demo)"模拟导入" else "本地导入",style=MaterialTheme.typography.titleLarge)
                    Choices(listOf("核对","新增","已跳过"),tab){tab=it}
                    val subset=p.items.filter{it.review==(tab=="核对")}
                    key(tab){
                        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)){
                            item{
                                Row(Modifier.fillMaxWidth().padding(top=10.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    listOf("新增" to added.size,"合并" to links,"核对组" to p.items.count{it.review}).forEach{(name,n)->
                                        Surface(Modifier.weight(1f),shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.secondaryContainer){
                                            Column(Modifier.padding(10.dp)){
                                                Text(name,style=MaterialTheme.typography.labelMedium)
                                                Text(n.toString(),style=MaterialTheme.typography.titleLarge)
                                            }
                                        }
                                    }
                                }
                                Text("本批重复 "+p.file.duplicates+" 笔  ·  跳过 "+(p.skipped.size+p.items.size-selected.size)+" 笔",
                                    Modifier.padding(vertical=4.dp),style=MaterialTheme.typography.bodySmall)
                                Text("新增支出 "+cash(spend)+"   收入 "+cash(income),fontSize=14.sp)
                                Text(when(tab){
                                    "核对"->"同额前后 10 分钟或缺单号冲突默认跳过。合并将确认原单，保留时间、备注和已选账户。"
                                    "新增"->"默认选中。点击取消不需要的明细。按手机本地时间解析。"
                                    else->"相同订单不重复入账。退款、转账等请手动核对。"
                                },fontSize=13.sp)
                                if(tab=="新增")Row{
                                    TextButton({subset.forEach{choices[it.e.line]=0L}}){Text("全选")}
                                    TextButton({subset.forEach{choices[it.e.line]=-1L}}){Text("全不选")}
                                }
                            }
                            if(tab=="已跳过")items(p.skipped){Text(it,Modifier.padding(vertical=6.dp))}
                            else {
                                if(subset.isEmpty())item{Text("此组没有记录",Modifier.padding(18.dp))}
                                items(subset,key={it.e.line}){r->
                                    val e=r.e
                                    val action=choices.getValue(e.line)
                                    HorizontalDivider(Modifier.padding(vertical=10.dp))
                                    Text(show(e.time)+"  "+(if(e.cents>0)"支出 " else "收入 ")+cash(abs(e.cents)),fontSize=14.sp)
                                    Text(e.note.ifBlank{"无商户信息"}+" · "+r.category+" · "+e.account+" · 第 "+e.line+" 行")
                                    Text("分类依据 · "+r.reason,fontSize=12.sp,color=MaterialTheme.colorScheme.primary)
                                    if(r.review)r.matches.forEach{b->
                                        val other=p.shops.names[b.id].orEmpty()
                                        Text((if(Merchants.same(r.shop,other))"同商户 · " else "")+"同金额 · 相差 "+abs(b.time-e.time)/1000+" 秒  "+other,fontSize=13.sp)
                                        Text("已有 #"+b.id+" "+show(b.time)+" "+(sources.getOrNull(b.source)?:"手动")+" "+b.note+if(b.state==0)" 待确认" else " 已入账",fontSize=13.sp)
                                        if(b.ref.isBlank())TextButton({choices[e.line]=b.id},enabled=action==b.id||b.id !in choices.values){
                                            Text(if(action==b.id)"✓ 合并到此笔" else "合并到 #"+b.id)
                                        }
                                    }
                                    if(r.review&&r.matches.isEmpty())Text("文件内存在相似交易，请核对后选择是否新增",fontSize=13.sp)
                                    Row{
                                        FilterChip(action<0,{choices[e.line]=-1L},{Text("跳过")})
                                        Spacer(Modifier.width(10.dp))
                                        FilterChip(action==0L,{choices[e.line]=0L},{Text(if(r.review)"另记一笔" else "新增")})
                                    }
                                }
                            }
                        }
                    }
                    Row{
                        TextButton({closePreview()},enabled=!busy){Text(if(previous!=null)"返回修改" else "取消")}
                        Button({
                            val snapshot=choices.toMap()
                            busy=true
                            scope.launch{
                                try{
                                    val month=withContext(Dispatchers.IO){Ledger(c).use{commit(it,demo,p,snapshot)}}
                                    changed.intValue++
                                    info="导入完成 · 新增 "+added.size+" 笔，合并 $links 笔。请到首页查看。"
                                    done(month)
                                }catch(e:Exception){info="账本已变化或写入失败，已取消本批次。请重新选择文件。"}
                                finally{preview=null;previous=null;busy=false}
                            }
                        },enabled=selected.isNotEmpty()&&!busy){Text(if(busy)"处理中…" else "确认导入 "+selected.size+" 笔")}
                    }
                }
            }
        }
    }
    return {
        Block{
            Text("账单截图",style=MaterialTheme.typography.titleMedium)
            Text("同一平台一次可选 1–10 张，按交易行识别时间。保留日期标题、商户和金额，跨图重叠项会先核对。",style=MaterialTheme.typography.bodyMedium)
            Button({imagePicker.launch(arrayOf("image/*"))},Modifier.fillMaxWidth(),enabled=!busy){Text("选择截图（可多选）")}
            if(info.isNotBlank())Text(info,color=MaterialTheme.colorScheme.primary)
        }
        ImportHelp()
        Block{
            Text("历史账单导入",style=MaterialTheme.typography.titleMedium)
            Text("先解压，再选微信 XLSX / CSV 或支付宝 CSV。预览后写入当前账本，建议先备份。",fontSize=13.sp)
            Button({picker.launch(arrayOf("*/*"))},Modifier.fillMaxWidth(),enabled=!busy){Text("选择账单文件")}
        }
    }
}
