package dev.flowledger

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ManualEntry(demo:Boolean, bill:Bill?, shops:Shops, close:()->Unit, save:(Long,String,String,String,Long,String,Boolean)->Unit){
    val context=androidx.compose.ui.platform.LocalContext.current
    val initial=remember { java.time.Instant.ofEpochMilli(bill?.time?:System.currentTimeMillis()).atZone(java.time.ZoneId.systemDefault()) }
    var day by rememberSaveable { mutableStateOf(initial.toLocalDate()) }
    var account by rememberSaveable { mutableStateOf(bill?.account?:"未分配") }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var income by rememberSaveable { mutableStateOf((bill?.cents?:0L)<0) }
    var amount by rememberSaveable { mutableStateOf(bill?.let{decimal(it.cents)}?:"") }
    var note by rememberSaveable { mutableStateOf(bill?.note?:"") }
    var category by rememberSaveable(income) { mutableStateOf(if(bill!=null && income==(bill.cents<0)) bill.category else if(income)"工资" else "餐饮") }
    val originalShop=shops.names[bill?.id].orEmpty()
    var merchant by rememberSaveable{mutableStateOf(originalShop)}
    var picked by rememberSaveable(income){mutableStateOf(false)}
    val shop=Merchants.clean(merchant)
    val suggestion=Merchants.suggest(shop,note,context.rules(),shops.habits)
    val auto=!income && !picked && bill==null && suggestion.category!="未分类"
    val selected=if(auto)suggestion.category else category
    val accounts=context.wallets()
    val categories=if(income)listOf("工资","奖金","其他") else cats+context.labels("category")
    val cents=Amount.parse(amount,income)
    val title=if(bill!=null)"编辑账单" else "记一笔"
    var discard by rememberSaveable{ mutableStateOf(false) }
    val dirty=merchant!=originalShop || picked || amount!=(bill?.let{decimal(it.cents)}?:"") || note!=bill?.note.orEmpty() ||
        day!=initial.toLocalDate() || account!=(bill?.account?:"未分配") ||
        income!=((bill?.cents?:0L)<0) || category!=(bill?.category?:"餐饮")
    val cancel:()->Unit={if(dirty)discard=true else close()}
    Dialog(onDismissRequest=cancel,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.padding(horizontal=10.dp).widthIn(max=540.dp).fillMaxWidth().imePadding(),shape=RoundedCornerShape(26.dp)){
            Column(Modifier.padding(horizontal=18.dp,vertical=12.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Text((if(demo)"模拟 · " else "")+title,Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    TextButton(cancel){Text("取消")}
                }
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        FilterChip(!income,{income=false},{Text("支出")})
                        FilterChip(income,{income=true},{Text("收入")})
                    }
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text("¥ "+amount.ifBlank{"0.00"},Modifier.weight(1f),color=MaterialTheme.colorScheme.primary,
                            fontSize=if(amount.length>8)24.sp else 32.sp,lineHeight=38.sp)
                        TextButton({amount=""},enabled=amount.isNotEmpty()){Text("清零")}
                    }
                    listOf("123","456","789",".0⌫").forEach{line->
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            line.forEach{key->
                                FilledTonalButton(onClick={
                                    amount=Amount.press(amount,key)
                                },modifier=Modifier.weight(1f).semantics{if(key=='⌫')contentDescription="退格"},
                                    shape=RoundedCornerShape(14.dp),contentPadding=PaddingValues(4.dp)){
                                    Text(key.toString(),fontSize=21.sp)
                                }
                            }
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())){
                        TextButton(onClick={
                            android.app.DatePickerDialog(context,{_,y,m,v->day=java.time.LocalDate.of(y,m+1,v)},
                                day.year,day.monthValue-1,day.dayOfMonth).apply{datePicker.maxDate=System.currentTimeMillis()}.show()
                        }){Text(if(day==java.time.LocalDate.now())"今天 ▾" else day.toString())}
                        Box{
                            TextButton(onClick={expanded=true}){Text(account+" ▾")}
                            DropdownMenu(expanded,{expanded=false}){
                                accounts.forEach{name->DropdownMenuItem(text={Text(name)},onClick={account=name;expanded=false})}
                            }
                        }
                    }
                    if(amount.isNotBlank() && cents==0L)Text("请输入正数，整数最多 8 位，小数最多 2 位")
                    if(!income){
                        OutlinedTextField(merchant,{merchant=it.take(40)},Modifier.fillMaxWidth(),label={Text("商户（选填）")},singleLine=true)
                        if(merchant.isNotBlank() && shop.isBlank())Text("请填写具体商户名，勿填手机号或订单号",color=MaterialTheme.colorScheme.error)
                        if(suggestion.category!="未分类"){
                            TextButton({category=suggestion.category;picked=true}){
                                Text((if(auto)"已推荐 " else "使用 ")+suggestion.category+" · "+suggestion.reason)
                            }
                        }
                    }
                    categories.chunked(3).forEach{group->
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            group.forEach{c-> FilterChip(selected==c,{category=c;picked=true},{Text(c)}) }
                        }
                    }
                    OutlinedTextField(note,{note=it.take(60)},Modifier.fillMaxWidth(),label={Text("备注（选填）")},singleLine=true)
                    Spacer(Modifier.height(8.dp))
                }
                Button({
                    save(cents,selected,note,account,day.atTime(initial.toLocalTime()).atZone(initial.zone).toInstant().toEpochMilli(),shop,picked)
                },Modifier.fillMaxWidth().heightIn(min=50.dp),enabled=cents!=0L && (income || merchant.isBlank() || shop.isNotBlank())){
                    Text(if(cents==0L)"请输入金额" else "保存"+(if(income)"收入" else "支出")+"  ·  "+selected)
                }
            }
        }
    }
    if(discard) AlertDialog(onDismissRequest={discard=false},title={Text("放弃本次填写？")},
        confirmButton={TextButton(close){Text("放弃",color=MaterialTheme.colorScheme.error)}},
        dismissButton={TextButton({discard=false}){Text("继续填写")}})
}
