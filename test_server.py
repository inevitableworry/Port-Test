import os, tempfile, unittest, time
from pathlib import Path
tmp = tempfile.TemporaryDirectory()
os.environ["PORT_TEST_DB"] = str(Path(tmp.name) / "test.sqlite3")
os.environ["PORT_TEST_ORIGIN"] = "http://localhost:8080"
os.environ["PORT_TEST_ADMIN_PASSWORD"] = "test-only-long-password"
from server import app, db
ORIGIN = {"Origin": os.environ["PORT_TEST_ORIGIN"]}
def rack(ident, result=0):
    return dict(id=ident,title=ident,building="RPL01",room="MDF101",rearTitle="",units={},rearUnits={},cassettes={},fibers={},directionFibers={},results=[result]+[0]*4991,legacyResults=[0]*2496)
def snapshot():
    return dict(name="Test worker",role="solo",paired=False,partner="",active="r-a",racks=[rack("r-a",1),rack("r-b",2)],highlight=None,guide=dict(on=False,index=None))
class CentralTests(unittest.TestCase):
    def setUp(self):
        with db() as c:
            c.execute("DELETE FROM workers")
            c.execute("DELETE FROM admins")
        self.worker=app.test_client()
        self.admin=app.test_client()
    def post(self,client,path,body):
        return client.post(path,json=body,headers=ORIGIN)
    def unlock(self):
        return self.post(self.admin,"/api/admin/login",{"password":os.environ["PORT_TEST_ADMIN_PASSWORD"]})
    def test_all_racks_and_offline(self):
        res=self.post(self.worker,"/api/work",snapshot())
        self.assertEqual(res.status_code,200)
        ident=res.json["id"]
        self.assertEqual(self.worker.get("/api/admin/users").status_code,401)
        self.assertEqual(self.unlock().status_code,200)
        row=self.admin.get("/api/admin/users").json["users"][0]
        self.assertEqual(len(row["racks"]),2)
        self.assertEqual(row["role"],"solo")
        self.assertEqual(self.admin.get(f"/api/admin/users/{ident}/racks/r-b").json["rack"]["results"][0],2)
        with db() as c: c.execute("UPDATE workers SET updated=?",(time.time()-60,))
        self.assertFalse(self.admin.get("/api/admin/users").json["users"][0]["online"])
        self.assertEqual(self.admin.get(f"/api/admin/users/{ident}/racks/r-a").json["rack"]["results"][0],1)
    def test_auth_and_validation(self):
        self.assertEqual(self.post(self.admin,"/api/admin/login",{"password":"wrong"}).status_code,401)
        self.assertEqual(self.worker.post("/api/work",json=snapshot()).status_code,403)
        self.assertEqual(self.post(self.worker,"/api/work",{"name":"invalid"}).status_code,400)
        ident=self.post(self.worker,"/api/work",snapshot()).json["id"]
        self.assertEqual(self.post(self.worker,"/api/work",snapshot()).json["id"],ident)
        self.assertEqual(self.worker.get(f"/api/admin/users/{ident}/racks/r-a").status_code,401)
        self.assertEqual(self.unlock().status_code,200)
        self.assertEqual(self.post(self.admin,"/api/admin/logout",{}).status_code,200)
        self.assertEqual(self.admin.get("/api/admin/users").status_code,401)

class SpliceIntegrationTests(CentralTests):
    def setUp(self):
        super().setUp()
        with db() as c: c.execute("DELETE FROM splice_events")
        self.label="RPL2.GSMDF1.01.01"
    def test_fiber_mapping_and_training(self):
        p=snapshot()
        p["racks"][0]["title"]=self.label
        p["racks"][0]["results"]=[0]*4992
        # U2, cassette B, local fiber 4 (LC2 TX), unit fiber 28.
        p["racks"][0]["results"][96+27]=2
        self.assertEqual(self.post(self.worker,"/api/work",p).status_code,200)
        path="/api/splicing/location?rack="+self.label+"&unit=2"
        status=self.worker.get(path).json
        self.assertEqual(status["matches"],1)
        self.assertEqual(status["tests"][27],2)
        self.assertEqual(status["tests"][26],0)
        event=dict(id="test-event-00000001",rack=self.label,unit=2,fiber=28,status="complete",technician="Splice worker",room="Room",path="Path",cabinet="OSE 1",tray="Tray 7",note="",line=1,half=1)
        splicer=app.test_client()
        self.assertEqual(self.post(splicer,"/api/splicing/event",event).status_code,200)
        self.assertEqual(self.post(splicer,"/api/splicing/event",event).status_code,200)
        self.assertEqual(splicer.get(path).json["records"]["28"]["technician"],"Splice worker")
        self.assertEqual(self.worker.get(path).json["records"]["28"]["technician"],"Restricted to supervisor")
        self.assertEqual(self.worker.get("/api/splicing/training").status_code,401)
        self.assertEqual(self.unlock().status_code,200)
        self.assertEqual(self.admin.get(path).json["records"]["28"]["technician"],"Splice worker")
        t=self.admin.get("/api/splicing/training").json["technicians"]["Splice worker"]
        self.assertEqual(t,{"completed":1,"pass":0,"fail":1,"conflict":0,"untested":0})
        second=app.test_client()
        p["racks"][0]["results"][96+27]=1
        self.assertEqual(self.post(second,"/api/work",p).status_code,200)
        self.assertEqual(splicer.get(path).json["tests"][27],3)
        t=self.admin.get("/api/splicing/training").json["technicians"]["Splice worker"]
        self.assertEqual(t["conflict"],1)
        self.assertEqual(t["fail"],0)
        self.assertEqual(self.post(splicer,"/api/splicing/event",dict(event,fiber=97)).status_code,400)
        self.assertEqual(self.post(splicer,"/api/splicing/event",dict(event,note="changed")).status_code,409)
        self.assertEqual(self.worker.get("/api/splicing/location?rack=unknown&unit=2").status_code,400)

if __name__=="__main__": unittest.main()
