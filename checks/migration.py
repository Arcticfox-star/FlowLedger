import sqlite3,re,subprocess,pathlib
p='app/src/main/java/dev/flowledger/Ledger.kt'
old='"CREATE TABLE bills(id INTEGER PRIMARY KEY, stamp INTEGER, source INTEGER, cents INTEGER, state INTEGER, similar INTEGER, demo INTEGER, token TEXT UNIQUE)"'
new=pathlib.Path(p).read_text(encoding='utf8')
db=sqlite3.connect(':memory:')
db.execute(re.search('"([C]REATE TABLE.*?)"',old)[1])
db.execute("insert into bills values(1,0,0,500,1,0,0,'a')")
for sql in re.findall('"([A]LTER TABLE.*?)"',new):db.execute(sql)
assert db.execute('select cents,category,note from bills').fetchone()==(500,'未分类','')
for demo,c in [(1,3000),(0,-20000),(0,1000)]:db.execute(re.search('"([I]NSERT INTO bills.*?note,account.*?)"',new)[1],(1,c,demo,'其他','test','现金'))
assert db.execute('select sum(cents) from bills where demo=0').fetchone()[0]==-18500
print('SQLite migration and isolation OK')

assert db.execute('select account from bills where id=1').fetchone()[0]=='未分配'
def balance(name):
    return 100000-db.execute('select coalesce(sum(cents),0) from bills where state=1 and demo=0 and account=?',(name,)).fetchone()[0]
assert balance('现金')==119000
db.execute("insert into bills(stamp,source,cents,state,similar,demo,account) values(2,0,1600,0,0,0,'现金')")
assert balance('现金')==119000
db.execute("update bills set state=1 where id=5")
assert balance('现金')==117400
edit=re.search('"([U]PDATE bills SET cents.*?)"',new)[1]
db.execute(edit,(2500,'餐饮','午饭','银行卡',2,5,0))
assert balance('现金')==119000 and balance('银行卡')==97500
db.execute("delete from bills where id=5")
assert balance('银行卡')==100000
print('Pending, confirmation, reassignment, deletion OK')

# Exercise the production transfer and refund SQL after a v1-to-v4 upgrade.
transfer=re.search('"([I]NSERT INTO bills[^"]*account,target[)] VALUES[^"]*)"',new)[1]
refund=re.search('"([U]PDATE bills SET refund[^"]*)"',new)[1]
def report():
    rows=db.execute("SELECT cents,account,target,refund FROM bills WHERE demo=0 AND state=1").fetchall()
    assets={}
    spend=0
    for n,src,dst,r in rows:
        assets[src]=assets.get(src,0)+r-n
        if dst: assets[dst]=assets.get(dst,0)+n
        else: spend+=max(0,n-r)
    return spend,sum(assets.values()),assets
before=report()
db.execute(transfer,(10,2000,0,'信用卡还款','银行卡','信用卡'))
assert report()[:2]==before[:2]
assert report()[2]['银行卡']==-2000 and report()[2]['信用卡']==2000
for r in [300,500,0]:
    db.execute(refund,(r,1))
    assert report()[:2]==(before[0]-r,before[1]+r)
print("Transfer, repayment, partial/full refund and cancellation OK")
# Import identity, backup restore columns, rollback and reverse notification order.
for sql in re.findall('"([C]REATE (?:UNIQUE )?INDEX.*?)"',new): db.execute(sql)
tools=pathlib.Path('app/src/main/java/dev/flowledger/Tools.kt').read_text(encoding='utf8')
restore=re.search('"([I]NSERT INTO bills.*?)"',tools)[1]
ref="id:"+"1"*64
values=(10000,0,2200,1,0,0,"餐饮","模拟","现金","",0,ref)
db.execute(restore,values)
db.execute(restore,values[:5]+(1,)+values[6:])
db.commit()
try:
    with db:
        db.execute(restore,values[:-1]+("id:"+"2"*64,))
        db.execute(restore,values)
    raise AssertionError("duplicate allowed")
except sqlite3.IntegrityError:pass
assert db.execute("select count(*) from bills where ref like 'id:%'").fetchone()[0]==2
learning=pathlib.Path(p).with_name("Learning.kt").read_text(encoding="utf8")
db.execute("CREATE TABLE batches(id INTEGER PRIMARY KEY,undone INTEGER)")
for stmt in re.findall('"([C]REATE .*?)"',learning):db.execute(stmt)
near=re.search('"([S]ELECT b.stamp.*?)"',new)[1]
assert db.execute(near,(0,2200,10000,1210000)).fetchone()
assert not db.execute(near,(0,2200,10001,1210001)).fetchone()
assert not db.execute(near,(0,2201,-590000,610000)).fetchone()
print("Restored key, unique index, rollback, reverse match OK")
tag=re.search('"([I]NSERT OR REPLACE INTO merchant_tags.*?)"',learning)[1]
read=re.search('"([S]ELECT t.bill.*?)"',learning)[1]
def choices(demo):
    return [r[2] for r in db.execute(read,(demo,)) if r[2]]
for i in range(100,104):
    db.execute("INSERT INTO bills(id,demo,state,cents,category) VALUES(?,?,?,?,?)",(i,int(i==103),int(i!=102),1500,'购物'))
    db.execute(tag,(i,'演练超市','购物' if i!=101 else ''))
assert choices(0)==['购物'] and choices(1)==['购物']
db.execute("UPDATE bills SET state=1 WHERE id=102")
assert choices(0)==['购物','购物']
db.execute(tag,(102,'演练超市','购物'))
assert len(choices(0))==2
db.execute("UPDATE bills SET refund=cents WHERE id=102")
assert len(choices(0))==1
db.execute("DELETE FROM bills WHERE id=100")
assert choices(0)==[] and choices(1)==['购物']
assert not db.execute("select * from merchant_tags where bill=100").fetchall()
print("Merchant samples, explicit choices, pending, refund, isolation and deletion OK")
