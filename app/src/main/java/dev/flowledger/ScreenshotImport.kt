package dev.flowledger

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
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

internal data class Draft(val shop:String="",val money:String="",val time:String="",val kind:String=""){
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
            val lines=result.textBlocks.flatMap{it.lines}.sortedBy{it.boundingBox?.centerY()}.map{it.text}
            val rows=Receipt.scan(lines)
            require(rows.size<=30){"请将长截图裁成每张最多 30 笔后重试。"}
            return rows.map{Draft(it[0].take(32),it[1],it[2],it[3])}
        }finally{reader.close()}
    }finally{bitmap.recycle()}
}

internal fun screenshotStatement(channel:Int,rows:List<Draft>)=Statement().apply{
    require(channel in 0..1 && rows.size in 1..30)
    source=channel
    rows.forEachIndexed{i,r->
        require(r.valid())
        entries.add(Statement.Entry().apply{
            line=i+1
            merchant=r.shop.trim()
            time=Receipt.timestamp(r.time)
            cents=Amount.parse(r.money,r.kind=="收入")
            hint=""
            note=merchant
            account="未分配"
            key="fp:"+Statement.hash("screen|$channel|$time|$cents|$merchant")
        })
    }
}

@Composable internal fun ReceiptReview(initial:List<Draft>,cancel:()->Unit,accept:(Statement,List<Draft>)->Unit){
    var channel by remember{mutableIntStateOf(-1)}
    val rows=remember{mutableStateListOf<Draft>().apply{addAll(initial.ifEmpty{listOf(Draft())})}}
    Dialog(onDismissRequest=cancel,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal=16.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text("核对截图",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    TextButton(cancel){Text("取消")}
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Text(if(initial.isEmpty())"没有识别到明确金额。可手动补全，或取消后选择更清晰的截图。" else
                        "找到 ${initial.size} 条候选。请逐笔核对，删除汇总、退款、转账和无效记录。时间不明确时请按原单填写。")
                    Choices(sources.take(2),sources.getOrNull(channel).orEmpty()){channel=sources.indexOf(it)}
                    rows.forEachIndexed{i,row->
                        Block{
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Text("第 ${i+1} 笔",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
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
                    if(rows.size<30)OutlinedButton({rows.add(Draft())},Modifier.fillMaxWidth()){Text("补一笔漏识别的交易")}
                }
                val incomplete=rows.indexOfFirst{!it.valid()}
                Button({accept(screenshotStatement(channel,rows),rows.toList())},Modifier.fillMaxWidth().padding(vertical=10.dp),enabled=channel>=0&&incomplete<0){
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
