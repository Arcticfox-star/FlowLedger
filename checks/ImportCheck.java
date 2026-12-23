package dev.flowledger;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

public class ImportCheck {
    static Statement load(String file)throws Exception{
        try(InputStream in=new FileInputStream("../Import-demo/"+file)){return Statement.parse(in);}
    }
    static Bill old(long t,long cents,int source,int state,String ref){
        return new Bill(7,t,source,cents,state,false,"餐饮","旧备注","现金","",0,ref);
    }
    static Preview check(Statement s,Bill... bills){
        return new Preview(s,Arrays.asList(bills),Collections.emptyMap());
    }
    public static void main(String[] args)throws Exception{
        ReceiptCheck.main(args);
        Statement w=load("wechat.xlsx"),csv=load("wechat.csv"),a=load("alipay.csv");
        assert w.source==0 && a.source==1 && csv.source==0;
        assert w.entries.size()==2 && w.duplicates==1 && w.skipped.size()==1;
        assert a.entries.size()==2 && a.skipped.size()==1;
        assert a.entries.get(0).cents==350 && a.entries.get(1).cents==-123456;
        Statement.Entry one=w.entries.get(0),two=w.entries.get(1);
        assert one.cents==1600 && one.time==csv.entries.get(0).time;
        assert one.key.equals(csv.entries.get(0).key) && !one.key.equals(two.key);
        assert one.note.equals(csv.entries.get(0).note) && one.note.contains(",");
        long t=one.time;
        Merchants m=Merchants.INSTANCE;
        assert m.extract("支付成功 ¥16.00，商户：演示咖啡店，订单号123").equals("演示咖啡店");
        assert m.extract("向演示咖啡店付款成功16元").equals("演示咖啡店");
        assert m.extract("支付成功，商家：13812345678").isEmpty();
        assert m.extract("支付成功，商家：微信支付").isEmpty();
        assert m.same(m.clean("Ａ店 "),m.clean("a 店"));
        assert !m.learn(List.of("购物")).getActive();
        assert !m.learn(List.of("其他","购物","购物","购物")).getActive();
        Habit h=m.learn(List.of("购物","购物","餐饮"));
        assert h.getActive();
        var habits=Map.of("演示咖啡店",h);
        assert m.suggest("演示咖啡店","",Map.of("咖啡","居家"),habits).getCategory().equals("居家");
        assert m.suggest("演示咖啡店","",Map.of(),habits).getCategory().equals("购物");
        assert m.near(600000,false,true,false) && !m.near(600001,true,true,true);
        assert m.near(-300000,false,false,true) && !m.near(300001,false,false,true);
        assert m.near(120000,false,false,false) && !m.near(120001,false,false,false);
        var shopMap=new Shops(Map.of(7L,"演示咖啡店"),habits);
        var other=new Bill(8,t,1,1600,1,false,"餐饮","","现金","",0,"");
        var ranked=new Preview(w,List.of(other,old(t+90000,1600,0,1,"")),Map.of(),shopMap).getItems().get(0);
        assert ranked.getMatches().get(0).getId()==7 && ranked.getCategory().equals("购物");
        System.out.println("Merchant extraction, preference conflicts, rules and duplicate ranking OK");
        assert !check(w).getItems().get(0).getReview();
        assert check(w).getItems().get(0).getCategory().equals("餐饮");
        for(int src=0;src<=3;src++) for(int state=0;state<=1;state++){
            Candidate x=check(w,old(t+600000,1600,src,state,"")).getItems().get(0);
            assert x.getReview() && x.getMatches().size()==1;
        }
        assert !check(w,old(t+600001,1600,0,1,"")).getItems().get(0).getReview();
        assert !check(w,old(t,-1600,0,1,"")).getItems().get(0).getReview();
        assert !check(w,old(t,1500,0,1,"")).getItems().get(0).getReview();
        Preview partial=check(csv,old(t,1600,0,1,one.key));
        assert partial.getItems().size()==1 && !partial.getItems().get(0).getReview();
        assert check(csv,old(t,1600,0,1,one.key),old(t,1600,0,1,two.key)).getItems().isEmpty();
        String example="交易时间,收/支,当前状态,金额,商品\n2026-01-01 13:00,支出,支付成功,16.00,茶\n2026-01-01 13:00,支出,支付成功,16.00,茶\n";
        Statement noId=Statement.parse(new ByteArrayInputStream(example.getBytes(StandardCharsets.UTF_8)));
        assert noId.entries.size()==2 && check(noId).getItems().stream().allMatch(Candidate::getReview);
        String row="2026-01-05 12:00:00,支出,支付成功,16.00,演示咖啡,";
        String hdr="交易时间,收/支,当前状态,金额,交易对方,交易单号\n";
        Statement missing=Statement.parse(new ByteArrayInputStream((hdr+row+"\n"+row.replace("12:00:00","12:00:01")).getBytes(StandardCharsets.UTF_8)));
        assert check(missing).getItems().size()==2 && check(missing).getItems().stream().allMatch(Candidate::getReview);
        Statement conflict=Statement.parse(new ByteArrayInputStream((hdr+row+"wx123456\n"+row.replace("16.00","25.00")+"wx123456").getBytes(StandardCharsets.UTF_8)));
        assert conflict.entries.isEmpty() && conflict.skipped.size()==2;
        assert m.suggest("ＡＢ店","",Map.of("A B店","交通"),Map.of("ab店",h)).getCategory().equals("交通");
        Bill[] many=new Bill[7];
        for(int j=0;j<7;j++)many[j]=old(t+j*1000,1600,0,1,j==6?"":"fp:"+j);
        assert check(w,many).getItems().get(0).getMatches().get(0).getRef().isEmpty();
        try{Statement.parse(new ByteArrayInputStream("invalid".getBytes()));throw new AssertionError();}catch(IllegalArgumentException expected){}
        System.out.println("XLSX / CSV / GBK, order IDs, repeated import, missing IDs, pending, bank and manual matching OK");
    }
}
