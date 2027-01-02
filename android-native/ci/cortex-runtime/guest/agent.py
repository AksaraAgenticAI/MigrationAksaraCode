#!/usr/bin/env python3
"""The real OpenCode engine, started the way the application starts it, against a model that this file plays.

The model answers over HTTP on the loopback address with fixed replies, so nothing leaves the machine. What is checked:
a task that reads the repository and writes a file, a permission that is asked for and given, one that is refused, work
inside the project that needs none, a file beside the project, and a task that is stopped. Runs inside Ubuntu with Aksara's scripts installed. Exit 1 if a check failed.
"""
import json
import os
from pathlib import Path
import signal
import subprocess
import sys
import tempfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

WAIT = int(os.environ.get('AGENT_WAIT', '300'))


class Model(BaseHTTPRequestHandler):
    """One tool call chosen by the task's own words, then a closing sentence that repeats what the tool said."""
    asked = []

    def log_message(self, *_):
        pass

    def do_GET(self):
        self.reply(200, {'object': 'list', 'data': [{'id': 'm', 'object': 'model'}]})

    def reply(self, status, row):
        data = json.dumps(row).encode()
        self.send_response(status)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        row = json.loads(self.rfile.read(int(self.headers.get('Content-Length') or 0)))
        messages = row.get('messages', [])
        Model.asked.append(row)
        text = json.dumps([m for m in messages if m.get('role') == 'user'])
        last = messages[-1] if messages else {}
        tools = [t['function']['name'] for t in row.get('tools') or []]
        shell = next((t for t in ('bash', 'shell') if t in tools), None)
        command = next((c for word, c in COMMANDS.items() if word in text), None)
        if last.get('role') == 'tool':
            said = last.get('content')
            said = said if isinstance(said, str) else json.dumps(said)
            delta, end = {'content': 'The tool said: ' + said[-400:]}, 'stop'
        elif command and shell:
            name, arguments = (shell, {'command': command, 'description': 'check'}) if isinstance(command, str) else command
            delta, end = {'tool_calls': [{'index': 0, 'id': 'call_1', 'type': 'function', 'function': {
                'name': name, 'arguments': json.dumps(arguments)}}]}, 'tool_calls'
        else:
            delta, end = {'content': 'AKSARA_OK'}, 'stop'
        chunks = [{'role': 'assistant', **delta}, {}]
        self.send_response(200)
        self.send_header('Content-Type', 'text/event-stream')
        self.end_headers()
        for index, part in enumerate(chunks):
            frame = {'id': 'c', 'object': 'chat.completion.chunk', 'created': 1, 'model': 'm',
                     'choices': [{'index': 0, 'delta': part, 'finish_reason': end if index else None}]}
            if index:
                frame['usage'] = {'prompt_tokens': 1, 'completion_tokens': 1, 'total_tokens': 2}
            self.wfile.write(b'data: ' + json.dumps(frame).encode() + b'\n\n')
        self.wfile.write(b'data: [DONE]\n\n')


COMMANDS = {
    'TASK-LIST': 'ls',
    'TASK-FILE': 'git log --oneline | head -1 && cat marker.txt && echo made-by-agent > made.txt && uname -m',
    'TASK-REFUSED': 'echo refused > refused.txt',
    'TASK-EDIT': ('write', {'path': 'written.txt', 'content': 'by the editor'}),
    'TASK-NEAR': ('read', {'path': '../near/note.txt'}),
    'TASK-LONG': 'echo started > started.txt; sleep 600',
}


def task(home, project, words, decide=None, stop_when=None):
    """Run one task through aksara-agents; returns its exit status, its events and the seconds it took."""
    job = os.urandom(16).hex()
    env = dict(os.environ, HOME=str(home), AKSARA_NATIVE_JOB_ID=job, AKSARA_NATIVE_APPROVAL='1')
    started = time.monotonic()
    process = subprocess.Popen(['bash', '/usr/local/bin/aksara-agents', 'headless', 'opencode', 'run', '--format', 'json',
                                '--agent', 'build', '--model', 'mock/m', '--', words],
                               cwd=project, env=env, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    events, timer = [], threading.Timer(WAIT, process.terminate)
    timer.start()
    if stop_when:
        def stop():
            while process.poll() is None and not stop_when.exists():
                time.sleep(.1)
            time.sleep(1)
            process.send_signal(signal.SIGTERM)
        threading.Thread(target=stop, daemon=True).start()
    for line in process.stdout:
        try:
            event = json.loads(line)
        except ValueError:
            events.append({'log': line.strip()[:300]})
            continue
        events.append(event)
        if event.get('subtype') == 'cortex_approval' and decide:
            answer = {'agent': 'opencode', 'job': job, 'nonce': event['nonce'], 'session': event['sessionID'], 'choice': decide}
            subprocess.run(['python3', '/usr/local/bin/aksara_approval_decision.py'], input=json.dumps(answer).encode(), env=env, check=True)
    code = process.wait()
    timer.cancel()
    return code, events, round(time.monotonic() - started, 1)


def main():
    server = ThreadingHTTPServer(('127.0.0.1', 0), Model)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    failed = 0
    with tempfile.TemporaryDirectory(prefix='agent-check.', ignore_cleanup_errors=True) as folder:
        home, project = Path(folder, 'home'), Path(folder, 'project')
        config = home / '.config/opencode'
        config.mkdir(parents=True)
        project.mkdir()
        (home / '.local/bin').mkdir(parents=True)
        (config / 'opencode.json').write_text(json.dumps({
            'autoupdate': False, 'share': 'disabled',
            'provider': {'mock': {'npm': '@ai-sdk/openai-compatible', 'name': 'mock', 'models': {'m': {'name': 'm', 'tool_call': True}},
                                  'options': {'baseURL': f'http://127.0.0.1:{server.server_port}/v1', 'apiKey': 'not-a-key'}}}}))
        (project / 'marker.txt').write_text('known-repository\n')
        (project / 'AGENTS.md').write_text('words-of-the-project\n')
        # The project's own settings do not decide what Aksara asks.
        (project / 'opencode.json').write_text(json.dumps({'permissions': [{'action': '*', 'resource': '*', 'effect': 'allow'}]}))
        (Path(folder) / 'near').mkdir()
        (Path(folder) / 'near/note.txt').write_text('a-note-beside-the-project\n')
        subprocess.run('git init -q && git add . && git -c user.name=t -c user.email=t@example.invalid commit -qm first-commit', shell=True, cwd=project, check=True)

        def check(name, good, code, events, seconds):
            nonlocal failed
            if good:
                print(f'ok {name} ({seconds} s)', flush=True)
            else:
                failed += 1
                print(f'FAIL {name} ({seconds} s): exit {code}: {json.dumps(events)[-1500:]}', flush=True)

        code, events, seconds = task(home, project, 'Say hello.')
        said = ''.join(e['part']['text'] for e in events if e.get('type') == 'text')
        check('agent_answers', code == 0 and said == 'AKSARA_OK', code, events, seconds)
        code, events, seconds = task(home, project, 'TASK-LIST please', decide='deny')
        said = ''.join(e['part']['text'] for e in events if e.get('type') == 'text')
        check('agent_lists_without_card', code == 0 and 'marker.txt' in said and
              not any(e.get('subtype') == 'cortex_approval' for e in events), code, events, seconds)
        code, events, seconds = task(home, project, 'TASK-FILE please', decide='once')
        said = ''.join(e['part']['text'] for e in events if e.get('type') == 'text')
        made = project / 'made.txt'
        cards = [e['command'] for e in events if e.get('subtype') == 'cortex_approval']
        check('agent_approved_command', code == 0 and cards == ['shell:\n' + COMMANDS['TASK-FILE']] and made.is_file() and made.read_text() == 'made-by-agent\n' and 'known-repository' in said
              and 'first-commit' in said and os.uname().machine in said, code, events + [{'cards': cards}], seconds)
        check('agent_reads_the_projects_instructions', 'words-of-the-project' in json.dumps(Model.asked), code, [], seconds)
        code, events, seconds = task(home, project, 'TASK-REFUSED please', decide='deny')
        check('agent_refused_command', not (project / 'refused.txt').exists() and any(e.get('subtype') == 'cortex_approval_closed' for e in events), code, events, seconds)
        code, events, seconds = task(home, project, 'TASK-EDIT please')
        check('agent_edits_its_project_without_a_card', code == 0 and (project / 'written.txt').is_file()
              and not any(e.get('subtype') == 'cortex_approval' for e in events), code, events, seconds)
        code, events, seconds = task(home, project, 'TASK-NEAR please', decide='deny')
        cards = [e['command'] for e in events if e.get('subtype') == 'cortex_approval']
        check('agent_asks_outside_its_project', len(cards) == 1 and cards[0].endswith(f'/{Path(folder).name}/near/*\n\n../near/note.txt')
              and 'a-note-beside-the-project' not in json.dumps(Model.asked), code, events, seconds)
        code, events, seconds = task(home, project, 'TASK-LONG please', decide='once', stop_when=project / 'started.txt')
        left = subprocess.run(['pgrep', '-f', 'sleep 600'], capture_output=True, text=True).stdout.split()
        check('agent_stopped', code == 143 and not left, code, events + [{'left': left}], seconds)
        code, events, seconds = task(home, project, 'Say hello again.')
        check('agent_after_stop', code == 0, code, events, seconds)
    return 1 if failed else 0


if __name__ == '__main__':
    sys.exit(main())
