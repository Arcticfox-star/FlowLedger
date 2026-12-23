package dev.flowledger;

import java.util.*;

public class ReceiptCheck {
    public static void main(String[] args){
        var one=Receipt.scan(List.of("微信支付","拾光咖啡","-￥16.00","支付时间 2020年3月8日 14:30:04","订单号 2234455555566"));
        assert one.size()==1;
        assert Arrays.equals(one.get(0),new String[]{"拾光咖啡","16.00","2020-03-08 14:30:04","支出"}): Arrays.toString(one.get(0));
        assert Receipt.timestamp("2025-02-29 14:09")==0;
        assert Receipt.timestamp("2024-02-29 14:09")>0;
        assert Receipt.timestamp("2024-02-29 25:09")==0;
        var many=Receipt.scan(List.of("本月支出 ¥200.00","茶馆 -9.90","小张 +1,230.20","2020-03-08 10:11"));
        assert many.size()==2 && many.get(0)[2].isEmpty();
        assert many.get(1)[1].equals("1230.20") && many.get(1)[3].equals("收入");
        assert Receipt.scan(List.of("余额 ¥16.00","订单号 886688","已退款 23.00元","转账 -15.00","优惠 -5.00","合计 99.00","12:12","¥0.00")).isEmpty();
        assert Receipt.scan(List.of("收款方：奶茶店","¥19.80")).get(0)[3].isEmpty();
        var r=new Draft("咖啡","16.00","2020-03-08 14:30:04","支出");
        var file=ScreenshotImportKt.screenshotStatement(0,List.of(r));
        var e=file.entries.get(0);
        assert e.cents==1600 && e.key.startsWith("fp:");
        assert !ImportCheck.check(file).getItems().get(0).getReview();
        for(String ref:List.of("","id:prior",e.key)){
            var old=ImportCheck.old(e.time+599000,1600,0,1,ref);
            var item=ImportCheck.check(file,old).getItems().get(0);
            assert item.getReview() && item.getMatches().size()==1;
        }
        var same=ScreenshotImportKt.screenshotStatement(1,List.of(r,r));
        assert ImportCheck.check(same).getItems().stream().allMatch(Candidate::getReview);
        assert ScreenshotImportKt.screenshotStatement(1,List.of(new Draft("收入","3.50",r.getTime(),"收入"))).entries.get(0).cents==-350;
        System.out.println("Screenshot parsing, dates, amounts, batch and existing matches OK");
    }
}
