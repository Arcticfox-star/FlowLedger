package dev.flowledger;

import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.regex.*;
import java.text.Normalizer;

/** Turn OCR lines into editable suggestions. Never infer the current year or time. */
public final class Receipt {
    private static final Pattern MONEY=Pattern.compile("(?<![\\d.])([+¥￥负−-]{0,3})(\\d{1,3}(?:,\\d{3})+|\\d{1,8})(\\.\\d{1,2})?(元?)(?![\\d.,])");
    private static final Pattern STAMP=Pattern.compile("(?<!\\d)(20\\d\\d)[年./-](\\d{1,2})[月./-](\\d{1,2})日?\\s*(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?!\\d)");
    private static final DateTimeFormatter FORMAT=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss",Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    public static long timestamp(String s){
        try{
            LocalDateTime t=LocalDateTime.parse(s.length()==16?s+":00":s,FORMAT);
            return t.getYear()<2000||t.getYear()>2099?0:t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        }catch(DateTimeException e){return 0;}
    }
    public static List<String[]> scan(List<String> lines){
        List<String[]> result=new ArrayList<>();
        List<String> dates=new ArrayList<>();
        String prior="",merchant="";
        for(String raw:lines){
            String s=Normalizer.normalize(raw,Normalizer.Form.NFKC).trim();
            if(s.length()>240)continue;
            Matcher date=STAMP.matcher(s);
            if(date.find()){
                String t=String.format(Locale.ROOT,"%s-%02d-%02d %02d:%s:%s",date.group(1),Integer.parseInt(date.group(2)),Integer.parseInt(date.group(3)),Integer.parseInt(date.group(4)),date.group(5),date.group(6)==null?"00":date.group(6));
                dates.add(timestamp(t)>0?t:"");
                continue;
            }
            if(s.matches(".*(退款|转账|提现|余额|优惠|合计|总计|累计|月支出|月收入|本月|失败|已关闭|订单号|单号|流水号|手续费|原价|待支付).*"))continue;
            if(s.matches("^(商户名称|商户全称|收款方|交易对方|商家名称)[: ]+.+"))merchant=s.replaceFirst("^[^: ]+[: ]+","");
            String compact=s.replaceAll("\\s+","");
            Matcher m=MONEY.matcher(compact);
            boolean found=false;
            while(m.find()){
                String prefix=m.group(1);
                if(prefix.isEmpty()&&m.group(4).isEmpty()&&(m.group(3)==null||!compact.matches("(?:支付成功|实付|支付金额|收入|支出|付款金额)?[0-9,.]+")))continue;
                if(m.group(3)==null&&m.group(4).isEmpty()&&!prefix.contains("¥"))continue;
                String amount=(m.group(2)+(m.group(3)==null?"":m.group(3))).replace(",","");
                if(Amount.parse(amount,false)==0)continue;
                String name=compact.substring(0,m.start()).replaceFirst("(支付成功|实付|付款金额|支付金额|收入|支出|金额|收款成功)[: ]?$","");
                if(name.isEmpty())name=prior;
                if(name.length()>32||name.matches(".*(\\d{5}|:|微信支付|支付宝|交易成功|支付成功|账单|详情|金额|付款|收款|退款|支出|收入|转账).*"))name="";
                result.add(new String[]{name,amount,"",prefix.contains("+")||compact.contains("收入")?"收入":prefix.matches(".*[负−-].*")||compact.matches(".*(支付成功|实付|支出|付款金额).*")?"支出":""});
                found=true;
            }
            if(!found&&!s.isEmpty())prior=s;
            else prior="";
        }
        if(result.size()==1&&!merchant.isEmpty()) result.get(0)[0]=merchant;
        if(result.size()==1&&dates.size()==1)result.get(0)[2]=dates.get(0);
        return result;
    }
}
