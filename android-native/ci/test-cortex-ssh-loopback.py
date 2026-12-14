#!/usr/bin/env python3
"""Exercise the production workspace CLI against a temporary, user-owned OpenSSH server."""

import getpass
import hashlib
import json
import os
import select
import shlex
import socket
import subprocess as sp
import sys
import tempfile
import threading
import time
from pathlib import Path

entry = (
    Path(__file__).resolve().parents[1]
    / "app/src/cortex/assets/cortex-foundation/aksara-workspace"
)
sshd = "/usr/sbin/sshd"
if not Path(sshd).is_file():
    sys.exit("Install the OpenSSH server to run this host-only integration check.")


def free_port():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]


def check_port(port, payload=None):
    for _ in range(25):
        try:
            with socket.create_connection(("127.0.0.1", port), 0.3) as sock:
                if payload:
                    sock.sendall(payload)
                    assert sock.recv(len(payload)) == payload
                return
        except OSError:
            time.sleep(0.1)
    raise RuntimeError("loopback port unavailable")


def stop(process):
    if process.poll() is None:
        process.terminate()
        try:
            process.wait(3)
        except sp.TimeoutExpired:
            process.kill()
            process.wait(3)


def encrypted_key_terminal(command, env, master, verify):
    with sp.Popen(
        ["script", "-qec", shlex.join(command), "/dev/null"],
        stdin=sp.PIPE,
        stdout=sp.PIPE,
        stderr=sp.DEVNULL,
        env=env,
    ) as terminal:
        output = b""
        deadline = time.monotonic() + 10
        try:
            while b"Enter passphrase for key" not in output:
                remaining = deadline - time.monotonic()
                if (
                    remaining <= 0
                    or not select.select([terminal.stdout], [], [], remaining)[0]
                ):
                    raise AssertionError(
                        "Timed out waiting for OpenSSH's interactive key prompt"
                    )
                chunk = terminal.stdout.read1(4096)
                if not chunk or len(output) >= 16384:
                    raise AssertionError(
                        "OpenSSH exited without its interactive key prompt"
                    )
                output += chunk
            terminal.stdin.write(b"cortex-fixture-passphrase\n")
            terminal.stdin.flush()
            deadline = time.monotonic() + 10
            while (
                not master.is_socket()
                and terminal.poll() is None
                and time.monotonic() < deadline
            ):
                time.sleep(0.05)
            assert (
                master.is_socket()
            ), "The authenticated SSH control socket was not created"
            verify()
        finally:
            stop(terminal)


with tempfile.TemporaryDirectory(prefix="cortex-sshd-", dir=Path.home()) as tmp:
    p = Path(tmp)
    endpoint = free_port()
    user = getpass.getuser()
    env = dict(os.environ, HOME=tmp)
    for name in ("host", "wrong", "identity", "encrypted"):
        passphrase = "cortex-fixture-passphrase" if name == "encrypted" else ""
        sp.run(
            [
                "ssh-keygen",
                "-q",
                "-t",
                "ed25519",
                "-N",
                passphrase,
                "-f",
                str(p / name),
            ],
            check=True,
        )
    (p / "authorized").write_bytes(
        (p / "identity.pub").read_bytes() + (p / "encrypted.pub").read_bytes()
    )
    (p / "authorized").chmod(0o600)
    (p / "sshd_config").write_text(f"""ListenAddress 127.0.0.1
Port {endpoint}
PidFile {p/'pid'}
HostKey {p/'host'}
AuthorizedKeysFile {p/'authorized'}
StrictModes yes
UsePAM no
PasswordAuthentication no
AllowTcpForwarding yes
GatewayPorts no
Subsystem sftp internal-sftp
""")
    remote = p / "remote"
    local = p / "local"
    remote.mkdir()
    local.mkdir()
    command = ["python3", "-I", str(entry)]

    def invoke(*args, **kwargs):
        return sp.run(
            command + list(args),
            env=env,
            capture_output=True,
            text=True,
            timeout=15,
            **kwargs,
        )

    def register(name, host_key, identity="identity"):
        return invoke(
            "ssh",
            name,
            str(remote),
            user,
            "127.0.0.1",
            str(p / (host_key + ".pub")),
            "--port",
            str(endpoint),
            "--identity",
            str(p / identity),
            check=True,
        )

    with (p / "server.log").open("wb") as log:
        server = sp.Popen([sshd, "-D", "-e", "-f", str(p / "sshd_config")], stderr=log)
        try:
            check_port(endpoint)
            verified = sp.check_output(
                ["ssh-keygen", "-E", "sha256", "-lf", str(p / "host.pub")], text=True
            ).split()[1]
            assert verified == register("lab", "host").stdout.strip()
            register("wrong", "wrong")
            assert invoke("run", "wrong", "true").returncode == 255
            assert invoke("run", "lab", "pwd", check=True).stdout.strip() == str(remote)
            assert invoke("run", "lab", "bash", "-c", "exit 19").returncode == 19
            print("pin match and mismatch, remote pwd and exit status: passed")
            pty = sp.run(
                ["script", "-qec", shlex.join(command + ["shell", "lab"]), "/dev/null"],
                input="test -t 0 && echo PTY_OK; exit 19\n",
                stdout=sp.PIPE,
                stderr=sp.PIPE,
                env=env,
                timeout=10,
                text=True,
            )
            assert pty.returncode == 19, pty.stdout + pty.stderr
            assert pty.stdout.count("PTY_OK") >= 2, pty.stdout
            print("real PTY, interactive stdin and remote exit: passed")
            register("encrypted", "host", identity="encrypted")
            profiles = [
                json.loads(line)
                for line in invoke("profiles", check=True).stdout.splitlines()
            ]
            revision = next(
                item["revision"] for item in profiles if item["name"] == "encrypted"
            )
            master = p / ".local/state/aksara-workspaces" / ("m-" + revision[:32])

            def verify_master():
                result = invoke("dispatch", "encrypted", revision, "pwd", check=True)
                assert result.stdout.strip() == str(remote)
                workload = invoke(
                    "verify", "encrypted", "network", "--revision", revision, check=True
                )
                assert workload.stdout.strip() == "VERIFIED-network"

            encrypted_key_terminal(
                command + ["connect", "encrypted", "--revision", revision],
                env,
                master,
                verify_master,
            )
            print(
                "encrypted key passphrase prompt and revision-bound master dispatch: passed"
            )
            payload = bytes(range(256)) * 257
            (local / "upload").write_bytes(payload)
            transfer = invoke(
                "sftp",
                "lab",
                input=f'put {local/"upload"} roundtrip\nget roundtrip {local/"download"}\nbye\n',
            )
            assert transfer.returncode == 0, transfer.stderr
            assert (
                hashlib.sha256((local / "download").read_bytes()).digest()
                == hashlib.sha256(payload).digest()
            )
            print("SFTP upload/download SHA-256 round trip: passed")
            with socket.socket() as echo:
                echo.bind(("127.0.0.1", 0))
                echo.listen()

                def serve():
                    for _ in range(2):
                        with echo.accept()[0] as client:
                            client.sendall(client.recv(64))

                threading.Thread(target=serve, daemon=True).start()
                for kind in ("forward", "reverse"):
                    port = free_port()
                    process = sp.Popen(
                        command + [kind, "lab", str(port), str(echo.getsockname()[1])],
                        env=env,
                        stdout=sp.DEVNULL,
                        stderr=sp.DEVNULL,
                    )
                    try:
                        check_port(port, b"cortex-fixture")
                    finally:
                        stop(process)
                    with socket.socket() as probe:
                        assert probe.connect_ex(("127.0.0.1", port)) != 0
                    print(f"{kind} data transfer and listener cleanup: passed")
            invoke("local", "local", str(local), check=True)
            assert invoke("run", "local", "pwd", check=True).stdout.strip() == str(
                local
            )
            assert invoke("run", "lab", "pwd", check=True).stdout.strip() == str(remote)
            print("Local and SSH project directory isolation: passed")
            stop(server)
            assert invoke("run", "lab", "true").returncode == 255
            server = sp.Popen(
                [sshd, "-D", "-e", "-f", str(p / "sshd_config")], stderr=log
            )
            check_port(endpoint)
            assert invoke("run", "lab", "true").returncode == 0
            print("disconnect and explicit pinned reconnect: passed")
        finally:
            stop(server)
