package dev.flowledger

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

data class Habit(val category:String,val votes:Int,val total:Int,val active:Boolean)
data class Suggestion(val category:String,val reason:String)
data class Shops(val names:Map<Long,String> = emptyMap(),val habits:Map<String,Habit> = emptyMap())

object Merchants {
    private val generic=setOf("微信支付","支付宝","商户消费","商家","财付通","其他","未知","未分类","付款成功","支付成功","银行卡","商户","个人收款码","扫码支付")
    private val label=Regex("""(?:商户名称|商家名称|交易商户|交易对方|收款方|商户|商家)[：:][ \t]*([^，,。；;\r\n|【】]+)""")
    private val toShop=Regex("""(?:向|在)([^，,。；;\r\n]{2,32}?)(?:支付成功|付款成功|成功支付|成功付款|消费人民币|支付了|付款了)""")
    private val sensitive=Regex("""\d{7}|验证码|订单号|交易号|卡号|余额|尾号|https?://|@|支付成功|付款成功|人民币|[¥￥]""")
    fun clean(raw:String):String{
        val s=Normalizer.normalize(raw,Normalizer.Form.NFKC).trim().replace(Regex("""\s+""")," ")
        return if(s.length in 2..40 && s.any{it.isLetter()} && !sensitive.containsMatchIn(s) && key(s) !in generic)s else ""
    }
    fun key(s:String)=Normalizer.normalize(s,Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(" ","")
    fun extract(body:String):String{
        val raw=label.find(body)?.groupValues?.get(1) ?: toShop.find(body)?.groupValues?.get(1) ?: return ""
        return clean(raw.trim().split(Regex("""\s+(?:金额|时间|商品|支付方式|订单号|交易时间|付款方式)[:：]"""),limit=2)[0])
    }
    // Samples are ordered by the most recent explicit selection, one per bill.
    fun learn(samples:List<String>):Habit{
        val recent=samples.take(5)
        val last=recent.first()
        val votes=recent.count{it==last}
        return Habit(last,votes,recent.size,votes>=2 && votes*3>=recent.size*2)
    }
    fun suggest(shop:String,text:String,rules:Map<String,String>,habits:Map<String,Habit>):Suggestion{
        val context="$shop $text"
        val normalized=key(context)
        val hit=rules.keys.sorted().sortedByDescending{key(it).length}.firstOrNull{key(it).isNotEmpty() && normalized.contains(key(it))}
        if(hit!=null)return Suggestion(rules.getValue(hit),"关键词 · $hit")
        val h=habits[key(shop)]
        if(h!=null && h.active)return Suggestion(h.category,"分类习惯 · "+h.votes+"/"+h.total)
        val category=classify(context,emptyMap())
        return Suggestion(category,if(category=="未分类")"暂无匹配" else "内置规则")
    }
    fun same(a:String,b:String)=a.isNotBlank() && key(a)==key(b)
    fun near(delta:Long,imported:Boolean,sameShop:Boolean,bankPair:Boolean):Boolean =
        abs(delta)<=when{
            imported||sameShop->600000L
            bankPair->300000L
            else->120000L
        }
}
