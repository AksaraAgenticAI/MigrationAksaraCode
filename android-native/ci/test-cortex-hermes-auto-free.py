"""Hermes Auto Free host fixtures: no internet, no personal credentials."""
import contextlib
import io
import json
import os
from pathlib import Path
import sys
import tempfile
import threading
import types
import unittest
from unittest.mock import patch
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "app/src/cortex/assets/cortex-foundation"))
import aksara_hermes_auto_free as free

def body(value):
    return io.BytesIO(json.dumps(value).encode())

def completion(text="hello", tool=False):
    message={"role":"assistant","content":text}
    if tool:
        message={"role":"assistant","content":None,"tool_calls":[{"id":"call_1","type":"function","function":{"name":"read_file","arguments":"{}"}}]}
    return {"id":"test","model":"real-upstream","choices":[{"index":0,"message":message,"finish_reason":"tool_calls" if tool else "stop"}]}

def error(code=429):
    return urllib.error.HTTPError("https://example.invalid",code,"fixture",{"Retry-After":"90"},io.BytesIO())

def card(id="worker/model", capabilities=("tools","tool_choice","parallel_tool_calls")):
    return {"id":id,"supported_parameters":list(capabilities),"context_length":65536,"top_provider":{"max_completion_tokens":4096},"x_horde":{"workers":1,"queued":0}}

class AutoFree(unittest.TestCase):
    def setUp(self):
        self.router=free.Router("local-test-token")
        self.server=ThreadingHTTPServer(("127.0.0.1",0),self.router.handler())
        self.thread=threading.Thread(target=self.server.serve_forever,daemon=True)
        self.thread.start()
        self.base="http://127.0.0.1:"+str(self.server.server_port)+"/v1"
        self.payload={"model":free.MODEL,"messages":[{"role":"user","content":"hello"}],"max_tokens":256}
    def tearDown(self):
        self.server.shutdown();self.server.server_close();self.thread.join(2)
    def call(self,payload=None,key="local-test-token"):
        return urllib.request.urlopen(urllib.request.Request(self.base+"/chat/completions",data=json.dumps(payload or self.payload).encode(),headers={"Authorization":"Bearer "+key,"Content-Type":"application/json"}),timeout=5)
    def test_personal_route_uses_explicit_model_and_no_fallback(self):
        self.router.personal=free.PersonalRoute("openrouter","openrouter/free","test-key-123")
        with patch.object(free,"request",return_value=body(completion())) as mock:
            with self.call() as response:self.assertEqual(json.load(response)["choices"][0]["message"]["content"],"hello")
            self.assertEqual(mock.call_args.args[0],"https://openrouter.ai/api/v1/chat/completions")
            self.assertEqual(mock.call_args.args[1]["model"],"openrouter/free")
            self.assertEqual(mock.call_args.kwargs["bearer"],"test-key-123")
        with patch.object(free,"request",side_effect=error(401)) as mock:
            with self.assertRaises(urllib.error.HTTPError) as raised:self.call()
            self.assertEqual(raised.exception.code,401);raised.exception.close()
            self.assertEqual(mock.call_count,1)
            self.assertEqual(self.router.candidates(),[])
        self.assertNotIn("test-key-123",repr(self.router.personal))
    def test_personal_endpoint_is_allowlisted(self):
        with self.assertRaises(ValueError):
            free.PersonalRoute("https://evil.example","model","test-key-123")
    def test_kilo_primary_and_exact_history(self):
        self.payload["messages"]+=[{"role":"assistant","content":"before"},{"role":"user","content":"next"}]
        with patch.object(free,"request",return_value=body(completion())) as mock:
            with self.call() as response:self.assertEqual(json.load(response)["choices"][0]["message"]["content"],"hello")
        url,sent,*_=mock.call_args.args
        self.assertEqual(url,free.KILO+"/chat/completions");self.assertEqual(sent["model"],"kilo-auto/free")
        self.assertEqual(sent["messages"],self.payload["messages"]);self.assertEqual(self.router.last,("Kilo","real-upstream"))
    def test_fallback_preserves_tool_schema(self):
        self.payload["tools"]=[{"type":"function","function":{"name":"read_file","parameters":{"type":"object"}}}]
        with patch.object(free,"request",side_effect=[error(),body(completion(tool=True))]) as mock:
            with self.call() as response:self.assertEqual(json.load(response)["choices"][0]["finish_reason"],"tool_calls")
        self.assertEqual(mock.call_args.args[0],free.OVH+"/chat/completions")
        self.assertEqual(mock.call_args.args[1]["tools"],self.payload["tools"])
        self.assertNotIn("Kilo",self.router.candidates());self.assertEqual(self.router.last[0],"OVHcloud")
    def test_horde_discovery_requires_real_tool_worker(self):
        self.payload["tools"]=[{"type":"function","function":{"name":"read_file"}}]
        self.payload["tool_choice"]="required"
        rows=[card("wrong",()),card("right")]
        with patch.object(free,"request",side_effect=[error(),error(503),body({"data":rows}),body(completion(tool=True))]) as mock:
            with self.call() as response:self.assertEqual(json.load(response)["choices"][0]["message"]["tool_calls"][0]["id"],"call_1")
        self.assertEqual(mock.call_args.args[0],free.HORDE+"/chat/completions")
        self.assertEqual(mock.call_args.args[1]["model"],"right");self.assertTrue(mock.call_args.args[2])
    def test_no_worker_does_not_drop_tools(self):
        self.payload["tools"]=[{"type":"function","function":{"name":"read_file"}}]
        with patch.object(free,"request",side_effect=[error(),error(),body({"data":[card("wrong",())]})]) as mock:
            with self.assertRaises(urllib.error.HTTPError) as raised:self.call()
        self.assertEqual(raised.exception.code,503);raised.exception.close()
        self.assertEqual(mock.call_count,3);self.assertIsNone(self.router.last)
    def test_stream_complete(self):
        self.payload["stream"]=True
        frames=[{"model":"actual","choices":[{"delta":{"content":"hello"},"finish_reason":None}]},{"choices":[{"delta":{},"finish_reason":"stop"}]}]
        data=b"".join(b"data: "+json.dumps(f).encode()+b"\n\n" for f in frames)+b"data: [DONE]\n\n"
        with patch.object(free,"request",return_value=io.BytesIO(data)):
            with self.call() as response:self.assertIn(b"data: [DONE]",response.read())
        self.assertEqual(self.router.last,("Kilo","actual"))
    def test_partial_stream_never_replayed_or_marked_success(self):
        self.payload["stream"]=True
        data=b'data: {"model":"actual","choices":[{"delta":{"content":"partial"},"finish_reason":null}]}\n\n'
        with patch.object(free,"request",return_value=io.BytesIO(data)) as mock:
            with self.call() as response: self.assertNotIn(b"[DONE]",response.read())
        self.assertEqual(mock.call_count,1);self.assertIsNone(self.router.last);self.assertTrue(self.router.incomplete)
    def test_reject_foreign_model_and_local_auth(self):
        for payload,key,code in [(self.payload,"bad",401),(dict(self.payload,model="paid"),"local-test-token",400)]:
            with patch.object(free,"request") as mock:
                with self.assertRaises(urllib.error.HTTPError) as raised:self.call(payload,key)
                self.assertEqual(raised.exception.code,code);raised.exception.close();mock.assert_not_called()
    def test_no_upstream_secret_and_no_redirect(self):
        with patch.object(free.OPENER,"open",return_value=body(completion())) as mock:
            free.request(free.KILO+"/chat/completions",self.payload)
            self.assertIsNone(mock.call_args.args[0].get_header("Authorization"))
            free.request(free.HORDE+"/chat/completions",self.payload,True)
            self.assertEqual(mock.call_args.args[0].get_header("Authorization"),"Bearer 0000000000")
        self.assertIsNone(free.NoRedirect().redirect_request(None,None,302,None,{}, "https://elsewhere.invalid"))
    def test_migration_is_idempotent_and_preserves_tools_memory(self):
        # JSON is a YAML subset. Avoid adding a separate PyYAML install to host fixtures.
        fake=types.SimpleNamespace(safe_load=json.loads,safe_dump=lambda data,**kwargs:json.dumps(data,ensure_ascii=False))
        with tempfile.TemporaryDirectory() as tmp, patch.dict(sys.modules,{"yaml":fake}),patch.dict(os.environ,{"OPENROUTER_API_KEY":"old-key","TOOL_API_KEY":"keep"}):
            home=Path(tmp)
            old={"model":{"provider":"old","api_key":"old"},"fallback_model":{"provider":"old"},"memory":{"enabled":True},"tools":["terminal"],"auxiliary":{"compression":{"provider":"old","model":"old","timeout":300}}}
            (home/"config.yaml").write_text(json.dumps(old))
            (home/".env").write_text("OPENROUTER_API_KEY=old\nTOOL_API_KEY=keep\n")
            (home/"memory.txt").write_text("do not touch")
            token=free.prepare(home); first=(home/"config.yaml").read_text()
            self.assertEqual(token,free.prepare(home));self.assertEqual(first,(home/"config.yaml").read_text())
            data=json.loads(first)
            self.assertEqual(data["model"]["default"],free.MODEL);self.assertNotIn("fallback_model",data)
            self.assertEqual(data["memory"],old["memory"]);self.assertEqual(data["tools"],old["tools"])
            self.assertEqual(data["auxiliary"]["compression"]["timeout"],300)
            self.assertEqual((home/".env").read_text(),"TOOL_API_KEY=keep\n")
            self.assertEqual((home/"memory.txt").read_text(),"do not touch")
            self.assertNotIn("OPENROUTER_API_KEY",os.environ);self.assertEqual(os.environ["TOOL_API_KEY"],"keep")
            self.assertEqual((home/".aksara-auto-free-token").stat().st_mode & 0o777,0o600)
    def test_cooldown_survives_new_bridge(self):
        with tempfile.TemporaryDirectory() as tmp:
            path=Path(tmp);router=free.Router("test",path);router.failed("Kilo",60)
            self.assertNotIn("Kilo",free.Router("test",path).candidates())
    def test_error_completion_not_accepted(self):
        self.assertFalse(free.valid_completion({"choices":[{"finish_reason":"length","message":{"content":"partial"}}]}))
        self.assertFalse(free.valid_completion({"choices":[{"finish_reason":"stop","message":{"content":""}}]}))

if __name__=="__main__":unittest.main()
