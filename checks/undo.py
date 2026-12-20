"""Run actual production journal SQL against a real SQLite database."""
import pathlib, re, sqlite3
root = pathlib.Path('app/src/main/java/dev/flowledger')
source = (root/'History.kt').read_text(encoding='utf-8-sig')
ledger = (root/'Ledger.kt').read_text(encoding='utf-8-sig')
imp = (root/'Import.kt').read_text(encoding='utf-8-sig')
def sql(name):
    return re.search('const val '+name+'="(.*?)"',source)[1]
def open_db():
    db=sqlite3.connect(':memory:')
    for s in re.findall('"([C]REATE .*?)"',ledger):db.execute(s)
    for s in re.findall('"""(.*?)"""',source,re.S):db.execute(s)
    for s in re.findall('"([C]REATE .*?)"',(root/'Learning.kt').read_text(encoding='utf8')):db.execute(s)
    return db
def original(db,i,state=1,demo=0):
    db.execute("INSERT INTO bills(id,stamp,source,cents,state,similar,demo,token,category,note,account,refund) VALUES(?,77,2,1600,?,1,?,?, '餐饮','保留原始备注','现金',100)",(i,state,demo,'auto'+str(i)))
def batch(db,key=1,demo=0,count=1,linked=(1,2)):
    db.execute('INSERT INTO batches VALUES(?,?,111,0,?,?,0)',(key,demo,count,len(linked)))
    for i in linked:
        assert db.execute(sql('capture'),(key,i)).rowcount==1
        db.execute("UPDATE bills SET state=1,source=0,note='商家',account='银行卡',category='购物',ref=? WHERE id=?",('id:merge'+str(i),i))
        db.execute(re.search('"(UPDATE changes SET dirty=0.*?)"',imp)[1],(key,i))
    for i in range(count):
        j=db.execute("INSERT INTO bills(demo,source,cents,state,ref) VALUES(?,0,500,1,?)",(demo,'id:'+str(key)+'/'+str(i))).lastrowid
        db.execute(sql('inserted'),(key,j))
    db.commit()
def allrows(db):
    return db.execute("SELECT * FROM bills ORDER BY id").fetchall()
def init():
    db=open_db()
    original(db,1,0)
    original(db,2)
    original(db,3)
    original(db,4,1,1)
    db.execute("INSERT INTO bills(id,demo,ref,source,state) VALUES(5,0,'id:legacy',0,1)")
    return db

db=init()
before=allrows(db)
batch(db,count=3000)
batch(db,2,1,1,(4,))
batch(db,3,0,1,())
extra=allrows(db)[-2:]
assert db.execute(sql('undo'),(1,1)).rowcount==0
assert db.execute(sql('undo'),(1,0)).rowcount==1
assert allrows(db)[:3]==before[:3] and allrows(db)[-2:]==extra
assert db.execute(sql('undo'),(1,0)).rowcount==0
db.execute(sql('undo'),(2,1))
db.execute(sql('undo'),(3,0))
assert allrows(db)==before
batch(db,4)
db.execute(sql('undo'),(4,0))
assert allrows(db)==before
print("3000 new + pending/confirmed auto merges, unrelated batches, demo isolation, legacy, reimport, repeat undo OK")
for action in ["UPDATE bills SET refund=300 WHERE id=1","UPDATE bills SET note='edited' WHERE id=6","DELETE FROM bills WHERE id=2","DELETE FROM changes WHERE bill=1","UPDATE bills SET state=-1 WHERE id=1","UPDATE bills SET token='authentic' WHERE id=6"]:
    db=init()
    batch(db)
    db.execute(action)
    if action.startswith("DELETE FROM bills"):original(db,2,0)
    before=allrows(db)
    try:db.execute(sql('undo'),(1,0))
    except sqlite3.IntegrityError:pass
    else:raise AssertionError(action)
    assert allrows(db)==before and db.execute("select undone from batches").fetchone()==(0,)
db=init()
batch(db)
db.execute("CREATE TRIGGER failrestore BEFORE UPDATE ON bills WHEN NEW.id=2 BEGIN SELECT RAISE(ABORT,'fail'); END")
before=allrows(db)
try:db.execute(sql('undo'),(1,0))
except sqlite3.IntegrityError:pass
else:raise AssertionError()
assert allrows(db)==before and db.execute('SELECT sum(dirty) FROM changes').fetchone()==(0,)
print("Edit, refund, ID reuse, missing journal, state change, unexpected token, mid-undo failure: all rollback checks passed")

db=init()
db.execute("INSERT INTO merchant_tags(bill,shop,chosen) VALUES(2,'original','')")
batch(db)
db.execute("INSERT INTO merchant_tags(bill,shop,chosen) VALUES(1,'linked',''),(6,'new','')")
db.execute("INSERT INTO linked_shops VALUES(1,1)")
assert db.execute(sql('undo'),(1,0)).rowcount==1
assert db.execute('SELECT bill,shop FROM merchant_tags').fetchall()==[(2,'original')]
assert not db.execute('SELECT * FROM linked_shops').fetchall()
print("Undo preserves original merchant and removes only batch-owned tags OK")

# 1.0 recycle bin and unchanged edit queries
db=init()
batch(db)
def production(prefix):
    return next(s for s in re.findall('"([^"]*)"',ledger) if s.startswith(prefix))
trash=production("UPDATE bills SET state=-2")
recover=production("UPDATE bills SET state=1 WHERE id=")
row=db.execute("SELECT id,demo,cents,category,note,account,stamp FROM bills WHERE id=2").fetchone()
assert db.execute(production("SELECT b.id FROM bills b LEFT"),row+("",)).fetchone()==(2,)
assert db.execute(sql('undo'),(1,0)).rowcount==1
before=allrows(db)
db.execute(trash,(2,))
assert db.execute(recover,(2,1)).rowcount==0
assert db.execute("SELECT state FROM bills WHERE id=2").fetchone()==(-2,)
assert db.execute(recover,(2,0)).rowcount==1 and allrows(db)==before
print("Unchanged edit guard, recycle and account isolation OK")
