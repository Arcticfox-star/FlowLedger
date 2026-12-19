package dev.flowledger

import net.zetetic.database.sqlcipher.SQLiteDatabase

object Learning {
    fun install(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE merchant_tags(seq INTEGER PRIMARY KEY AUTOINCREMENT,bill INTEGER UNIQUE NOT NULL,shop TEXT NOT NULL,chosen TEXT NOT NULL)")
        db.execSQL("CREATE TRIGGER forget_deleted AFTER DELETE ON bills BEGIN DELETE FROM merchant_tags WHERE bill=OLD.id; END")
        db.execSQL("CREATE TABLE linked_shops(batch INTEGER NOT NULL,bill INTEGER NOT NULL,PRIMARY KEY(batch,bill))")
        db.execSQL("CREATE TRIGGER forget_link AFTER UPDATE OF undone ON batches WHEN NEW.undone=1 AND OLD.undone=0 BEGIN DELETE FROM merchant_tags WHERE bill IN (SELECT bill FROM linked_shops WHERE batch=NEW.id); DELETE FROM linked_shops WHERE batch=NEW.id; END")
        db.execSQL("CREATE TRIGGER forget_batch AFTER DELETE ON batches BEGIN DELETE FROM linked_shops WHERE batch=OLD.id; END")
    }
    fun tag(db:SQLiteDatabase,id:Long,shop:String,choice:String=""){
        if(shop.isBlank())db.execSQL("DELETE FROM merchant_tags WHERE bill=?",arrayOf(id))
        else db.execSQL("INSERT OR REPLACE INTO merchant_tags(bill,shop,chosen) VALUES(?,?,?)",arrayOf(id,shop,choice))
    }
    fun read(db:SQLiteDatabase,demo:Boolean,enabled:Boolean):Shops{
        val names=mutableMapOf<Long,String>()
        val samples=mutableMapOf<String,MutableList<String>>()
        db.rawQuery("SELECT t.bill,t.shop,CASE WHEN b.state=1 AND b.cents>0 AND b.target='' AND b.refund<b.cents AND b.category=t.chosen THEN t.chosen ELSE '' END FROM merchant_tags t JOIN bills b ON b.id=t.bill WHERE b.demo=? AND b.state>=0 ORDER BY t.seq DESC",arrayOf(if(demo)"1" else "0")).use{cur->
            while(cur.moveToNext()){
                val name=cur.getString(1)
                names[cur.getLong(0)]=name
                val cat=cur.getString(2)
                if(enabled && cat.isNotBlank()){
                    val list=samples.getOrPut(Merchants.key(name)){mutableListOf()}
                    if(list.size<5)list.add(cat)
                }
            }
        }
        return Shops(names,samples.mapValues{Merchants.learn(it.value)})
    }
    fun forget(db:SQLiteDatabase,demo:Boolean,key:String?){
        db.beginTransaction()
        try{
            read(db,demo,false).names.forEach{(id,name)->
                if(key==null || Merchants.key(name)==key)
                    db.execSQL("UPDATE merchant_tags SET chosen='' WHERE bill=?",arrayOf(id))
            }
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
}
