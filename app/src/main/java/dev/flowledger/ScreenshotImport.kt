package dev.flowledger

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions

internal data class Draft @JvmOverloads constructor(val shop:String="",val money:String="",val time:String="",val kind:String="",val image:Int=0){
    fun valid()=shop.isNotBlank() && kind in listOf("支出","收入") &&
        Amount.parse(money,false)>0 && Receipt.timestamp(time) in 1..System.currentTimeMillis()
}
internal fun readReceipt(context:Context,uri:Uri):List<Draft>{
    val bytes=requireNotNull(context.contentResolver.openInputStream(uri)).use{Statement.read(it,16*1024*1024)}
    val options=BitmapFactory.Options().apply{inJustDecodeBounds=true;inSampleSize=1}
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
    require(options.outWidth in 64..20000 && options.outHeight in 64..20000)
    options.inJustDecodeBounds=false
    while(options.outWidth.toLong()*options.outHeight/options.inSampleSize/options.inSampleSize>5000000L) options.inSampleSize*=2
    val bitmap=requireNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size,options))
    try{
        val reader=TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try{
            val result=Tasks.await(reader.process(InputImage.fromBitmap(bitmap,0)))
            // Rejoin columns split by OCR, without combining adjacent baselines.
            val lines=mutableListOf<String>()
            val group=mutableListOf<com.google.mlkit.vision.text.Text.Line>()
            fun flush(){
                if(group.isNotEmpty())lines+=group.sortedBy{it.boundingBox?.left}.joinToString(" "){it.text}
                group.clear()
            }
            for(line in result.textBlocks.flatMap{it.lines}.sortedBy{it.boundingBox?.centerY()}){
                val first=group.firstOrNull()?.boundingBox
                val next=line.boundingBox
                if(first==null||next==null||kotlin.math.abs(first.centerY()-next.centerY())>minOf(first.height(),next.height())*.55f)flush()
                group+=line
            }
            flush()
            val rows=Receipt.scan(lines)
            require(rows.size<=30){"请将长截图裁成每张最多 30 笔后重试。"}
            return rows.map{Draft(it[0].take(32),it[1],it[2],it[3])}
        }finally{reader.close()}
    }finally{bitmap.recycle()}
}

internal data class ScanBatch(val rows:List<Draft>,val overlaps:List<Draft>,val message:String)

internal fun combineScreens(input:List<Draft>,message:String=""):ScanBatch{
    val kept=mutableListOf<Draft>()
    val overlaps=mutableListOf<Draft>()
    val counts=mutableMapOf<String,Int>()
    for(image in input.groupBy{it.image}.values){
        val seen=mutableMapOf<String,Int>()
        for(row in image){
            val shop=Merchants.key(row.shop)
            val id="$shop|${Receipt.timestamp(row.time)}|${Amount.parse(row.money,row.kind=="收入")}"
            val occurrence=seen.getOrDefault(id,0)+1
            seen[id]=occurrence
            if(row.valid() && shop.isNotEmpty() && occurrence<=counts.getOrDefault(id,0))overlaps+=row else kept+=row
        }
        seen.forEach{(id,n)->counts[id]=maxOf(n,counts.getOrDefault(id,0))}
    }
    return ScanBatch(kept,overlaps,message)
}

internal suspend fun readScreens(c:Context,uris:List<Uri>):ScanBatch{
    val rows=mutableListOf<Draft>()
    val errors=mutableListOf<String>()
    for((index,uri) in uris.withIndex()){
        currentCoroutineContext().ensureActive()
        try{
            val parsed=readReceipt(c,uri)
            if(parsed.isEmpty())errors+="第 ${index+1} 张未识别到金额"
            else rows.addAll(parsed.map{it.copy(image=index+1)})
        }catch(e:Exception){
            errors+="第 ${index+1} 张"+if(e is IllegalArgumentException && e.message?.startsWith("请")==true)e.message!! else "读取失败"
        }
    }
    require(rows.size<=120){"请分批选择，每批最多 120 笔候选。"}
    return combineScreens(rows,errors.joinToString("；"))
}

internal fun screenshotStatement(channel:Int,rows:List<Draft>)=Statement().apply{
    require(channel in 0..1 && rows.size in 1..120)
    source=channel
    rows.forEachIndexed{i,r->
        require(r.valid())
        entries.add(Statement.Entry().apply{
            line=i+1
            merchant=r.shop.trim()
            time=Receipt.timestamp(r.time)
            cents=Amount.parse(r.money,r.kind=="收入")
            hint="截图"
            note=merchant
            account="未分配"
            key="fp:"+Statement.hash("screen|$channel|$time|$cents|$merchant")
        })
    }
}

@Composable internal fun ReceiptReview(batch:ScanBatch,cancel:()->Unit,accept:(Statement,ScanBatch)->Unit){
    var channel by remember{mutableIntStateOf(-1)}
    val rows=remember{mutableStateListOf<Draft>().apply{addAll(batch.rows.ifEmpty{listOf(Draft())})}}
    var hidden by remember{mutableStateOf(batch.overlaps)}
    val scroll=rememberLazyListState()
    Dialog(onDismissRequest=cancel,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal=16.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("核对截图",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    TextButton(cancel){Text("取消")}
                }
                LazyColumn(Modifier.weight(1f),state=scroll,verticalArrangement=Arrangement.spacedBy(12.dp)){
                    item{
                        if(batch.message.isNotEmpty())Text(batch.message,color=MaterialTheme.colorScheme.error)
                        Text("共 ${rows.size} 笔候选，请选择本批平台。年份缺失按最近日期推算，今天、昨天按导入日计算。请核对旧图日期及收支，移除汇总和退款。")
                        if(hidden.isNotEmpty()){
                            TextButton({rows.addAll(hidden);hidden=emptyList()}){
                                Text("已折叠 ${hidden.size} 笔跨图重叠 · 展开核对")
                            }
                        }
                        Choices(sources.take(2),sources.getOrNull(channel).orEmpty()){channel=sources.indexOf(it)}
                    }
                    itemsIndexed(rows){i,row->
                        Block{
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Text((if(row.image>0)"图 "+row.image+" · " else "")+"第 ${i+1} 笔",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                if(rows.size>1)TextButton({rows.removeAt(i)}){Text("移除")}
                            }
                            Choices(listOf("支出","收入"),row.kind){rows[i]=rows[i].copy(kind=it)}
                            OutlinedTextField(row.shop,{rows[i]=rows[i].copy(shop=it.take(32))},Modifier.fillMaxWidth(),label={Text("商户或交易对方")},singleLine=true)
                            OutlinedTextField(row.money,{rows[i]=rows[i].copy(money=it.take(11))},Modifier.fillMaxWidth(),label={Text("金额（元）")},singleLine=true,
                                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal),isError=row.money.isNotEmpty()&&Amount.parse(row.money,false)==0L)
                            OutlinedTextField(row.time,{rows[i]=rows[i].copy(time=it.take(19))},Modifier.fillMaxWidth(),singleLine=true,
                                label={Text("交易时间")},supportingText={Text("例如 2026-03-08 14:30，不能晚于现在")},isError=row.time.isNotBlank()&&Receipt.timestamp(row.time) !in 1..System.currentTimeMillis())
                        }
                    }
                    if(rows.size+hidden.size<120)item{OutlinedButton({rows.add(Draft())},Modifier.fillMaxWidth()){Text("补一笔漏识别的交易")}}
                }
                val incomplete=rows.indexOfFirst{!it.valid()}
                Button({accept(screenshotStatement(channel,rows),ScanBatch(rows.toList(),hidden,batch.message))},Modifier.fillMaxWidth().padding(vertical=10.dp),enabled=channel>=0&&incomplete<0){
                    Text(when{channel<0->"请选择微信支付或支付宝";incomplete>=0->"请补全第 ${incomplete+1} 笔";else->"检查重复并预览"})
                }
            }
        }
    }
}

@Composable internal fun ImportHelp(){
    var channel by remember{mutableStateOf("微信支付")}
    var open by remember{mutableStateOf(false)}
    Block{
        Text("怎么获取历史账单？",style=MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
            sources.take(2).forEach{name->
                OutlinedButton({channel=name;open=true},Modifier.weight(1f),contentPadding=PaddingValues(6.dp)){Text(name+"教程")}
            }
        }
        if(open){
            val steps=listOf(
                if(channel=="微信支付")"微信 → 我 → 服务 → 钱包 → 账单，点右上角「…」或「常见问题」。" else "支付宝 → 我的 → 账单，点右上角「…」或「更多」。",
                "选「开具交易流水证明」或「下载账单」，用途选「用于个人对账」。不同版本入口略有差异，别选 PDF 证明。",
                "选择时间范围，填自己的邮箱，按提示验证。收到 ZIP 后，用平台消息中提供的解压码在本机解压。",
                "回到这里点「选择账单文件」，选"+(if(channel=="微信支付")"微信 XLSX 或 CSV" else "支付宝 CSV")+"。先核对疑似重复交易，再确认导入。")
            steps.forEachIndexed{i,v->Text("${i+1}.  $v",lineHeight=22.sp,style=MaterialTheme.typography.bodyMedium)}
            TextButton({open=false}){Text("收起教程")}
        }
    }
}
