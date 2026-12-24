import concurrent.futures as futures
import json
import server
import tempfile
import threading
import urllib.request as web
import urllib.error

with tempfile.TemporaryDirectory() as folder:
    server.DB=folder+"/meter.db"
    server.initialize()
    api=server.Server(("127.0.0.1",0))
    threading.Thread(target=api.serve_forever,daemon=True).start()
    base="http://127.0.0.1:%d"%api.server_port
    def post(n,device="a",account="b"):
        body=json.dumps({"account":account*64,"device":device*32,"bytes":n}).encode()
        req=web.Request(base+"/v1/report",body,{"Content-Type":"application/json"})
        return json.load(web.urlopen(req,timeout=10))["others"]
    assert json.load(web.urlopen(base+"/health"))["ok"]
    assert post(15)==post(15)==post(3)==0
    assert post(8,"c")==15 and post(15)==8
    assert post(0,"d")==23
    assert post(0,"d","e")==0
    with futures.ThreadPoolExecutor(10) as pool:
        list(pool.map(post,list(range(40,0,-1))*2))
    server.initialize()
    assert post(0,"d")==48
    for invalid in [True,-1,"33",3.3,2**63,None]:
        try: post(invalid)
        except urllib.error.HTTPError as err: assert err.code==400
        else: raise AssertionError()
    assert post(0,"d")==48
    api.shutdown()
    api.server_close()
    print("Meter HTTP tests passed")
