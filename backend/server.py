"""Anonymous per-cycle byte counters. Only serve on a private network behind Caddy."""
import hashlib
import json
import os
import re
import sqlite3
import threading
import time
from contextlib import closing
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

DB = os.getenv("METER_DB", "/data/meter.sqlite3")
LIMIT = 2**60


def initialize():
    with closing(sqlite3.connect(DB)) as db:
        db.execute("PRAGMA journal_mode=WAL")
        db.execute("""CREATE TABLE IF NOT EXISTS usage(
            account BLOB NOT NULL, device TEXT NOT NULL, n INTEGER NOT NULL,
            PRIMARY KEY(account,device)) WITHOUT ROWID""")


def report(data):
    if not isinstance(data, dict) or set(data) != {"account","device","bytes"}:
        raise ValueError()
    key, device, n = data["account"], data["device"], data["bytes"]
    if not (isinstance(key,str) and re.fullmatch("[0-9a-f]{64}",key)
            and isinstance(device,str) and re.fullmatch("[0-9a-f]{32}",device)
            and type(n) is int and 0 <= n <= LIMIT):
        raise ValueError()
    account = hashlib.sha256(key.encode()).digest()
    with closing(sqlite3.connect(DB, timeout=4)) as db, db:
        db.execute("BEGIN IMMEDIATE")
        if n:
            db.execute("""INSERT INTO usage VALUES(?,?,?)
                ON CONFLICT(account,device) DO UPDATE SET n=excluded.n
                WHERE excluded.n > usage.n""",(account,device,n))
        others = db.execute("SELECT coalesce(sum(n),0) FROM usage WHERE account=? AND device<>?",
                            (account,device)).fetchone()[0]
        if others+n > LIMIT:
            raise ValueError()
        return {"others":others}


class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args):
        pass

    def reply(self,code,data):
        raw=json.dumps(data).encode()
        self.send_response(code)
        self.send_header("Content-Type","application/json")
        self.send_header("Cache-Control","no-store")
        self.send_header("Content-Length",str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def do_GET(self):
        if self.path != "/health":
            return self.reply(404,{})
        try:
            with closing(sqlite3.connect(DB)) as db:
                db.execute("SELECT 1 FROM usage LIMIT 1")
            self.reply(200,{"ok":True})
        except sqlite3.Error:
            self.reply(503,{})

    def do_POST(self):
        if self.path != "/v1/report":
            return self.reply(404,{})
        if not self.server.allow(self.headers.get("X-Client-IP",self.client_address[0])):
            return self.reply(429,{})
        try:
            length=int(self.headers.get("Content-Length","0"))
            if not 1<=length<=512 or self.headers.get_content_type()!="application/json":
                return self.reply(400,{})
            result=report(json.loads(self.rfile.read(length)))
        except (ValueError,RecursionError):
            return self.reply(400,{})
        except sqlite3.Error:
            return self.reply(503,{})
        self.reply(200,result)


class Server(ThreadingHTTPServer):
    request_queue_size=64
    def __init__(self,addr):
        super().__init__(addr,Handler)
        self.lock=threading.Lock()
        self.minute=-1
        self.slots=threading.BoundedSemaphore(32)

    def allow(self,ip):
        minute=int(time.monotonic()/60)
        with self.lock:
            if minute!=self.minute:
                self.minute=minute
                self.counts={}
                self.total=0
            if self.total>=6000 or self.counts.get(ip,0)>=300:
                return False
            self.total+=1
            self.counts[ip]=self.counts.get(ip,0)+1
            return True

    def process_request(self,request,addr):
        request.settimeout(8)
        self.slots.acquire()
        super().process_request(request,addr)

    def process_request_thread(self,*args):
        try:
            super().process_request_thread(*args)
        finally:
            self.slots.release()


if __name__=="__main__":
    initialize()
    Server(("0.0.0.0",8080)).serve_forever()
