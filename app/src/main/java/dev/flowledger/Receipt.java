package dev.flowledger;

import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.regex.*;
import java.text.Normalizer;

/** Turn OCR lines into editable suggestions. Missing years use the latest occurrence on or before the reference date. */
public final class Receipt {
    private static final Pattern MONEY=Pattern.compile("(?<![\\d.])([+¥￥负−-]{0,3})(\\d{1,3}(?:,\\d{3})+|\\d{1,8})(\\.\\d{1,2})?(元?)(?![\\d.,])");
    private static final Pattern DAY=Pattern.compile("(?<![0-9])(?:(20[0-9]{2})[年./-])?([0-9]{1,2})[月/-]([0-9]{1,2})日?(?![0-9])");
    private static final Pattern MONTH=Pattern.compile("^(20[0-9]{2})年([0-9]{1,2})月$");
    private static final Pattern CLOCK=Pattern.compile("(?<![0-9])([0-9]{1,2}):([0-9]{2})(?::([0-9]{2}))?(?![0-9])");
    private static final DateTimeFormatter FORMAT=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss",Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    public static long timestamp(String s){
        try{
            LocalDateTime t=LocalDateTime.parse(s.length()==16?s+":00":s,FORMAT);
            return t.getYear()<2000||t.getYear()>2099?0:t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        }catch(DateTimeException e){return 0;}
    }
    public static List<String[]> scan(List<String> lines){
        return scan(lines, LocalDate.now());
    }
    public static List<String[]> scan(List<String> lines, LocalDate reference){
        List<String[]> result=new ArrayList<>();
        List<Integer> moneyAt=new ArrayList<>(), timeAt=new ArrayList<>();
        LocalDate day=null;
        YearMonth month=null;
        int pos=0;
        List<String> dates=new ArrayList<>();
        String prior="",merchant="";
        for(String raw:lines){
            String s=Normalizer.normalize(raw,Normalizer.Form.NFKC).trim();
            if(s.length()>240)continue;
            pos++;
            String clean=s.replaceAll("\\s*:\\s*",":").replaceAll("\\s*([年月日])\\s*","$1");
            Matcher heading=MONTH.matcher(clean);
            if(heading.matches()){
                day=null;prior="";
                try{month=YearMonth.of(Integer.parseInt(heading.group(1)),Integer.parseInt(heading.group(2)));}
                catch(DateTimeException ignored){month=null;}
                continue;
            }
            Matcher clock=CLOCK.matcher(clean);
            boolean timed=clock.find();
            String before=timed?clean.substring(0,clock.start()).trim():clean;
            if(before.matches("20[0-9]{2}[.][0-9]{1,2}[.][0-9]{1,2}")){
                clean=clean.replace(before,before.replace('.','-'));
                before=before.replace('.','-');
                clock=CLOCK.matcher(clean);
                if(timed)clock.find();
            }
            Matcher date=DAY.matcher(before);
            String label="";
            if(date.find() && (timed||before.matches(".*(月|日|星期|周).*")||date.start()==0 && date.end()==before.length() && !before.contains("."))){
                label=date.group();
                try{
                    int m=Integer.parseInt(date.group(2)),d=Integer.parseInt(date.group(3));
                    boolean known=date.group(1)!=null||month!=null&&month.getMonthValue()==m;
                    int year=date.group(1)!=null?Integer.parseInt(date.group(1)):known?month.getYear():reference.getYear();
                    day=LocalDate.of(year,m,d);
                    if(!known&&day.isAfter(reference))day=day.minusYears(1);
                }catch(DateTimeException invalid){day=null;}
            }else if(before.contains("今天")||before.contains("昨天")||before.contains("前天")){
                label=before.contains("今天")?"今天":before.contains("昨天")?"昨天":"前天";
                day=reference.minusDays(label.equals("今天")?0:label.equals("昨天")?1:2);
            }else if(month!=null&&before.matches("[0-9]{1,2}日")){
                label=before;
                try{day=month.atDay(Integer.parseInt(before.substring(0,before.length()-1)));}
                catch(DateTimeException invalid){day=null;}
            }
            if(timed){
                int hour=Integer.parseInt(clock.group(1));
                if(before.contains("下午")&&hour<12)hour+=12;
                if(before.contains("上午")&&hour==12)hour=0;
                String t=String.format(Locale.ROOT,"%s %02d:%s:%s",day,hour,clock.group(2),clock.group(3)==null?"00":clock.group(3));
                if(day!=null){
                    dates.add(timestamp(t)>0?t:"");
                    timeAt.add(pos);
                }
                clean=clock.replaceFirst(" ");
            }
            if(!label.isEmpty())clean=clean.replace(label," ");
            s=clean.replaceFirst("(交易时间|支付时间|付款时间|创建时间|上午|下午|星期[一二三四五六日]|周[一二三四五六日])[: ]*","").trim();
            if(s.isEmpty())continue;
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
                moneyAt.add(pos);
                result.add(new String[]{name,amount,"",prefix.contains("+")||compact.contains("收入")?"收入":prefix.matches(".*[负−-].*")||compact.matches(".*(支付成功|实付|支出|付款金额).*")?"支出":""});
                found=true;
            }
            if(!found&&!s.isEmpty())prior=s;
            else prior="";
        }
        if(result.size()==1&&!merchant.isEmpty()) result.get(0)[0]=merchant;
        // Aligned lines win. Never shift all following timestamps across a missing row.
        boolean aligned=result.size()==dates.size();
        for(int i=0;aligned && i<dates.size();i++){
            int m=moneyAt.get(i), t=timeAt.get(i);
            if(result.size()>1 && (Math.abs(t-m)>3 || i>0 && t<=moneyAt.get(i-1)
                    || i+1<result.size() && t>=moneyAt.get(i+1)))aligned=false;
        }
        for(int i=0;i<result.size();i++){
            int m=moneyAt.get(i);
            int k=aligned?i:timeAt.indexOf(m);
            if(k<0){
                // For incomplete lists keep only an isolated neighbouring clock.
                for(int j=0;j<timeAt.size();j++){
                    int t=timeAt.get(j);
                    if(Math.abs(t-m)!=1 || moneyAt.contains(t))continue;
                    if(i>0 && Math.abs(t-moneyAt.get(i-1))<=1 || i+1<result.size() && Math.abs(t-moneyAt.get(i+1))<=1)continue;
                    if(k>=0){k=-1;break;}
                    k=j;
                }
            }
            if(k>=0 && (i==0||moneyAt.get(i-1)!=m) && (i+1==result.size()||moneyAt.get(i+1)!=m))
                result.get(i)[2]=dates.get(k);
        }
        return result;
    }
}
