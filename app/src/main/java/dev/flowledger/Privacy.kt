package dev.flowledger

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream

fun Context.labels(key:String)=settings().getStringSet(key,emptySet()).orEmpty().sorted()
fun Context.wallets()=accounts+labels("wallet")
fun validLabel(name:String)=name.length in 1..12 && name.none{it==':' || it.isISOControl()}

@Composable fun ManageLabels(c:Context){
    var kind by remember{mutableStateOf("账户")}
    var value by remember{mutableStateOf("")}
    val group=if(kind=="账户")"wallet" else "category"
    val labels=remember(group,changed.intValue){c.labels(group)}
    val name=value.trim()
    Block{
        Text("自定义账户与支出分类",style=MaterialTheme.typography.titleMedium)
        Choices(listOf("账户","支出分类"),kind){kind=it}
        Text(labels.joinToString(" · ").ifBlank{"两个账本共用名称，分别计算余额。"},fontSize=13.sp)
        OutlinedTextField(value,{value=it.take(12)},singleLine=true,label={Text("新名称")})
        TextButton({
            c.settings().edit().putStringSet(group,(labels+name).toSet()).apply()
            changed.intValue++;value=""
        },enabled=validLabel(name)&&name !in labels+accounts+cats+listOf("工资","奖金","未分类","转账","信用卡还款")){
            Text("添加"+kind)
        }
    }
}

@Suppress("DEPRECATION")
fun MainActivity.authenticate(success:()->Unit,fail:()->Unit){
    if(Build.VERSION.SDK_INT<29 || !getSystemService(KeyguardManager::class.java).isDeviceSecure){fail();return}
    BiometricPrompt.Builder(this).setTitle("解锁拾帐").setDeviceCredentialAllowed(true).build()
        .authenticate(CancellationSignal(),mainExecutor,object:BiometricPrompt.AuthenticationCallback(){
            override fun onAuthenticationSucceeded(result:BiometricPrompt.AuthenticationResult){success()}
            override fun onAuthenticationError(code:Int,msg:CharSequence){fail()}
        })
}
@Composable fun LockOption(a:MainActivity){
    if(Build.VERSION.SDK_INT<29)return
    var enabled by remember{mutableStateOf(a.settings().getBoolean("lock",false))}
    var error by remember{mutableStateOf(false)}
    Block{
        Text("应用锁",style=MaterialTheme.typography.titleMedium)
        Text("启动或从后台返回时使用系统指纹等生物识别或锁屏密码。系统文件选择器返回时免验。启用后防截屏。",fontSize=13.sp)
        Switch(enabled,{next->a.authenticate({
            enabled=next
            a.settings().edit().putBoolean("lock",next).apply()
            changed.intValue++;error=false
        },{error=true})})
        if(error)Text("验证取消或未设置安全锁屏。")
    }
}

@Composable fun backupControl(demo:Boolean,c:Context):@Composable ()->Unit{
    var result by remember(demo){mutableStateOf("")}
    var uri by remember{mutableStateOf<android.net.Uri?>(null)}
    var saving by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){u->
        saving=true;uri=u
    }
    val load=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){u->
        saving=false;uri=u
    }
    uri?.let{file->
        var pw by remember{mutableStateOf("")}
        var repeat by remember{mutableStateOf("")}
        AlertDialog(onDismissRequest={if(!busy)uri=null},title={Text(if(saving)"加密导出" else "恢复备份")},text={
            Column{
                Text(if(saving)"至少 10 位。丢失密码将无法恢复。取消时可能留下空文件。" else "旧版明文 JSON 请留空。恢复只允许同类型空账本。")
                OutlinedTextField(pw,{pw=it.take(256)},label={Text("备份密码")},singleLine=true,visualTransformation=PasswordVisualTransformation())
                if(saving)OutlinedTextField(repeat,{repeat=it.take(256)},label={Text("重复密码")},singleLine=true,visualTransformation=PasswordVisualTransformation())
            }
        },confirmButton={
            Button({
                busy=true
                val pass=pw.toCharArray()
                scope.launch{
                    result=try{
                        withContext(Dispatchers.IO){
                            Ledger(c).use{db->
                                if(saving){
                                    val bytes=snapshot(db,demo,c).toByteArray()
                                    require(bytes.size<=32*1024*1024)
                                    val data=BackupCodec.seal(bytes,pass)
                                    requireNotNull(c.contentResolver.openOutputStream(file,"wt")).use{it.write(data)}
                                    "已导出加密备份"
                                }else{
                                    val data=requireNotNull(c.contentResolver.openInputStream(file)).use{Statement.read(it,32*1024*1024+48)}
                                    val bytes=if(pass.isEmpty())data else BackupCodec.open(data,pass)
                                    val count=restore(db,demo,c,String(bytes,Charsets.UTF_8))
                                    "已恢复 $count 笔"
                                }
                            }
                        }
                    }catch(e:Exception){if(e.message=="账单已恢复，设置写入失败")e.message!! else if(saving)"保存失败，请检查文件位置或大小" else "未恢复。请核对密码、文件与空账本条件。"}
                    finally{pass.fill('\u0000');uri=null;busy=false;changed.intValue++}
                }
            },enabled=!busy && (!saving || (pw.length>=10 && pw==repeat))){Text(if(busy)"处理中…" else "确认")}
        },dismissButton={TextButton({uri=null},enabled=!busy){Text("取消")}})
    }
    return {
        Block{
            Text(if(demo)"模拟账本备份" else "本地账本备份",style=MaterialTheme.typography.titleMedium)
            Text("包含账单、分类样本、预算、期初、名称、固定计划与共用关键词。恢复时保留现有同名规则和计划。不含回收站、授权、渠道模式及撤销历史。",fontSize=13.sp)
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                TextButton({export.launch(if(demo)"Flow-demo.flb" else "Flow-local.flb")}){Text("加密导出")}
                TextButton({load.launch(arrayOf("*/*"))}){Text("从文件恢复")}
            }
            if(result.isNotBlank())Text(result)
        }
    }
}
