import importlib.util, json, os, pathlib, select, subprocess, sys, tempfile, time


def emit(seq, state, rows):
    print("@AKSARA_INSPECT:" + json.dumps(dict(seq=seq, state=state, rows=rows)), flush=True)


def receive():
    line = sys.stdin.buffer.readline(400001)
    if not line.endswith(b"\n") or len(line) > 400000:
        raise ValueError("Missing debugger frame")
    row = json.loads(line)
    if not isinstance(row, dict):
        raise ValueError("Invalid debugger frame")
    return row


class TargetExited(Exception):
    pass


class Adapter:
    def __init__(self, proc):
        self.proc = proc
        self.buffer = b""
        self.counter = 0
        self.pending = {}
        self.events = []
        self.total = 0

    def send(self, command, **arguments):
        self.counter += 1
        message = dict(type="request", command=command, arguments=arguments, seq=self.counter)
        body = json.dumps(message).encode()
        self.proc.stdin.write(("Content-Length: %d\r\n\r\n" % len(body)).encode() + body)
        self.proc.stdin.flush()
        return self.counter

    def pump(self, deadline):
        while time.monotonic() < deadline:
            head, sep, body = self.buffer.partition(b"\r\n\r\n")
            if len(head) > 8192:
                raise ValueError("Invalid DAP header")
            if sep:
                size = int(next((h.split(b":",1)[1] for h in head.splitlines()
                                 if h.lower().startswith(b"content-length:")), b"-1"))
                if not 0 < size <= 1048576:
                    raise ValueError("Invalid DAP payload")
                if len(body) >= size:
                    row = json.loads(body[:size])
                    self.buffer = body[size:]
                    if row["type"] == "response":
                        self.pending[row["request_seq"]] = row
                    elif row["type"] == "request":
                        raise ValueError("Unexpected reverse request")
                    elif row.get("event") in ("initialized", "stopped", "terminated", "exited"):
                        self.events.append(row)
                    return
            ready, _, _ = select.select([self.proc.stdout], [], [], max(0, deadline - time.monotonic()))
            if not ready:
                break
            data = os.read(self.proc.stdout.fileno(), 16384)
            self.total += len(data)
            if not data or self.total > 4194304:
                raise ValueError("Adapter exited or exceeded output limit")
            self.buffer += data
        raise TimeoutError("DAP timeout")

    def wait(self, token):
        deadline = time.monotonic() + 15
        while token not in self.pending:
            self.pump(deadline)
        row = self.pending.pop(token)
        if row.get("success") is not True:
            raise ValueError("Rejected DAP command " + row["command"])
        return row.get("body", {})

    def call(self, action, **args):
        return self.wait(self.send(action, **args))

    def event(self, expected):
        deadline = time.monotonic() + 20
        while not self.events:
            self.pump(deadline)
        row = self.events.pop(0)
        if row["event"] in ("exited", "terminated"):
            raise TargetExited
        if row["event"] != expected:
            raise ValueError("Unexpected DAP event")
        return row.get("body", {})


def debug(adapter, file, source, position):
    global seq
    points = set()
    lines = source.split("\n")

    def breakpoint_at(index):
        if type(index) is not int or not 0 <= index < len(lines):
            raise ValueError("Invalid line")
        selected = index + 1
        points.add(selected)
        breakpoints = adapter.call("setBreakpoints", source={"path": str(file)},
                                   breakpoints=[dict(line=n) for n in sorted(points)])["breakpoints"]
        if not any(bp.get("verified") and bp.get("line") == selected for bp in breakpoints):
            raise ValueError("Breakpoint relocated or unverified")

    def stack():
        return adapter.call("stackTrace", threadId=thread, startFrame=0, levels=16)["stackFrames"]

    def variables():
        frame = stack()[0]
        scopes = adapter.call("scopes", frameId=frame["id"])["scopes"]
        local = next(item for item in scopes if item["name"] == "Locals")
        values = adapter.call("variables", variablesReference=local["variablesReference"])["variables"]
        return ["Stop: %s:%s" % (frame["name"], frame["line"]),
                "Locals: " + ", ".join(v["name"]+"="+v["value"][:160] for v in values[:16])[:3000]]

    adapter.call("initialize", adapterID="debugpy", linesStartAt1=True, columnsStartAt1=True,
                 pathFormat="path", supportsRunInTerminalRequest=False)
    launch = adapter.send("launch", program=str(file), cwd=str(file.parent), console="internalConsole",
                          python=[sys.executable, "-I"], justMyCode=True, subProcess=False, redirectOutput=True)
    adapter.event("initialized")
    breakpoint_at(position)
    adapter.call("configurationDone")
    adapter.wait(launch)
    stop = adapter.event("stopped")
    thread = stop["threadId"]
    top = stack()[0]
    if stop.get("reason") != "breakpoint" or top["line"] != position + 1 or top["source"]["path"] != str(file):
        raise ValueError("Requested breakpoint not reached")
    emit(0, "ready", variables())
    for seq in range(1, 33):
        row = receive()
        if type(row.get("seq")) is not int or row["seq"] != seq:
            raise ValueError("Debugger sequence mismatch")
        action = row["action"]
        if action == "close":
            emit(seq, "closed", ["Python debugging stopped"])
            return
        if action == "locals":
            rows = variables()
        elif action == "backtrace":
            rows = ["Stack: " + " | ".join("%s:%s" % (f["name"], f["line"]) for f in stack())[:3000]]
        elif action == "breakpoint":
            breakpoint_at(row["line"])
            rows = ["Breakpoint verified"]
        else:
            command = {"continue":"continue", "next":"next", "step":"stepIn", "finish":"stepOut"}[action]
            adapter.call(command, threadId=thread)
            thread = adapter.event("stopped")["threadId"]
            rows = variables()
        emit(seq, "closed" if seq == 32 else "ready", rows)


seq = 0
try:
    initial = receive()
    text = initial["text"]
    if (initial.get("suffix") != ".py" or initial.get("query") != "breakpoint" or
        not isinstance(text, str) or not 0 < len(text.encode()) <= 65536 or "\0" in text):
        raise ValueError("Invalid Python buffer")
    if importlib.util.find_spec("debugpy") is None:
        raise ValueError("Install debugpy for the selected Python interpreter")
    with tempfile.TemporaryDirectory(prefix="aksara-dap-") as work:
        file = pathlib.Path(work, "source.py")
        file.write_text(text, encoding="utf-8")
        proc = subprocess.Popen([sys.executable, "-I", "-m", "debugpy.adapter"], cwd=work,
                                stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        adapter = Adapter(proc)
        try:
            debug(adapter, file, text, initial["position"]["line"])
        finally:
            try:
                adapter.send("disconnect", terminateDebuggee=True)
                proc.stdin.close()
                proc.wait(timeout=2)
            except (OSError, subprocess.TimeoutExpired):
                proc.kill()
                proc.wait()
except TargetExited:
    emit(seq, "closed", ["Python target exited"])
except (ValueError, KeyError, TypeError, OSError, IndexError, StopIteration) as error:
    emit(seq, "closed", ["Python debugger unverified: " + str(error)[:300]])
