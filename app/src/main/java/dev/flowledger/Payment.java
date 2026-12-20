package dev.flowledger;

import java.util.regex.*;
import java.math.BigDecimal;

public final class Payment {
    static final Pattern IGNORE = Pattern.compile("支付请求|待付款|支付中|未成功|失败后|应付|请支付|请付款|待扣款|预扣|登录码|验证码|动态码|失败|退款|撤销|取消|转账|收款(?!方[:：])|入账|还款|红包|待支付|余额不足|未支付|优惠券|登录|预授权|提醒您|请勿|测试消息");
    static final Pattern ACTION = Pattern.compile("支付成功|消费成功|成功扣款|支付支出|成功支付|付款成功|成功付款|已支付|已付款|消费支出|消费人民币|扣款成功|支出人民币|快捷支付支出");
    static final Pattern AMOUNT = Pattern.compile("(?<![0-9.,])([0-9]{1,8}(?:,[0-9]{3})*(?:[.][0-9]{1,2})?)(?![0-9.]|,[0-9])");
    public static long cents(String text) {
        if(text.length()>1024 || IGNORE.matcher(text).find()) return 0;
        if(text.matches("(?s).*(?:余额|可用额度|剩余可用|积分抵扣).*?[0-9].*"))return 0;
        Matcher action=ACTION.matcher(text);
        if(!action.find()) return 0;
        Matcher amount=AMOUNT.matcher(text);
        long value=0;
        while(amount.find()){
            String before=text.substring(0,amount.start()).trim();
            boolean marked=before.endsWith("¥")||before.endsWith("￥")||before.endsWith("人民币");
            if(!marked && !text.substring(amount.end()).trim().startsWith("元")) continue;
            if(before.matches("(?s).*[-−－] *([￥¥]|人民币)? *$"))return 0;
            if(value!=0 || amount.start()<action.end() || amount.start()-action.end()>16) return 0;
            if(!amount.group().matches("(?:[0-9]{1,8}|[0-9]{1,3}(?:,[0-9]{3}){1,2})(?:[.][0-9]{1,2})?")) return 0;
            value=new BigDecimal(amount.group().replace(",","")).movePointRight(2).longValueExact();
            if(value<=0 || value>9999999999L) return 0;
        }
        return value;
    }
    public static int state(int mode, boolean similar, boolean trusted) {
        return mode==0 ? -1 : mode==2 && !similar && trusted ? 1 : 0;
    }
}