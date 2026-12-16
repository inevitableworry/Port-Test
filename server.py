"""Port Test internal monitoring service. Deploy behind an authorized private network."""
import os, re, json, time, secrets, hashlib, hmac, sqlite3, threading
from pathlib import Path
from flask import Flask, request, jsonify, send_from_directory, make_response

ROOT = Path(__file__).resolve().parent
DB = os.environ.get("PORT_TEST_DB", str(ROOT / "port-test.sqlite3"))
PASSWORD = os.environ.get("PORT_TEST_ADMIN_PASSWORD", "")
ORIGIN = os.environ.get("PORT_TEST_ORIGIN", "").rstrip("/")
if len(PASSWORD) < 16 or not ORIGIN.startswith(("https://", "http://localhost:", "http://127.0.0.1:")):
    raise RuntimeError("Set PORT_TEST_ADMIN_PASSWORD (16+ characters) and PORT_TEST_ORIGIN (HTTPS; localhost HTTP for development).")
SECURE = ORIGIN.startswith("https://")
app = Flask(__name__, static_folder=None)
app.config["MAX_CONTENT_LENGTH"] = 16 * 1024 * 1024
lock = threading.Lock()
attempts = {}
def db():
    c = sqlite3.connect(DB, timeout=15)
    c.row_factory = sqlite3.Row
    return c
with db() as c:
    c.execute("PRAGMA journal_mode=WAL")
    c.execute("CREATE TABLE IF NOT EXISTS workers (id TEXT PRIMARY KEY, token TEXT UNIQUE NOT NULL, updated REAL NOT NULL, payload TEXT NOT NULL)")
    c.execute("CREATE TABLE IF NOT EXISTS admins (token TEXT PRIMARY KEY, expires REAL NOT NULL)")
def digest(s):
    return hashlib.sha256(s.encode()).hexdigest()
def error(msg, code):
    return jsonify(error=msg), code
@app.before_request
def guard():
    if request.path.startswith("/api/") and request.method in ("POST","PUT","DELETE"):
        if request.headers.get("Origin") != ORIGIN:
            return error("Invalid origin", 403)
        if request.mimetype != "application/json":
            return error("JSON required", 415)
@app.after_request
def headers(response):
    if request.path.startswith("/api/"):
        response.headers["Cache-Control"] = "no-store"
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["Referrer-Policy"] = "no-referrer"
    response.headers["X-Frame-Options"] = "DENY"
    return response
def cookie(response, name, token, age):
    response.set_cookie(name, token, max_age=age, httponly=True, secure=SECURE, samesite="Strict", path="/")
def admin_ok():
    token = request.cookies.get("pt_admin", "")
    if not token or len(token) > 128:
        return False
    with db() as c:
        row = c.execute("SELECT expires FROM admins WHERE token=?", (digest(token),)).fetchone()
    return row is not None and row["expires"] > time.time()
@app.get("/")
def index():
    return send_from_directory(ROOT, "index.html")
@app.get("/<path:name>")
def assets(name):
    if name not in {"index.html","manifest.webmanifest","icon.svg","icon-maskable.svg","sw.js"}:
        return error("Not found",404)
    return send_from_directory(ROOT, name)
@app.get("/api/config")
def config():
    return jsonify(central=True, version=1, admin=admin_ok())
def text(v, limit=160):
    return isinstance(v,str) and len(v)<=limit
def validate(p):
    if not isinstance(p,dict) or not text(p.get("name"),80) or p.get("role") not in ("solo","host","viewer"):
        return False
    if not text(p.get("partner",""),80) or not isinstance(p.get("paired"),bool): return False
    racks=p.get("racks")
    if not isinstance(racks,list) or not 1<=len(racks)<=50: return False
    seen=set()
    for r in racks:
        if not isinstance(r,dict) or not text(r.get("id"),66) or not re.fullmatch(r"r-[a-z0-9-]{1,64}",r["id"]) or r["id"] in seen: return False
        seen.add(r["id"])
        if not all(text(r.get(k,"")) for k in ("title","rearTitle","building","room")): return False
        if r.get("building") or r.get("room"):
            if not re.fullmatch(r"RPL\d{1,12}",r.get("building","")) or not re.fullmatch(r"MDF\d{1,12}",r.get("room","")): return False
        for key,n in (("results",4992),("legacyResults",2496)):
            v=r.get(key)
            if not isinstance(v,list) or len(v)!=n or any(type(x)!=int or x not in (0,1,2) for x in v): return False
        for key,n in (("units",52),("rearUnits",52),("cassettes",208),("fibers",2496),("directionFibers",4992)):
            v=r.get(key)
            if not isinstance(v,dict) or len(v)>n or any(not re.fullmatch(r"0|[1-9][0-9]{0,4}",k) or int(k)>=n or not text(x) for k,x in v.items()): return False
        for key,n in (("portNotes",2496),("fiberNotes",4992)):
            v=r.get(key,{})
            if not isinstance(v,dict) or len(v)>n or any(not re.fullmatch(r"0|[1-9][0-9]{0,4}",k) or int(k)>=n or not text(x,500) for k,x in v.items()): return False
    if not isinstance(p.get("active"),str) or p["active"] not in seen: return False
    if p.get("highlight") is not None and (type(p["highlight"])!=int or not 0<=p["highlight"]<4992): return False
    g=p.get("guide")
    return isinstance(g,dict) and isinstance(g.get("on"),bool) and (g.get("index") is None or (type(g["index"])==int and 0<=g["index"]<4992))
@app.post("/api/work")
def work():
    p=request.get_json(silent=True)
    if not validate(p): return error("Invalid work snapshot",400)
    token=request.cookies.get("pt_worker","")
    token_hash=digest(token) if token and len(token)<=128 else ""
    payload=json.dumps(p,separators=(",",":"),ensure_ascii=False)
    with db() as c:
        row=c.execute("SELECT id FROM workers WHERE token=?", (token_hash,)).fetchone()
        if row:
            c.execute("UPDATE workers SET updated=?,payload=? WHERE id=?", (time.time(),payload,row["id"]))
            return jsonify(ok=True,id=row["id"])
        if c.execute("SELECT count(*) FROM workers").fetchone()[0]>=1000:
            return error("Worker limit reached",503)
        token=secrets.token_urlsafe(32)
        ident=secrets.token_hex(12)
        c.execute("INSERT INTO workers VALUES(?,?,?,?)",(ident,digest(token),time.time(),payload))
    res=make_response(jsonify(ok=True,id=ident))
    cookie(res,"pt_worker",token,365*86400)
    return res
@app.post("/api/admin/login")
def login():
    ip=request.remote_addr or ""
    with lock:
        now=time.time()
        for k,v in list(attempts.items()):
            if now-v[0]>60: attempts.pop(k,None)
        key=ip
        start,n=attempts.get(key,(now,0))
        if n>=8: return error("Try again later",429)
        attempts[key]=(start,n+1)
    p=request.get_json(silent=True) or {}
    candidate=p.get("password") if isinstance(p,dict) else None
    if not isinstance(candidate,str) or len(candidate)>1024 or not hmac.compare_digest(candidate.encode(),PASSWORD.encode()):
        return error("Invalid admin password",401)
    token=secrets.token_urlsafe(32)
    with db() as c:
        c.execute("DELETE FROM admins WHERE expires<?",(time.time(),))
        c.execute("INSERT INTO admins VALUES(?,?)",(digest(token),time.time()+12*3600))
    res=make_response(jsonify(ok=True))
    cookie(res,"pt_admin",token,12*3600)
    return res
@app.post("/api/admin/logout")
def logout():
    token=request.cookies.get("pt_admin","")
    if token and len(token)<=128:
        with db() as c: c.execute("DELETE FROM admins WHERE token=?",(digest(token),))
    res=make_response(jsonify(ok=True))
    res.delete_cookie("pt_admin",path="/",secure=SECURE,httponly=True,samesite="Strict")
    return res
@app.get("/api/admin/users")
def users():
    if not admin_ok(): return error("Admin authorization required",401)
    with db() as c:
        rows=c.execute("SELECT id,updated,payload FROM workers ORDER BY updated DESC").fetchall()
    result=[]
    for row in rows:
        p=json.loads(row["payload"])
        racks=[]
        for r in p["racks"]:
            a=r["results"]; passed=a.count(1); failed=a.count(2)
            racks.append({"id":r["id"],"title":r["title"],"building":r.get("building",""),"room":r.get("room",""),"pass":passed,"fail":failed,"untested":len(a)-passed-failed})
        result.append({"id":row["id"],"updated":row["updated"],"online":time.time()-row["updated"]<30,"name":p["name"],"role":p["role"],"paired":p["paired"],"partner":p.get("partner",""),"active":p["active"],"racks":racks})
    return jsonify(users=result)
@app.get("/api/admin/users/<ident>/racks/<rackid>")
def rack(ident,rackid):
    if not admin_ok(): return error("Admin authorization required",401)
    with db() as c:
        row=c.execute("SELECT updated,payload FROM workers WHERE id=?",(ident,)).fetchone()
    if not row: return error("Unknown worker",404)
    p=json.loads(row["payload"])
    r=next((r for r in p["racks"] if r["id"]==rackid),None)
    if not r: return error("Unknown rack",404)
    return jsonify(rack=r,updated=row["updated"],guide=p["guide"] if p["active"]==rackid else {"on":False,"index":None},highlight=p["highlight"] if p["active"]==rackid else None)

# Fiber Splicing integration. This uses the existing private-network boundary.
# Port-Test's browser UI and /api/work protocol are unchanged.
SPLICE_LABEL = re.compile(r"RPL2\.GSMDF[12]\.0[12]\.(?:0[1-9]|1[0-9]|2[0-8])")
with db() as c:
    c.execute("CREATE TABLE IF NOT EXISTS splice_events (seq INTEGER PRIMARY KEY AUTOINCREMENT, id TEXT UNIQUE NOT NULL, rack TEXT NOT NULL, unit INTEGER NOT NULL, fiber INTEGER NOT NULL, owner TEXT NOT NULL, created REAL NOT NULL, payload TEXT NOT NULL)")
    c.execute("CREATE INDEX IF NOT EXISTS splice_location ON splice_events(rack,unit,fiber,seq)")
def splice_owner():
    token = request.cookies.get("fs_worker","")
    return digest(token) if token and len(token) <= 128 else ""
@app.get("/splicing/")
def splice_page():
    path = os.environ.get("FIBER_SPLICING_HTML","")
    if not path or not Path(path).is_file():
        return error("Configure FIBER_SPLICING_HTML with the private Fiber-Splicing index.html path",503)
    f = Path(path).resolve()
    return send_from_directory(f.parent, f.name)
@app.get("/api/splicing/location")
def splice_location():
    label = request.args.get("rack","").strip().upper()
    try: unit = int(request.args.get("unit",""))
    except ValueError: return error("Invalid unit",400)
    if not SPLICE_LABEL.fullmatch(label) or not 1 <= unit <= 52: return error("Invalid rack or unit",400)
    # Never guess based on partial rack names or labels. Keep disagreements visible.
    results = [set() for _ in range(96)]
    matches = 0
    with db() as c:
        for row in c.execute("SELECT payload FROM workers"):
            p = json.loads(row["payload"])
            if p.get("role") == "viewer": continue
            for rack in p.get("racks",[]):
                if rack.get("title","").strip().upper() != label: continue
                matches += 1
                for i,v in enumerate(rack["results"][(unit-1)*96:unit*96]):
                    if v in (1,2): results[i].add(v)
        rows = c.execute("SELECT seq,owner,created,payload FROM splice_events WHERE rack=? AND unit=? ORDER BY seq DESC",(label,unit)).fetchall()
    owner = splice_owner()
    admin = admin_ok()
    records = {}
    for row in rows:
        event = json.loads(row["payload"])
        f = event["fiber"]
        if f in records: continue
        event["created"] = row["created"]
        event["technician"] = event["technician"] if admin or (owner and owner == row["owner"]) else "Restricted to supervisor"
        records[f] = event
    return jsonify(matches=matches,tests=[3 if len(s)>1 else next(iter(s),0) for s in results],records=records,admin=admin)
@app.post("/api/splicing/event")
def splice_event():
    p = request.get_json(silent=True)
    if not isinstance(p,dict): return error("Invalid splice event",400)
    required = {"id","rack","unit","fiber","status","technician","room","path","cabinet","tray","note","line","half"}
    if set(p) != required: return error("Invalid splice fields",400)
    if not isinstance(p["id"],str) or not re.fullmatch(r"[a-zA-Z0-9-]{16,80}",p["id"]): return error("Invalid event ID",400)
    if not isinstance(p["rack"],str) or not SPLICE_LABEL.fullmatch(p["rack"]): return error("Invalid rack",400)
    for k,lo,hi in (("unit",1,52),("fiber",1,96),("line",0,196),("half",1,2)):
        if type(p[k]) is not int or not lo<=p[k]<=hi: return error("Invalid location",400)
    if p["status"] not in ("complete","working","issue","pending"): return error("Invalid splice status",400)
    for k in ("technician","room","path","cabinet","tray","note"):
        if not text(p[k],500 if k=="note" else 100): return error("Invalid splice text",400)
    if not all(p[k].strip() for k in ("technician","room","path","cabinet","tray")): return error("Technician and splice location required",400)
    owner = splice_owner()
    token = None
    if not owner:
        token = secrets.token_urlsafe(32)
        owner = digest(token)
    payload = json.dumps(p,separators=(",",":"),ensure_ascii=False)
    with db() as c:
        old = c.execute("SELECT owner,payload FROM splice_events WHERE id=?",(p["id"],)).fetchone()
        if old:
            if old["owner"] != owner or old["payload"] != payload: return error("Event ID conflict",409)
        else:
            c.execute("INSERT INTO splice_events(id,rack,unit,fiber,owner,created,payload) VALUES(?,?,?,?,?,?,?)",(p["id"],p["rack"],p["unit"],p["fiber"],owner,time.time(),payload))
    response = make_response(jsonify(ok=True))
    if token: cookie(response,"fs_worker",token,365*86400)
    return response
@app.get("/api/splicing/training")
def splice_training():
    if not admin_ok(): return error("Admin authorization required",401)
    # Current failures only; attribution is a review lead, not proof of fault.
    tests = {}
    with db() as c:
        for row in c.execute("SELECT payload FROM workers"):
            p=json.loads(row["payload"])
            if p.get("role") == "viewer": continue
            for rack in p.get("racks",[]):
                label=rack.get("title","").strip().upper()
                if not SPLICE_LABEL.fullmatch(label): continue
                for i,v in enumerate(rack["results"]):
                    if v in (1,2): tests.setdefault((label,i//96+1,i%96+1),set()).add(v)
        rows=c.execute("SELECT rack,unit,fiber,payload FROM splice_events ORDER BY seq DESC").fetchall()
    latest={}
    for row in rows:
        key=(row["rack"],row["unit"],row["fiber"])
        if key not in latest: latest[key]=json.loads(row["payload"])
    stats={}
    for key,p in latest.items():
        if p["status"] != "complete": continue
        a=stats.setdefault(p["technician"],{"completed":0,"pass":0,"fail":0,"conflict":0,"untested":0})
        a["completed"]+=1
        result=tests.get(key,set())
        a["conflict" if len(result)>1 else "fail" if result=={2} else "pass" if result=={1} else "untested"]+=1
    return jsonify(technicians=stats)

if __name__=="__main__":
    app.run(host="127.0.0.1",port=int(os.environ.get("PORT", "8080")),debug=False)
