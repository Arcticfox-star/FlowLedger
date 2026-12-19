package dev.flowledger

import android.content.ContentValues
import net.zetetic.database.sqlcipher.SQLiteDatabase
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*

data class Batch(val id:Long,val at:Long,val source:Int,val added:Int,val merged:Int,val undone:Boolean,val conflicts:Int)

object History {
    // Every change is recorded inside the import transaction. Never infer ownership from source or date.
    val schema=listOf(
        """CREATE TABLE batches(id INTEGER PRIMARY KEY AUTOINCREMENT, demo INTEGER NOT NULL, at_ms INTEGER NOT NULL, source INTEGER NOT NULL, added INTEGER NOT NULL, merged INTEGER NOT NULL, undone INTEGER NOT NULL DEFAULT 0)""",
        """CREATE TABLE changes(batch INTEGER NOT NULL, bill INTEGER NOT NULL, created INTEGER NOT NULL CHECK(created IN (0,1)), dirty INTEGER NOT NULL DEFAULT 0, old_source INTEGER, old_state INTEGER, old_note TEXT, old_category TEXT, old_account TEXT, old_ref TEXT, PRIMARY KEY(batch,bill))""",
        """CREATE INDEX changes_bill ON changes(bill)""",
        """CREATE TRIGGER edited AFTER UPDATE ON bills BEGIN UPDATE changes SET dirty=1 WHERE bill=OLD.id AND dirty=0; END""",
        """CREATE TRIGGER removed AFTER DELETE ON bills BEGIN UPDATE changes SET dirty=1 WHERE bill=OLD.id AND dirty=0; END""",
        """CREATE TRIGGER reverse_batch AFTER UPDATE OF undone ON batches
        WHEN OLD.undone=0 AND NEW.undone=1 BEGIN
          SELECT CASE WHEN NEW.added+NEW.merged=0
            OR NEW.added<>(SELECT count(*) FROM changes WHERE batch=NEW.id AND created=1)
            OR NEW.merged<>(SELECT count(*) FROM changes WHERE batch=NEW.id AND created=0)
            OR EXISTS(SELECT 1 FROM changes c LEFT JOIN bills b ON b.id=c.bill
                WHERE c.batch=NEW.id AND (c.dirty<>0 OR b.id IS NULL OR b.demo IS NOT NEW.demo OR b.ref='' OR (c.created=1 AND b.token IS NOT NULL)))
            THEN RAISE(ABORT,'batch conflict') END;
          DELETE FROM bills WHERE demo=NEW.demo AND token IS NULL AND id IN
              (SELECT bill FROM changes WHERE batch=NEW.id AND created=1);
          SELECT CASE WHEN changes()<>NEW.added THEN RAISE(ABORT,'insert mismatch') END;
          UPDATE bills SET
              source=(SELECT old_source FROM changes WHERE batch=NEW.id AND bill=bills.id),
              state=(SELECT old_state FROM changes WHERE batch=NEW.id AND bill=bills.id),
              note=(SELECT old_note FROM changes WHERE batch=NEW.id AND bill=bills.id),
              category=(SELECT old_category FROM changes WHERE batch=NEW.id AND bill=bills.id),
              account=(SELECT old_account FROM changes WHERE batch=NEW.id AND bill=bills.id),
              ref=(SELECT old_ref FROM changes WHERE batch=NEW.id AND bill=bills.id)
            WHERE demo=NEW.demo AND id IN (SELECT bill FROM changes WHERE batch=NEW.id AND created=0);
          SELECT CASE WHEN changes()<>NEW.merged THEN RAISE(ABORT,'merge mismatch') END;
          DELETE FROM changes WHERE batch=NEW.id;
        END"""
    )
    fun install(sql:SQLiteDatabase)=schema.forEach{sql.execSQL(it)}
    fun begin(sql:SQLiteDatabase,demo:Boolean,source:Int,choices:Collection<Long>):Long{
        check(sql.inTransaction())
        return sql.insertOrThrow("batches",null,ContentValues().apply{
            put("at_ms",System.currentTimeMillis());put("demo",if(demo)1 else 0);put("source",source)
            put("added",choices.count{it==0L});put("merged",choices.count{it>0})
        })
    }
    const val capture="INSERT INTO changes(batch,bill,created,old_source,old_state,old_note,old_category,old_account,old_ref) SELECT ?,id,0,source,state,note,category,account,ref FROM bills WHERE id=? AND ref=''"
    const val inserted="INSERT INTO changes(batch,bill,created) VALUES(?,?,1)"
    const val undo="UPDATE batches SET undone=1 WHERE id=? AND demo=? AND undone=0"
    fun history(db:Ledger,demo:Boolean)=db.readableDatabase.rawQuery(
        "SELECT id,at_ms,source,added,merged,undone,(SELECT count(*) FROM changes WHERE batch=batches.id AND dirty=1) FROM batches WHERE demo=? ORDER BY id DESC",arrayOf(if(demo)"1" else "0")).use {
        buildList{while(it.moveToNext())add(Batch(it.getLong(0),it.getLong(1),it.getInt(2),it.getInt(3),it.getInt(4),it.getInt(5)==1,it.getInt(6)))}
    }
    fun reverse(db:Ledger,demo:Boolean,id:Long){
        db.writableDatabase.compileStatement(undo).use{
            it.bindLong(1,id);it.bindLong(2,if(demo)1L else 0L)
            check(it.executeUpdateDelete()==1)
        }
    }
    fun clearDemo(sql:SQLiteDatabase){
        sql.beginTransaction()
        try{
            sql.execSQL("DELETE FROM changes WHERE batch IN (SELECT id FROM batches WHERE demo=1)")
            sql.delete("batches","demo=1",null)
            sql.delete("bills","demo=1",null)
            sql.setTransactionSuccessful()
        }finally{sql.endTransaction()}
    }
}

@Composable fun BatchHistory(ledger:Ledger,demo:Boolean){
    val c=LocalContext.current
    var open by remember(demo){mutableStateOf(false)}
    var request by remember(demo){mutableStateOf<Batch?>(null)}
    var status by remember(demo){mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val data=remember(demo,changed.intValue){History.history(ledger,demo)}
    Block{
        Text("导入历史 · "+if(demo)"模拟账本" else "本地账本",style=MaterialTheme.typography.titleMedium)
        Text("仅支持本机 0.5.0 起的导入。撤销不影响其他批次。",fontSize=13.sp)
        OutlinedButton({open=true}){Text("查看批次与撤销  ·  "+data.size)}
    }
    if(open) AlertDialog(onDismissRequest={if(!busy)open=false},title={Text("导入历史")},text={
        Column{
            if(status.isNotBlank())Text(status,color=MaterialTheme.colorScheme.primary)
            if(data.isEmpty())Text("还没有可追溯的导入。旧版账单和恢复的备份不参与撤销。")
            LazyColumn(Modifier.heightIn(max=410.dp)){
                items(data,key={it.id}){b->
                    val at=Instant.ofEpochMilli(b.at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                    HorizontalDivider()
                    Text("#"+b.id+"  "+sources[b.source]+"  "+at,Modifier.padding(top=12.dp),fontSize=14.sp)
                    Text("新增 "+b.added+" · 合并 "+b.merged)
                    when{
                        b.undone->Text("已撤销",Modifier.padding(vertical=10.dp))
                        b.conflicts>0->Text("有 "+b.conflicts+" 笔已变动，已暂停整批撤销。",color=MaterialTheme.colorScheme.error)
                        else->TextButton({request=b},enabled=!busy){Text("撤销本批")}
                    }
                }
            }
        }
    },confirmButton={TextButton({open=false},enabled=!busy){Text("关闭")}})
    request?.let{b->
        AlertDialog(onDismissRequest={if(!busy)request=null},title={Text("撤销第 "+b.id+" 批？")},text={
            Text("仅删除本批新建的 "+b.added+" 笔。合并的 "+b.merged+" 笔将还原原始内容及确认状态，保留原自动记账记录。操作完成后不能直接重做。")
        },confirmButton={Button({
            busy=true
            scope.launch{
                status=try{
                    withContext(Dispatchers.IO){Ledger(c).use{History.reverse(it,demo,b.id)}}
                    changed.intValue++
                    "已撤销 #"+b.id+"，还原 "+b.merged+" 笔"
                }catch(e:Exception){"账本有变化或写入失败，本批未撤销。"}
                busy=false;request=null
            }
        },enabled=!busy){Text(if(busy)"正在还原" else "确认撤销")}},dismissButton={TextButton({request=null},enabled=!busy){Text("取消")}})
    }
}
