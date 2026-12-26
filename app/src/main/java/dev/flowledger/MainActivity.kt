package dev.flowledger

import android.content.*
import androidx.compose.animation.animateContentSize
import kotlinx.coroutines.*
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.util.*
import java.time.*
import java.text.SimpleDateFormat


fun cash(n:Long)=(if(n<0)"−" else "")+String.format(Locale.US,"¥ %,d.%02d",kotlin.math.abs(n)/100,kotlin.math.abs(n)%100)
class MainActivity:ComponentActivity(){
    private val connection=lazy { Ledger(applicationContext) }
    private val ledger by connection
    private var locked by mutableStateOf(false)
    private var picking=false
    @Suppress("DEPRECATION","OVERRIDE_DEPRECATION")
    override fun startActivityForResult(intent:Intent,requestCode:Int,options:Bundle?){
        if(intent.action==Intent.ACTION_OPEN_DOCUMENT || intent.action==Intent.ACTION_CREATE_DOCUMENT) picking=true
        super.startActivityForResult(intent,requestCode,options)
    }
    override fun onStop(){
        if(!picking && settings().getBoolean("lock",false)) locked=true
        super.onStop()
    }
    private val refreshListener = Runnable {
        reconnectListener()
        changed.intValue++
    }
    override fun onResume(){
        super.onResume()
        picking=false
        refreshListener.run()
        window.decorView.postDelayed(refreshListener, 1500)
    }
    override fun onPause(){
        window.decorView.removeCallbacks(refreshListener)
        super.onPause()
    }
    override fun onDestroy(){if(connection.isInitialized())ledger.close();super.onDestroy()}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        locked=settings().getBoolean("lock",false)
        setContent {
            WindowPrivacy(this)
            var ready by remember{mutableIntStateOf(0)}
            LaunchedEffect(Unit){
                ready=withContext(Dispatchers.IO){
                    runCatching{Ledger(applicationContext).use{it.writableDatabase};1}.getOrDefault(-1)
                }
            }
            MaterialTheme(colorScheme=ledgerColors()) {
                Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
                    if(locked)Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){
                        Button({authenticate({locked=false},{})}){Text("解锁拾帐")}
                    }else if(ready==1)Screen()
                    else Box(Modifier.padding(24.dp),contentAlignment=Alignment.Center){
                        Text(if(ready==0)"正在打开加密账本…" else "账本无法打开。请保留应用数据，勿卸载或清空。")
                    }
                }
            }
        }
    }
    @Composable private fun Screen(){
        val demo=false
        var panel by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
        var section by rememberSaveable { mutableStateOf("自动") }
        var welcome by rememberSaveable { mutableStateOf(!settings().getBoolean("guideComplete",false)) }
        var step by rememberSaveable { mutableIntStateOf(0) }
        fun showLesson(index:Int){
            step=index
            panel=lessons[index].panel
            section=if(index==2)"导入" else "自动"
            welcome=true
        }
        fun finishGuide(setup:Boolean){
            settings().edit().putBoolean("guideComplete",true).apply()
            welcome=false
            section="自动"
            panel=if(setup)2 else 0
        }
        var message by remember { mutableStateOf("") }
        var ask by remember { mutableStateOf(false) }
        var editId by rememberSaveable { mutableStateOf<Long?>(null) }
        var removing by remember { mutableStateOf<Bill?>(null) }
        var setting by remember { mutableStateOf<String?>(null) }
        val version=changed.intValue
        val loaded=key(demo){
            var content by remember{mutableStateOf<Pair<List<Bill>,Shops>?>(null)}
            LaunchedEffect(version){
                content=withContext(Dispatchers.IO){
                    Ledger(applicationContext).use{db->
                        val sql=db.readableDatabase
                        sql.beginTransaction()
                        try{(db.rows(demo) to db.shops(demo)).also{sql.setTransactionSuccessful()}}
                        finally{sql.endTransaction()}
                    }
                }
            }
            content
        }
        if(loaded==null){
            Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator()}
            return
        }
        val (rows,shops)=loaded
        val editing=editId?.let{id->rows.firstOrNull{it.id==id}}
        var adding by rememberSaveable { mutableStateOf(false) }
        var month by remember { mutableStateOf(YearMonth.now()) }
        var query by remember(demo,month){mutableStateOf("")}
        var filter by remember(demo,month){mutableStateOf("全部")}
        var day by remember(demo,month){mutableStateOf(0)}
        var search by remember(demo,month){mutableStateOf(false)}
        fun resetFilters(){query="";filter="全部";day=0;search=false}
        BackHandler(panel!=0 || search || day!=0){
            if(panel!=0)panel=0 else resetFilters()
        }
        val booked=remember(rows,month){rows.filter{it.state==1 && YearMonth.from(Instant.ofEpochMilli(it.time).atZone(ZoneId.systemDefault()))==month}}
        val spend=booked.sumOf{it.net.coerceAtLeast(0)}
        var transfer by remember{mutableStateOf(false)}
        var refunding by remember{mutableStateOf<Bill?>(null)}
        val income= -booked.filter{it.cents<0}.sumOf{it.cents}
        val pending=rows.count{it.state==0}
        val budgetKey="budget:$demo:$month"
        val limit=settings().getLong(budgetKey,0L)
        val accounts=wallets()
        val balances=remember(demo,version,accounts,rows){
            val totals=accounts.associateWith{settings().getLong("opening:$demo:$it",0L)}.toMutableMap()
            for(b in rows)if(b.state==1){
                totals[b.account]=(totals[b.account]?:0L)+b.delta(b.account)
                if(b.target.isNotEmpty())totals[b.target]=(totals[b.target]?:0L)+b.cents
            }
            totals
        }
        val access=remember(version,connected){listenerAccess()}
        val list=rememberLazyListState()
        val importButton=importControl(demo){m->month=m;resetFilters()}
        val backup=backupControl(demo,this)
        val scope=rememberCoroutineScope()
        val feedback=remember { SnackbarHostState() }
        LaunchedEffect(message){
            if(message.isNotBlank()){
                feedback.showSnackbar(message)
                message=""
            }
        }
        LaunchedEffect(panel,demo,month,day,section){list.scrollToItem(0)}
        var focus by remember(step,welcome){mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)}
        fun anchor(id:Int)=if(welcome && id==step)Modifier.onGloballyPositioned{
            focus=it.boundsInRoot().takeUnless{r->r.isEmpty}
        } else Modifier
        Box(Modifier.fillMaxSize().safeDrawingPadding()){
        Column(if(welcome) Modifier.fillMaxSize().clearAndSetSemantics{} else Modifier.fillMaxSize()){
            Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
                Text(listOf("拾帐","待确认","我的","统计","资产")[panel],fontWeight=FontWeight.Bold,fontSize=25.sp)
                Spacer(Modifier.weight(1f))
                if(panel==2) IconButton({showLesson(0)}){Icon(Icons.Default.Info,"新手引导")}
                if(panel==0) TextButton({section="自动";panel=2},anchor(0)){Text("自动记账")}
            }
            if(panel==2) Box(Modifier.padding(horizontal=18.dp)){
                Choices(listOf("自动","导入","安全","偏好"),section,anchor(2)){section=it}
            }
            LazyColumn(state=list,modifier=Modifier.weight(1f).padding(horizontal=18.dp),verticalArrangement=Arrangement.spacedBy(15.dp),contentPadding=PaddingValues(top=8.dp,bottom=22.dp)){
            if(panel==0 || panel==3)item{
            MountainCard{
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("月支出",Modifier.weight(1f),color=Color.White)
                    IconButton(onClick={month=month.minusMonths(1)}){
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft,"上个月",tint=Color.White)
                    }
                    TextButton({month=YearMonth.now()}){
                        Text(month.toString(),color=Color.White)
                    }
                    IconButton(enabled=month<YearMonth.now(),onClick={month=month.plusMonths(1)}){
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,"下个月",tint=Color.White.copy(alpha=if(month<YearMonth.now())1f else .35f))
                    }
                }
                Text(cash(spend),fontSize=32.sp,lineHeight=38.sp,fontWeight=FontWeight.Bold,color=Color.White)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    listOf("收入" to income,"结余" to income-spend).forEach{(name,value)->
                        Column(Modifier.weight(1f)){
                            Text(name,color=Color.White.copy(alpha=.88f),style=MaterialTheme.typography.labelMedium)
                            Text(cash(value),color=Color.White,fontWeight=FontWeight.Medium)
                        }
                    }
                }
            }}
            if(panel==0)item{
                Block{
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text("月度预算",Modifier.weight(1f),fontWeight=FontWeight.Bold)
                        TextButton(onClick={setting=budgetKey}){Text(if(limit==0L)"设置预算 ›" else cash(limit)+"  ›")}
                    }
                    if(limit>0){
                        LinearProgressIndicator(progress={ (spend.toFloat()/limit).coerceAtMost(1f) },modifier=Modifier.fillMaxWidth(),
                            color=if(spend>limit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        Text((if(spend>limit)"已超出  " else "还可用  ")+cash(kotlin.math.abs(limit-spend)))
                    }
                }
                if(pending>0) Spacer(Modifier.height(12.dp))
                if(pending>0) FilledTonalButton(onClick={panel=1;message=""},modifier=Modifier.fillMaxWidth()){Text("待确认 $pending   ·   全部月份  ›")}
            }
            if(panel==1)item{TextButton(onClick={panel=0;message=""}){Text("‹  首页    /    待确认 $pending")}}

                if(panel==3){
                    item{CalendarView(month,booked){day=it;panel=0;query="";filter="全部"}}
                    item{Reports(rows,month)}
                    item{Breakdown(booked.map{it.copy(cents=it.net)},month)}
                }else if(panel==4){
                    item{MountainCard{
                        Text("净资产 · 全部已记账单",color=Color.White)
                        Spacer(Modifier.height(18.dp))
                        Text(cash(balances.values.sum()),style=MaterialTheme.typography.headlineMedium,color=Color.White,fontWeight=FontWeight.Bold)
                        Spacer(Modifier.height(18.dp))
                        Text("含期初余额和未分配收支，待确认交易不计入。",color=Color.White,fontSize=13.sp)
                    }}
                    item{Button({transfer=true},Modifier.fillMaxWidth()){Text("账户转账 / 信用卡还款")}}
                    items(accounts){name->Block{
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Text(name,Modifier.weight(1f))
                            Text(cash(balances.getValue(name)),fontWeight=FontWeight.Bold)
                        }
                        if(name!="未分配")Reconcile(name,balances.getValue(name))
                        if(name!="未分配")TextButton(onClick={setting="opening:$demo:$name"}){Text("设置期初余额  ›")}
                    }}
                }else if(panel==2){
                    when(section){
                        "导入"->{
                            item{Column(verticalArrangement=Arrangement.spacedBy(14.dp)){importButton()}}
                            item{BatchHistory(ledger,demo)}
                        }
                        "安全"->{
                            item{LockOption(this@MainActivity)}
                            item{backup()}
                            item{RecycleBin(ledger,demo)}
                        }
                        "偏好"->{
                            item{OutlinedButton({showLesson(0)},Modifier.fillMaxWidth()){Text("重新查看新手引导")}}
                            item{ManageLabels(this@MainActivity)}
                            item{Recurring(this@MainActivity,demo)}
                        }
                        "自动"->{
                            item{Block{
                                Text(if(!access)"通知服务 · 未检测到授权" else if(connected)"通知服务 · 已连接" else "通知服务 · 已授权，等待连接",fontWeight=FontWeight.Bold)
                                Text(settings().getString("lastResult",null)?:"尚无匹配的真实通知",fontSize=12.sp)
                                Text("先授权，再为每个渠道选择模式。默认半自动，建议先核对几笔。",style=MaterialTheme.typography.bodyMedium)
                                if(!connected){
                                    Text(if(access) "若长时间未连接，请重新开关通知使用权，并检查后台运行限制。" else "请开启「通知使用权」。仅允许拾帐发送通知无法读取支付通知。若装有两个拾帐，请核对当前版本。",style=MaterialTheme.typography.bodySmall)
                                    if(access) TextButton(onClick={
                                        message=if(reconnectListener(true)) "已请求系统重新连接" else "请核对通知使用权及连接状态"
                                        changed.intValue++
                                    }){Text("重新连接")}
                                }
                                OutlinedButton(onClick={ask=true},modifier=anchor(1)){Text(if(access)"管理通知使用权" else "了解并授权")}
                            }}
                            items(3){i->Block{
                                Text(sources[i],fontWeight=FontWeight.Bold)
                                val modes=listOf("关闭","半自动","全自动")
                                val active=mode(i)
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    modes.forEachIndexed{j,label->
                                        val select={settings().edit().putInt("mode$i",j).apply();changed.intValue++;Unit}
                                        val size=Modifier.weight(1f).heightIn(min=46.dp)
                                        if(active==j) Button(select,size,contentPadding=PaddingValues(4.dp)){Text(label)}
                                        else OutlinedButton(select,size,contentPadding=PaddingValues(4.dp)){Text(label)}
                                    }
                                }
                                Surface(shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.surfaceContainer){
                                    Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                        Text(sources[i]+" · "+modes[active],style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                                        Text(when(active){
                                            0->"不处理这个渠道的新通知。已有账单不变，仍可手动记账。"
                                            1->"识别到支出后先放入首页「待确认」。核对金额和分类，点「确认入账」才计入支出。可忽略重复项。"
                                            else->"可信且无重复迹象的支出会直接计入账本。疑似重复或来源待核实的交易仍需在首页确认。"
                                        },style=MaterialTheme.typography.bodyMedium)
                                        if(active!=0 && (!access||!connected)) Text(if(!access)"请核对当前版本的通知使用权。" else "等待通知服务连接。",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }}
                            item{HabitPanel(ledger,demo,shops)}
                            item{Rules(this@MainActivity)}
                            item{Text("支持尝试识别微信支付、支付宝及招行、工行、建行、中行的部分通知。隐藏金额、退款、余额混合通知可能跳过。",fontSize=13.sp)}
                        }
                    }
                }else{
                    val bills=if(panel==0)booked.filter{it.matchesFilters(query,filter,day) || (query.isNotBlank() && shops.names[it.id]?.contains(query.trim(),true)==true && it.matchesFilters("",filter,day))} else rows.filter{it.state==0}
                    val filtered=query.isNotBlank() || filter!="全部" || day!=0
                    if(panel==0)item{
                        Column{
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Text((if(day!=0)month.monthValue.toString()+" 月 "+day+" 日" else "本月明细")+"  ·  "+bills.size+" 笔",
                                    Modifier.weight(1f),fontWeight=FontWeight.Bold)
                                if(filtered)TextButton({resetFilters()}){Text("清除")}
                                TextButton({if(search)resetFilters() else search=true}){
                                    Icon(Icons.Default.Search,null,Modifier.size(18.dp))
                                    Text(if(search)" 收起" else " 筛选")
                                }
                            }
                            if(search){
                                OutlinedTextField(query,{query=it},singleLine=true,modifier=Modifier.fillMaxWidth(),
                                    shape=RoundedCornerShape(16.dp),label={Text("商户、备注、分类、账户或金额")})
                                Choices(listOf("全部","支出","收入","转账","导入","微信支付","支付宝","银行通知"),filter){filter=it}
                            }
                        }
                    }
                    if(bills.isEmpty()) item{Block{
                        when{
                            panel==1 -> Text("核对完毕，没有待确认交易")
                            filtered -> {
                                Text("没有找到匹配的账单")
                                TextButton({resetFilters()}){Text("查看本月全部")}
                            }
                            else -> {
                                Text("这个月还没有账单",fontWeight=FontWeight.Bold)
                                Text("开启支付通知监听，记录新消费。旧账可以稍后导入。",fontSize=14.sp)
                                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                    Button({section="自动";panel=2}){Text("自动记账")}
                                    TextButton({panel=2;section="导入"}){Text("导入账单")}
                                }
                            }
                        }
                    }}
                    items(bills,key={it.id}){r->Block{
                        var expanded by remember(r.id,panel){mutableStateOf(false)}
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            Text(r.category+" · "+r.account+if(r.target.isBlank())"" else " → "+r.target,Modifier.weight(1f))
                            Text((if(r.target.isNotEmpty())"" else if(r.cents<0)"+" else "−")+cash(kotlin.math.abs(r.cents-r.refund)),fontWeight=FontWeight.Bold,color=if(r.cents<0)MaterialTheme.colorScheme.primary else LocalContentColor.current)
                        }
                        if(r.refund>0)Text("原支出 "+cash(r.cents)+" · 已退 "+cash(r.refund),fontSize=12.sp)
                        shops.names[r.id]?.let{if(!r.note.startsWith(it))Text(it,fontWeight=FontWeight.Medium)}
                        if(r.note.isNotBlank())Text(r.note)
                        if(r.similar){
                            Text("疑似重复 · 请核对",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.labelLarge)
                            if(panel==1){
                                val shop=shops.names[r.id].orEmpty()
                                val other=rows.filter{it.id!=r.id && it.cents==r.cents && it.target.isEmpty() && kotlin.math.abs(it.time-r.time)<=600000}
                                    .minByOrNull{kotlin.math.abs(it.time-r.time)+if(Merchants.same(shop,shops.names[it.id].orEmpty()))0L else 600001L}
                                if(other!=null)Text("同额 · "+(shops.names[other.id]?:other.note)+" "+(sources.getOrNull(other.source)?:"手动")+
                                    " · 相差 "+kotlin.math.abs(other.time-r.time)/1000+" 秒 · "+if(other.state==1)"已入账" else "待确认",fontSize=13.sp)
                            }
                        }
                        val source=(if(r.ref.isNotBlank())"导入 · " else "")+(sources.getOrNull(r.source)?:"手动")
                        val date=remember(r.time){SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.CHINA).format(Date(r.time))}
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Column(Modifier.weight(1f)){
                                Text(source,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(date,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton({expanded=!expanded}){
                                Text(if(expanded)"收起" else "更多")
                                Icon(if(expanded)Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,null)
                            }
                        }
                        if(panel==1)Button(modifier=Modifier.fillMaxWidth(),onClick={resetFilters();month=YearMonth.from(Instant.ofEpochMilli(r.time).atZone(ZoneId.systemDefault()));ledger.update(r.id,1);changed.intValue++;message="已入账"}){Text("确认入账")}
                        if(expanded) {
                            HorizontalDivider()
                            @OptIn(ExperimentalLayoutApi::class)
                            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                if(r.target.isEmpty() && r.refund==0L)TextButton(onClick={editId=r.id;adding=true}){Text("编辑")}
                                if(panel==0 && r.cents>0 && r.target.isEmpty())TextButton({refunding=r}){Text("退款")}
                                if(panel==0)TextButton(onClick={removing=r}){Text("删除",color=MaterialTheme.colorScheme.error)}
                                if(r.target.isEmpty() && r.refund==0L)TextButton(onClick={ledger.update(r.id,if(panel==0)0 else -1);changed.intValue++;message=if(panel==0)"已撤回至待确认" else "已忽略"}){Text(if(panel==0)"撤回至待确认" else "忽略")}
                            }
                        }
                    }}
                }
            }
            SnackbarHost(feedback)
            LedgerNav(panel,::anchor){id->
                when{
                    id<0->{editId=null;adding=true}
                    id==panel->scope.launch{list.animateScrollToItem(0)}
                    else->{if(id==2)section="自动";panel=id}
                }
            }
        }
        if(welcome) GuideOverlay(step,focus,access,::showLesson,::finishGuide)
        }
        if(transfer) MoveMoney({transfer=false}){from,to,n->
            ledger.transfer(demo,from,to,n)
            changed.intValue++
            transfer=false
            message="已转账，净资产不变"
        }
        refunding?.let{bill->
            SetValue("累计退款 · 最多 "+cash(bill.cents),bill.refund,false,{refunding=null},bill.cents){
                ledger.refund(bill,it)
                changed.intValue++
                refunding=null
                message="退款已更新"
            }
        }
        setting?.let{key->
            val opening=key.startsWith("opening")
            SetValue(if(opening)key.substringAfterLast(":")+" · 期初" else "$month 月预算",settings().getLong(key,0),opening,{setting=null}){
                settings().edit().putLong(key,it).apply()
                setting=null
                changed.intValue++
            }
        }
        removing?.let{bill->
            AlertDialog(onDismissRequest={removing=null},title={Text("删除这笔账单？")},text={Text(bill.category+" · "+cash(kotlin.math.abs(bill.cents))+"，可在「我的 → 安全 → 回收站」恢复。")},
                confirmButton={TextButton(onClick={ledger.remove(bill.id);changed.intValue++;removing=null;message="已移入回收站"}){Text("确认删除")}},
                dismissButton={TextButton(onClick={removing=null}){Text("取消")}})
        }
        if(adding && (editId==null || editing!=null)) ManualEntry(demo,editing,shops,{adding=false;editId=null}){amount,category,note,account,stamp,shop,picked->
            ledger.saveBill(editing?.id,demo,amount,category,note,account,stamp,shop,picked)
            month=YearMonth.from(Instant.ofEpochMilli(stamp).atZone(ZoneId.systemDefault()))
            resetFilters()
            panel=if(editing?.state==0)1 else 0
            changed.intValue++
            adding=false
            editId=null
            message=if(panel==1)"已修改，仍待确认" else "账单已保存"
        }
        if(ask) AlertDialog(onDismissRequest={ask=false},title={Text("通知使用权")},text={Text("安卓会允许拾帐读取设备通知，包括可能含隐私的内容。应用只解析已启用渠道的匹配消息，不保存原文，不联网。商户名、金额、时间、来源、分类、备注和状态存放在本机应用私有数据库，账单数据库使用 SQLCipher 加密。可随时在系统设置中撤销。")},
            confirmButton={TextButton(onClick={ask=false;if(!openListenerSettings()){message="请在系统设置中搜索通知使用权"}}){Text("前往系统设置")}},
            dismissButton={TextButton(onClick={ask=false}){Text("暂不开启")}})
    }
}
@Composable fun Block(content:@Composable ColumnScope.()->Unit){
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(19.dp)){
        Column(Modifier.animateContentSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
    }
}
