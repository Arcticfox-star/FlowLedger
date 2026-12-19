from pathlib import Path
import csv,zipfile,datetime,io
from xml.sax.saxutils import escape
out=Path('../Import-demo')
out.mkdir(exist_ok=True)
w=[['微信支付账单明细（模拟数据）'],['交易时间','交易类型','交易对方','商品','收/支','金额(元)','支付方式','当前状态','交易单号','商户单号','备注'],
['2026-01-05 12:00:00','商户消费','演示咖啡店','拿铁, 热','支出','¥16.00','零钱','支付成功','42000000123456789012345678901001','',''],
['2026-01-05 12:01:00','商户消费','演示咖啡店','茶','支出','16.00','零钱','支付成功','42000000123456789012345678901002','',''],
['2026-01-06 12:00:00','商户消费','测试','退款单','支出','19.00','零钱','已全额退款','42000000123456789012345678901003','','']]
w.append(w[2])
a=[['支付宝账单（模拟数据）'],['交易时间','交易分类','交易对方','对方账号','商品说明','收/支','金额','收/付款方式','交易状态','交易订单号','商家订单号','备注'],
['2026/1/6 09:18','交通出行','演示地铁','','车票','支出','3.50','余额','交易成功','2026010609019876543210001\t','',''],
['2026-01-06 10:00:00','其他','测试商户','','测试收入','收入','1,234.56','余额','交易成功','2026010609019876543210002','',''],
['2026-01-06 10:10:00','转账红包','演示','','转账','支出','10.00','余额','交易成功','2026010609019876543210003','','']]
for rows,file,encoding in [(a,'alipay.csv','gbk'),(w,'wechat.csv','utf-8-sig')]:
 with (out/file).open('w',encoding=encoding,newline='') as f:csv.writer(f).writerows(rows)
ns='http://schemas.openxmlformats.org/spreadsheetml/2006/main'
ss=[]
sheet=''
for i,row in enumerate(w,1):
 sheet+=f'<row r="{i}">'
 for j,val in enumerate(row):
  if not val:continue
  k=chr(65+j)+str(i)
  if j==0 and i>=3:
   days=(datetime.datetime.fromisoformat(val)-datetime.datetime(1899,12,30)).total_seconds()/86400
   sheet+=f'<c r="{k}"><v>{days}</v></c>'
  elif j==3:sheet+=f'<c r="{k}" t="inlineStr"><is><t>{escape(val)}</t></is></c>'
  else:
   sheet+=f'<c r="{k}" t="s"><v>{len(ss)}</v></c>'
   ss.append(val)
 sheet+='</row>'
rel='http://schemas.openxmlformats.org/officeDocument/2006/relationships'
def rels(items):
 return '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'+''.join(f'<Relationship Id="rId{i}" Type="{rel}/{tag}" Target="{target}"/>' for i,(tag,target) in enumerate(items,1))+'</Relationships>'
with zipfile.ZipFile(out/'wechat.xlsx','w',zipfile.ZIP_DEFLATED) as z:
 z.writestr('[Content_Types].xml','<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'+''.join(f'<Override PartName="/xl/{name}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.{t}+xml"/>' for name,t in [('workbook','sheet.main'),('worksheets/sheet1','worksheet'),('sharedStrings','sharedStrings')])+'</Types>')
 z.writestr('_rels/.rels',rels([('officeDocument','xl/workbook.xml')]))
 z.writestr('xl/_rels/workbook.xml.rels',rels([('worksheet','worksheets/sheet1.xml'),('sharedStrings','sharedStrings.xml')]))
 z.writestr('xl/workbook.xml',f'<workbook xmlns="{ns}" xmlns:r="{rel}"><sheets><sheet name="Demo" sheetId="1" r:id="rId1"/></sheets></workbook>')
 z.writestr('xl/worksheets/sheet1.xml',f'<worksheet xmlns="{ns}"><sheetData>{sheet}</sheetData></worksheet>')
 z.writestr('xl/sharedStrings.xml',f'<sst xmlns="{ns}">'+''.join('<si><t>'+escape(s)+'</t></si>' for s in ss)+'</sst>')
