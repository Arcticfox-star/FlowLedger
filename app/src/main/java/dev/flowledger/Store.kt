package dev.flowledger

import android.content.Context
import android.database.Cursor
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import net.zetetic.database.DatabaseErrorHandler
import net.zetetic.database.sqlcipher.SQLiteDatabase
import android.database.sqlite.SQLiteDatabase as Plain

object Store {
    const val NAME="payments.db"
    private const val ALIAS="flowledger.db.v1"
    val protect=DatabaseErrorHandler{ throw IllegalStateException("账本无法打开，未删除原文件") }
    private var cached:String?=null

    @Synchronized fun open(c:Context):String{
        cached?.let{return it}
        System.loadLibrary("sqlcipher")
        val file=c.getDatabasePath(NAME)
        val legacy=file.isFile && file.inputStream().use{
            val header=ByteArray(16)
            it.read(header)==16 && String(header,Charsets.US_ASCII)=="SQLite format 3\u0000"
        }
        val prefs=c.getSharedPreferences("vault",Context.MODE_PRIVATE)
        val wrapped=prefs.getString("wrapped",null)
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        val pass=if(wrapped!=null){
            val blob=Base64.decode(wrapped,Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE,ks.getKey(ALIAS,null),GCMParameterSpec(128,blob,0,12))
            String(cipher.doFinal(blob,12,blob.size-12),Charsets.US_ASCII)
        }else{
            check(!file.exists()||legacy||file.length()==0L)
            val key=(ks.getKey(ALIAS,null) as? SecretKey)?:KeyGenerator.getInstance("AES","AndroidKeyStore").run{
                init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
                generateKey()
            }
            val secret=Base64.encodeToString(ByteArray(32).also{SecureRandom().nextBytes(it)},Base64.NO_WRAP)
            cipher.init(Cipher.ENCRYPT_MODE,key)
            check(cipher.iv.size==12)
            val blob=cipher.iv+cipher.doFinal(secret.toByteArray())
            check(prefs.edit().putString("wrapped",Base64.encodeToString(blob,Base64.NO_WRAP)).commit())
            secret
        }
        if(legacy)migrate(c,pass)
        cached=pass
        return pass
    }

    private fun migrate(c:Context,pass:String){
        val file=c.getDatabasePath(NAME)
        val tmp=c.getDatabasePath("ledger-convert.tmp")
        if(tmp.exists())check(Plain.deleteDatabase(tmp))
        var copied=0
        Plain.openDatabase(file.path,null,Plain.OPEN_READWRITE,android.database.DatabaseErrorHandler{error("无法读取旧账本")}).use{old->
            check(old.version in 1..5)
            old.disableWriteAheadLogging()
            old.rawQuery("PRAGMA integrity_check",null).use{check(it.moveToFirst() && it.getString(0)=="ok")}
            SQLiteDatabase.openOrCreateDatabase(tmp,pass,null,protect).use{dst->
                dst.beginTransaction()
                try{
                    Ledger.createSchema(dst)
                    old.rawQuery("SELECT * FROM bills ORDER BY id",null).use{src->
                        val cols=src.columnNames
                        check(cols.all{it.matches(Regex("[a-z_]+"))})
                        val query="INSERT INTO bills ("+cols.joinToString(",")+") VALUES ("+cols.joinToString(","){"?"}+")"
                        dst.compileStatement(query).use{insert->
                            while(src.moveToNext()){
                                for(i in cols.indices)when(src.getType(i)){
                                    Cursor.FIELD_TYPE_NULL->insert.bindNull(i+1)
                                    Cursor.FIELD_TYPE_INTEGER->insert.bindLong(i+1,src.getLong(i))
                                    Cursor.FIELD_TYPE_STRING->insert.bindString(i+1,src.getString(i))
                                    else->error("未知数据类型")
                                }
                                check(insert.executeInsert()==src.getLong(src.getColumnIndexOrThrow("id")))
                                copied++
                            }
                        }
                    }
                    dst.version=7
                    dst.setTransactionSuccessful()
                }finally{dst.endTransaction()}
            }
            SQLiteDatabase.openOrCreateDatabase(tmp,pass,null,protect).use{verify->
                verify.rawQuery("PRAGMA integrity_check",emptyArray<String>()).use{check(it.moveToFirst() && it.getString(0)=="ok")}
                verify.rawQuery("SELECT count(*) FROM bills",emptyArray<String>()).use{check(it.moveToFirst() && it.getInt(0)==copied)}
                old.rawQuery("SELECT * FROM bills ORDER BY id",null).use{src->
                    verify.rawQuery("SELECT "+src.columnNames.joinToString(",")+" FROM bills ORDER BY id",emptyArray<String>()).use{dest->
                        while(src.moveToNext()){
                            check(dest.moveToNext())
                            for(i in src.columnNames.indices)check(src.getString(i)==dest.getString(i))
                        }
                    }
                }
            }
        }
        for(db in listOf(tmp,file))for(suffix in listOf("-wal","-journal"))check(java.io.File(db.path+suffix).length()==0L)
        android.system.Os.rename(tmp.path,file.path)
    }
}
