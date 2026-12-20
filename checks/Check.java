package dev.flowledger;
public class Check {
 public static void main(String[] args){
  String[] texts={"微信支付 支付成功 ¥16.00","支付宝 付款成功 28.50元","银行 消费人民币36.00元","已付款￥1,230.03","验证码 支付成功 32元","付款成功32元 余额50元","退款 支付成功 12元","支付失败 27元","已支付12.345元","收款成功12元","已付款0元","成功扣款人民币55.10元","消费成功￥12.50","支付请求 支付成功16元","待扣款 支付成功16元","已付款20元 可用额度300元"};
  long[] expected={1600,2850,3600,123003,0,0,0,0,0,0,0,5510,1250,0,0,0};
  for(int i=0;i<texts.length;i++)if(Payment.cents(texts[i])!=expected[i])throw new AssertionError(texts[i]);
  if(Payment.state(0,false,true)!=-1||Payment.state(1,false,true)!=0||Payment.state(2,false,true)!=1||Payment.state(2,true,true)!=0||Payment.state(2,false,false)!=0)throw new AssertionError();
  if(Payment.cents("支付成功 ¥16.00,收款方：演示商店")!=1600 ||
     Payment.cents("已支付-16.00元")!=0 || Payment.cents("收款成功16元")!=0 ||
     Payment.cents("已付款￥1,230.03,商户：测试")!=123003)throw new AssertionError();
  System.out.println("25 checks passed");
 }
}