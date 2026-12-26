package dev.flowledger

import android.app.Notification
import android.content.*
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteOpenHelper
import android.service.notification.*
import androidx.compose.runtime.mutableIntStateOf

val sources = listOf("微信支付","支付宝","银行通知")
val packages = mapOf("com.tencent.mm" to 0,"com.eg.android.AlipayGphone" to 1,
    "cmb.pb" to 2,"com.icbc" to 2,"com.chinamworld.main" to 2,"com.chinamworld.bocmbci" to 2)
val changed = mutableIntStateOf(0)
private val listenerOnline = androidx.compose.runtime.mutableStateOf(false)
val connected get() = listenerOnline.value
fun Context.settings() = getSharedPreferences("channels",Context.MODE_PRIVATE)
fun Context.mode(i:Int) = settings().getInt("mode$i",1)
data class Bill(val id:Long,val time:Long,val source:Int,val cents:Long,val state:Int,val similar:Boolean,val category:String,val note:String,val account:String,val target:String="",val refund:Long=0,val ref:String=""){
    val net get()=if(target.isEmpty()) cents-refund else 0L
    fun delta(name:String)=when(name){
        account -> refund-cents
        target -> cents
        else -> 0L
    }
}

class Ledger(private val c:Context):SQLiteOpenHelper(c,Store.NAME,Store.open(c),null,7,0,Store.protect,null,false){
    override fun onCreate(db:SQLiteDatabase)=createSchema(db)
    companion object {
    fun createSchema(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE bills(id INTEGER PRIMARY KEY, stamp INTEGER, source INTEGER, cents INTEGER, state INTEGER, similar INTEGER, demo INTEGER, token TEXT UNIQUE, category TEXT NOT NULL DEFAULT '未分类', note TEXT NOT NULL DEFAULT '', account TEXT NOT NULL DEFAULT '未分配', target TEXT NOT NULL DEFAULT '', refund INTEGER NOT NULL DEFAULT 0, ref TEXT NOT NULL DEFAULT '')")
        indexes(db)
        History.install(db)
        Learning.install(db)
    }
    private fun indexes(db:SQLiteDatabase){
        db.execSQL("CREATE UNIQUE INDEX import_ref ON bills(demo,ref) WHERE substr(ref,1,3)='id:'")
        db.execSQL("CREATE INDEX payment_time ON bills(demo,cents,stamp)")
    }
    }
    override fun onUpgrade(db:SQLiteDatabase,old:Int,new:Int){
        if(old<2){
            db.execSQL("ALTER TABLE bills ADD COLUMN category TEXT NOT NULL DEFAULT '未分类'")
            db.execSQL("ALTER TABLE bills ADD COLUMN note TEXT NOT NULL DEFAULT ''")
        }
        if(old<3) db.execSQL("ALTER TABLE bills ADD COLUMN account TEXT NOT NULL DEFAULT '未分配'")
        if(old<4){
            db.execSQL("ALTER TABLE bills ADD COLUMN target TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE bills ADD COLUMN refund INTEGER NOT NULL DEFAULT 0")
        }
        if(old<5){
            db.execSQL("ALTER TABLE bills ADD COLUMN ref TEXT NOT NULL DEFAULT ''")
            indexes(db)
        }
        if(old<6)History.install(db)
        if(old<7)Learning.install(db)
    }
    fun transfer(demo:Boolean,from:String,to:String,n:Long){
        require(from!=to && n>0 && from in c.wallets().drop(1) && to in c.wallets().drop(1))
        writableDatabase.execSQL("INSERT INTO bills(stamp,source,cents,state,similar,demo,category,account,target) VALUES(?,3,?,1,0,?,?,?,?)",
            arrayOf(System.currentTimeMillis(),n,if(demo)1 else 0,if(to=="信用卡")"信用卡还款" else "转账",from,to))
    }
    fun refund(b:Bill,n:Long){
        if(b.refund==n)return
        require(n in 0..b.cents && b.target.isEmpty())
        writableDatabase.execSQL("UPDATE bills SET refund=? WHERE id=?",arrayOf(n,b.id))
    }
    fun remove(id:Long) = writableDatabase.execSQL("UPDATE bills SET state=-2 WHERE id=? AND state=1",arrayOf(id))
    fun recover(id:Long,demo:Boolean)=writableDatabase.execSQL("UPDATE bills SET state=1 WHERE id=? AND demo=? AND state=-2",arrayOf(id,if(demo)1 else 0))
    fun trash(demo:Boolean)=readableDatabase.rawQuery("SELECT id,category,note,cents,stamp FROM bills WHERE demo=? AND state=-2 ORDER BY stamp DESC",arrayOf(if(demo)"1" else "0")).use{cur->
        buildList{while(cur.moveToNext())add(cur.getLong(0) to (java.time.Instant.ofEpochMilli(cur.getLong(4)).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()+" · "+cur.getString(1)+" "+cur.getString(2)+" "+cash(cur.getLong(3))))}
    }
    fun learning(demo:Boolean)=c.settings().getBoolean("learning:$demo",true)
    fun shops(demo:Boolean)=Learning.read(readableDatabase,demo,learning(demo))
    fun saveBill(id:Long?,demo:Boolean, cents:Long, category:String, note:String, account:String,stamp:Long,merchant:String,picked:Boolean){
        val db=writableDatabase
        val book=if(demo)1 else 0
        require(cents!=0L)
        db.beginTransaction()
        try{
            if(id!=null && !picked && db.rawQuery("SELECT b.id FROM bills b LEFT JOIN merchant_tags t ON t.bill=b.id WHERE b.id=? AND b.demo=? AND b.cents=? AND b.category=? AND b.note=? AND b.account=? AND b.stamp=? AND coalesce(t.shop,'')=?",arrayOf("$id","$book","$cents",category,note.trim(),account,"$stamp",merchant)).use{it.moveToFirst()}){
                db.setTransactionSuccessful()
                return
            }
            val row=if(id!=null){
                db.compileStatement("UPDATE bills SET cents=?,category=?,note=?,account=?,stamp=? WHERE id=? AND demo=?").use{
                    it.bindLong(1,cents);it.bindString(2,category);it.bindString(3,note.trim())
                    it.bindString(4,account);it.bindLong(5,stamp);it.bindLong(6,id);it.bindLong(7,book.toLong())
                    check(it.executeUpdateDelete()==1)
                }
                id
            }else db.compileStatement("INSERT INTO bills(stamp,source,cents,state,similar,demo,category,note,account) VALUES(?,3,?,1,0,?,?,?,?)").use{
                it.bindLong(1,stamp);it.bindLong(2,cents);it.bindLong(3,book.toLong())
                it.bindString(4,category);it.bindString(5,note.trim());it.bindString(6,account)
                it.executeInsert().also{newId->check(newId>0)}
            }
            val shop=if(cents>0)Merchants.clean(merchant) else ""
            val teach=picked && learning(demo) && category!="未分类"
            val previous=if(id==null)null else db.rawQuery("SELECT shop,chosen FROM merchant_tags WHERE bill=?",arrayOf(id.toString())).use{
                if(it.moveToFirst())it.getString(0) to it.getString(1) else null
            }
            if(teach || shop!=previous?.first.orEmpty() || (!previous?.second.isNullOrEmpty() && previous?.second!=category))
                Learning.tag(db,row,shop,if(teach)category else "")
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    fun add(index:Int, amount:Long, stamp:Long, token:String, demo:Boolean, mode:Int, trusted:Boolean,text:String="",shop:String=""):String {
        if(mode==0) return "渠道已关闭"
        if(amount<=0) return "未识别到明确支出"
        val db=writableDatabase
        val test=if(demo) 1 else 0
        db.beginTransaction()
        try {
            val category=Merchants.suggest(shop,text,c.rules(),if(shop.isBlank()) emptyMap() else shops(demo).habits).category
            val near=db.rawQuery("SELECT b.stamp,b.ref,b.source,t.shop FROM bills b LEFT JOIN merchant_tags t ON t.bill=b.id WHERE b.demo=? AND b.cents=? AND b.state>=0 AND b.target='' AND b.stamp BETWEEN ? AND ?",
                arrayOf("$test","$amount",(stamp-600000).toString(),(stamp+600000).toString())).use{cur->
                var found=false
                while(!found && cur.moveToNext()){
                    val prior=cur.getInt(2)
                    found=Merchants.near(stamp-cur.getLong(0),cur.getString(1).isNotBlank(),
                        Merchants.same(shop,cur.getString(3).orEmpty()),(prior==2 && index<2)||(index==2 && prior<2))
                }
                found
            }
            val status=Payment.state(mode,near,trusted)
            val values=ContentValues().apply {
                put("category",category);put("stamp",stamp);put("source",index);put("cents",amount);put("state",status)
                put("demo",test);put("token",token);put("similar",if(near) 1 else 0)
            }
            val id=db.insertWithOnConflict("bills",null,values,SQLiteDatabase.CONFLICT_IGNORE)
            if(id>0 && shop.isNotBlank())Learning.tag(db,id,shop)
            db.setTransactionSuccessful()
            return when {
                id<0 -> "已跳过相同通知"
                status==1 -> "已自动入账"
                near -> "疑似重复，请核对"
                else -> "已加入待确认"
            }
        } finally { db.endTransaction() }
    }
    fun rows(demo:Boolean,includeTrash:Boolean=false)=readableDatabase.rawQuery("SELECT id,stamp,source,cents,state,similar,category,note,account,target,refund,ref FROM bills WHERE (state>=0 OR (state=-2 AND CAST(? AS INTEGER)=1)) AND demo=? ORDER BY stamp DESC,id DESC",arrayOf(if(includeTrash)"1" else "0",if(demo)"1" else "0")).use {
        buildList { while(it.moveToNext()) add(Bill(it.getLong(0),it.getLong(1),it.getInt(2),it.getLong(3),it.getInt(4),it.getInt(5)==1,it.getString(6),it.getString(7),it.getString(8),it.getString(9),it.getLong(10),it.getString(11))) }
    }
    fun update(id:Long,state:Int) = writableDatabase.execSQL("UPDATE bills SET state=?,ref=CASE WHEN ?=-1 THEN '' ELSE ref END WHERE id=?",arrayOf(state,state,id))
}
class PaymentListener:NotificationListenerService(){
    override fun onListenerConnected(){
        super.onListenerConnected()
        listenerOnline.value=true
        changed.intValue++
    }
    override fun onListenerDisconnected(){
        super.onListenerDisconnected()
        listenerOnline.value=false
        changed.intValue++
        reconnectListener()
    }
    override fun onDestroy(){
        listenerOnline.value=false
        changed.intValue++
        super.onDestroy()
    }
    override fun onNotificationPosted(s:StatusBarNotification) {
        val i=packages[s.packageName]?:return
        val mode=mode(i)
        if(mode==0 || s.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras=s.notification.extras?:return
        val title=extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        if(i==0 && title !in listOf("微信支付","微信支付凭证")) return
        val body=(extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?:extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val amount=Payment.cents("$title $body")
        if(amount==0L) return
        val key=java.security.MessageDigest.getInstance("SHA-256").digest((s.key+"|"+s.postTime).toByteArray())
        val token=android.util.Base64.encodeToString(key,android.util.Base64.NO_WRAP)
        // Chat titles may be imitated. Require review unless a payment channel is explicit.
        val trusted=when(i){
            0 -> s.notification.channelId.contains("pay",true)
            1 -> title in listOf("支付宝","支付成功","付款成功","支付宝支付")
            else -> true
        }
        val shop=Merchants.extract(body)
        executor.execute{
        val result=runCatching{Ledger(applicationContext).use{it.add(i,amount,s.postTime,token,false,mode,trusted,"$title $body",shop)}}.getOrDefault("写入失败，请检查账本")
        settings().edit().putString("lastResult",sources[i]+" · "+result+" · "+java.time.LocalDateTime.now().toString().take(16).replace("T"," ")).apply()
        android.os.Handler(mainLooper).post{changed.intValue++}
        }
    }
    companion object{ private val executor=java.util.concurrent.Executors.newSingleThreadExecutor() }
}
