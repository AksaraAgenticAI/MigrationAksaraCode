"""Official agent JSON completion evidence, shared by CLI and acceptance probes.

No banners, process existence, empty turns or intermediate tool steps prove inference.
This module never reads or writes provider credentials.
"""
import json
import re

CHALLENGE = 'Reply only with AKSARA_OK. Do not use tools.'


class VerificationStream:
    def __init__(self, agent):
        if agent not in ('opencode', 'hermes'):
            raise ValueError('unknown agent')
        self.agent = agent
        self.answer = ''
        self.failed = False
        self.terminal = False
        self.step = ''
        self.final_code = None
        self.events = 0
        self.session = ''
        self.tools = []
        self._active = {}
        self._ambiguous = set()

    def accept(self, line):
        try:
            event = json.loads(line)
        except (ValueError, TypeError):
            return
        if not isinstance(event, dict):
            return
        part=event.get('part')
        part=part if isinstance(part,dict) else {}
        session=event.get('session_id') or event.get('sessionID') or part.get('sessionID')
        if isinstance(session,str) and re.fullmatch(r'[A-Za-z0-9_.:-]{1,160}',session):self.session=session
        kind = event.get('type')
        if kind=='tool_use':
            self.events += 1
            if self.agent=='opencode':
                state=part.get('state');state=state if isinstance(state,dict) else {}
                inputs=state.get('input');inputs=inputs if isinstance(inputs,dict) else {}
                meta=state.get('metadata');meta=meta if isinstance(meta,dict) else {}
                code=meta.get('exitCode',meta.get('exit'))
                self.tools.append({'tool':part.get('tool'),'engine_id':part.get('id'),
                    'status':state.get('status'),'command':inputs.get('command'),
                    'exit_code':code if type(code) is int else None})
            else:
                inputs=event.get('input');inputs=inputs if isinstance(inputs,dict) else {}
                name=event.get('name') if isinstance(event.get('name'),str) else ''
                call_id=event.get('tool_call_id') if isinstance(event.get('tool_call_id'),str) else None
                item={'tool':name,'engine_id':call_id,'status':'started',
                      'command':inputs.get('command'),'exit_code':None}
                self.tools.append(item)
                key=item['engine_id'] or item['tool']
                self._active.setdefault(key,[]).append(item)
                if len(self._active[key])>1:self._ambiguous.add(key)
        elif kind=='tool_result' and self.agent=='hermes':
            self.events += 1
            key=event.get('tool_call_id') or event.get('name')
            if not isinstance(key,str):return
            waiting=self._active.get(key,[])
            # Do not guess which overlapping same-name call produced a result without IDs.
            if key in self._ambiguous:
                if waiting:waiting.pop()
                if not waiting:self._ambiguous.discard(key)
            elif len(waiting)==1:
                item=waiting.pop();item['status']='error' if event.get('is_error') else 'returned'
                try: output=json.loads(event.get('output',''))
                except (ValueError,TypeError):output=None
                if isinstance(output,dict) and type(output.get('exit_code')) is int:item['exit_code']=output['exit_code']
        if kind == 'error':
            self.failed = True
            self.events += 1
        elif kind == 'text':
            part = event.get('part')
            text = event.get('text') if self.agent == 'hermes' else part.get('text') if isinstance(part, dict) else None
            if isinstance(text, str):
                self.answer += text
                self.events += 1
        elif kind == 'step_finish' and self.agent == 'opencode':
            part = event.get('part')
            self.step = part.get('reason', '') if isinstance(part, dict) else ''
            if self.step in ('error', 'length', 'content-filter'):
                self.failed = True
            self.events += 1
        elif kind == 'result' and self.agent == 'hermes':
            code = event.get('exit_code')
            # bool is a Python int subclass; it is not a protocol exit code.
            if type(code) is not int or code != 0:
                self.failed = True
            self.final_code = code
            self.answer = event.get('text') if isinstance(event.get('text'), str) else ''
            self.terminal = True
            self.events += 1
        if len(self.answer) > 65536:
            self.failed = True
            self.answer = self.answer[:65536]

    def completed(self, exit_code):
        if exit_code != 0 or self.failed or not self.answer.strip():
            return False
        return self.terminal and self.final_code == 0 if self.agent == 'hermes' else self.step == 'stop'

    def verified(self,exit_code):
        return self.completed(exit_code) and self.answer.strip()=='AKSARA_OK'
