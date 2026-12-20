package dev.flowledger;

import java.io.*;
import java.math.*;
import java.nio.*;
import java.nio.charset.*;
import java.security.MessageDigest;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.*;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

public final class Statement {
    public static final class Entry {
        public long time,cents;
        public String key,note,account,hint,merchant;
        public int line;
    }
    public int source=-1, duplicates;
    public final List<Entry> entries=new ArrayList<>();
    public final List<String> skipped=new ArrayList<>();
    private final Map<String,Integer> columns=new HashMap<>();
    private final Map<String,Entry> seen=new HashMap<>();
    private final Set<String> conflicts=new HashSet<>();
    private int line;
    static void check(boolean ok,String why){
        if(!ok)throw new IllegalArgumentException(why);
    }
    static byte[] read(InputStream in,int max)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] b=new byte[8192]; int n;
        while((n=in.read(b))!=-1){
            check(out.size()+n<=max,"文件过大，请缩短导出时间范围");
            out.write(b,0,n);
        }
        return out.toByteArray();
    }
    public static Statement parse(InputStream in)throws Exception{
        Statement s=new Statement();
        byte[] b=read(in,12*1024*1024);
        check(b.length>3,"文件为空");
        if(b[0]=='P'&&b[1]=='K')s.xlsx(b);
        else{
            String text;
            try{text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString();}
            catch(CharacterCodingException ex){text=Charset.forName("GB18030").newDecoder().decode(ByteBuffer.wrap(b)).toString();}
            s.csv(text.replace("\ufeff",""));
        }
        check(s.source>=0,"未找到微信或支付宝明细表头，请用原始 XLSX / CSV 文件");
        s.entries.removeIf(e->s.conflicts.contains(e.key));
        return s;
    }
    private void csv(String data){
        List<String> fields=new ArrayList<>();StringBuilder cell=new StringBuilder();
        boolean quote=false;
        for(int i=0;i<=data.length();i++){
            char ch=i<data.length()?data.charAt(i):'\n';
            if(ch=='"' && (quote||cell.length()==0)){
                if(quote&&i+1<data.length()&&data.charAt(i+1)=='"'){cell.append('"');i++;}
                else quote=!quote;
            }else if(!quote&&(ch==','||ch=='\n'||ch=='\r')){
                fields.add(cell.toString());cell.setLength(0);
                check(fields.size()<256,"列数异常");
                if(ch!=','){
                    row(fields);fields.clear();
                    if(ch=='\r'&&i+1<data.length()&&data.charAt(i+1)=='\n')i++;
                }
            }else cell.append(ch);
            check(cell.length()<65536,"字段过长或文件格式错误");
        }
        check(!quote,"CSV 引号未闭合");
    }
    private void xlsx(byte[] data)throws Exception{
        byte[] sheet=null,strings=null;int left=32*1024*1024,count=0;
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(data))){
            ZipEntry e;
            while((e=zip.getNextEntry())!=null){
                check(++count<250,"文件结构过大");
                byte[] part=read(zip,left);left-=part.length;
                if(e.getName().equals("xl/worksheets/sheet1.xml"))sheet=part;
                if(e.getName().equals("xl/sharedStrings.xml"))strings=part;
            }
        }
        check(sheet!=null,"请先解压账单压缩包，选择其中的 XLSX 或 CSV");
        List<String> shared=new ArrayList<>();
        if(strings!=null)xml(strings,shared,true);
        xml(sheet,shared,false);
    }
    private void xml(byte[] bytes,List<String> shared,boolean pool)throws Exception{
        String raw=new String(bytes,StandardCharsets.UTF_8);
        check(raw.indexOf('\0')<0&&!raw.contains("<!DOCTYPE")&&!raw.contains("<!ENTITY"),"不支持该 XML 格式");
        SAXParserFactory f=SAXParserFactory.newInstance();f.setNamespaceAware(true);
        InputSource input=new InputSource(new StringReader(raw));
        f.newSAXParser().parse(input,new DefaultHandler(){
            final List<String> cells=new ArrayList<>();
            StringBuilder value=new StringBuilder();
            String type="";
            int col;boolean collect;
            public InputSource resolveEntity(String a,String b)throws SAXException{throw new SAXException();}
            public void startElement(String uri,String n,String q,Attributes a){
                if(n.equals("row"))cells.clear();
                if(n.equals("si")||n.equals("c"))value.setLength(0);
                if(n.equals("c")){
                    type=a.getValue("t");String r=a.getValue("r");col=0;
                    if(r!=null)for(char ch:r.toCharArray()){
                        if(ch<'A'||ch>'Z')break;
                        col=col*26+ch-64;check(col<=256,"列数异常");
                    }
                    if(col==0)col=cells.size()+1;
                }
                if(n.equals("v")||n.equals("t"))collect=true;
            }
            public void characters(char[] c,int i,int len){if(collect)value.append(c,i,len);}
            public void endElement(String uri,String n,String q){
                if(n.equals("t")||n.equals("v"))collect=false;
                if(pool&&n.equals("si")){check(shared.size()<250000,"共享文本过多");shared.add(value.toString());}
                if(!pool&&n.equals("c")){
                    while(cells.size()<col)cells.add("");
                    String v=value.toString();
                    cells.set(col-1,"s".equals(type)&&!v.isEmpty()?shared.get(Integer.parseInt(v)):v);
                }
                if(!pool&&n.equals("row"))row(cells);
            }
        });
    }
    private String get(List<String> r,String... labels){
        for(String k:labels){
            Integer i=columns.get(k);
            if(i!=null&&i<r.size()&&!r.get(i).trim().isEmpty())return r.get(i).trim();
        }
        return "";
    }
    static long stamp(String t){
        LocalDateTime dt;
        if(t.matches("[0-9]{5}([.][0-9]+)?"))
            dt=LocalDate.of(1899,12,30).atStartOfDay().plusSeconds(Math.round(Double.parseDouble(t)*86400));
        else dt=LocalDateTime.parse(t.replace('/','-').replace('T',' ').replaceAll("\\s+"," "),
            DateTimeFormatter.ofPattern("uuuu-M-d H:mm[:ss]",Locale.ROOT).withResolverStyle(ResolverStyle.STRICT));
        check(dt.getYear()>=2000&&dt.getYear()<=2100,"日期超出范围");
        return dt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }
    static String hash(String v){
        try{return String.format(Locale.ROOT,"%064x",new BigInteger(1,MessageDigest.getInstance("SHA-256").digest(v.getBytes(StandardCharsets.UTF_8))));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    private void row(List<String> r){
        check(++line<=30000,"超过 3 万行，请分批导入");
        if(source<0){
            columns.clear();
            for(int i=0;i<r.size();i++)columns.put(r.get(i).replaceAll("\\s","").replace("（","(").replace("）",")"),i);
            if(columns.containsKey("收/支")&&(columns.containsKey("金额")||columns.containsKey("金额(元)"))){
                if(columns.containsKey("当前状态"))source=0;
                else if(columns.containsKey("交易状态"))source=1;
            }
            return;
        }
        if(r.size()<3)return;
        String time=get(r,"交易时间","付款时间","交易创建时间"),dir=get(r,"收/支"),state=get(r,"当前状态","交易状态");
        String kind=get(r,"交易类型","交易分类","类型"),merchant=get(r,"交易对方"),goods=get(r,"商品说明","商品","商品名称");
        if(time.isEmpty()&&dir.isEmpty()&&state.isEmpty())return;
        try{
            check(dir.equals("收入")||dir.equals("支出"),"不计收支或汇总");
            check(!(kind+state).matches(".*(退款|退回|已退|转账|提现|充值|还款|理财|信用借还|中性交易).*"),"退款或资金变动，请核对");
            String refund=get(r,"成功退款(元)","退款金额");
            check(refund.isEmpty()||refund.matches("[￥¥]?0+([.]0+)?"),"含退款金额");
            check(state.matches("支付成功|交易成功|已收钱|收款成功|已支付|交易完成|已存入零钱|付款成功|已到账|已收款"),"未完成或未知状态");
            Entry e=new Entry(); e.line=line; e.merchant=merchant;
            try{e.time=stamp(time);}catch(Exception ex){throw new IllegalArgumentException("日期格式异常");}
            String amount=get(r,"金额(元)","金额").replaceAll("[￥¥\\s]","");
            check(amount.matches("([0-9]{1,8}|[0-9]{1,3}(,[0-9]{3}){1,2})([.][0-9]{1,2}0*)?"),"金额格式异常");
            e.cents=new BigDecimal(amount.replace(",","")).movePointRight(2).longValueExact();
            check(e.cents>0&&e.cents<=9999999999L,"金额超限");
            if(dir.equals("收入"))e.cents=-e.cents;
            String id=get(r,"交易单号","交易订单号","交易号").replaceFirst("^['\u0060]","").trim();
            boolean reliable=id.matches("[a-zA-Z0-9_-]{6,96}")&&!id.matches("0+");
            e.key=(reliable?"id:":"fp:")+hash(source+"|"+(reliable?id:time+"|"+e.cents+"|"+merchant+"|"+goods));
            if(reliable){
                Entry first=seen.putIfAbsent(e.key,e);
                if(first!=null){
                    if(first.cents!=e.cents || conflicts.contains(e.key)){
                        if(conflicts.add(e.key))skipped.add("第 "+first.line+" 行 · 同单号金额冲突，已排除");
                        skipped.add("第 "+line+" 行 · 同单号金额冲突，请核对原文件");
                    }else duplicates++;
                    return;
                }
            }
            e.note=(merchant+" "+goods).trim().replaceAll("\\s+"," ");
            if(e.note.length()>60)e.note=e.note.substring(0,60);
            e.hint=kind;
            String method=get(r,"支付方式","收/付款方式");
            e.account=method.equals("零钱")&&source==0?"微信零钱":(method.equals("余额")||method.equals("支付宝余额"))&&source==1?"支付宝余额":"未分配";
            entries.add(e);
        }catch(IllegalArgumentException bad){skipped.add("第 "+line+" 行 · "+bad.getMessage());}
    }
}
