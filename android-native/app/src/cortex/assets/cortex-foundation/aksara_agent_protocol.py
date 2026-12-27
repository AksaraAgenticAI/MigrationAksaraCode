"""Official OpenCode JSON completion evidence, shared by CLI and acceptance probes.

No banners, process existence, empty turns or intermediate tool steps prove inference.
This module never reads or writes provider credentials.
"""
import json
import re

CHALLENGE = 'Reply only with AKSARA_OK. Do not use tools.'


class VerificationStream:
    def __init__(self, agent):
        if agent != 'opencode':
            raise ValueError('unknown agent')
        self.agent = agent
        self.answer = ''
        self.failed = False
        self.step = ''
        self.events = 0
        self.session = ''
        self.tools = []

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
            state=part.get('state');state=state if isinstance(state,dict) else {}
            inputs=state.get('input');inputs=inputs if isinstance(inputs,dict) else {}
            meta=state.get('metadata');meta=meta if isinstance(meta,dict) else {}
            code=meta.get('exitCode',meta.get('exit'))
            call=part.get('callID') or part.get('id')
            row={'tool':part.get('tool'),'engine_id':call,
                'status':state.get('status'),'command':inputs.get('command'),
                'exit_code':code if type(code) is int else None}
            # A call is reported when it starts and when it ends: one receipt, holding its latest state.
            known=next((x for x in self.tools if call and x['engine_id']==call),None)
            if known is None:self.tools.append(row)
            else:known.update({k:v for k,v in row.items() if v is not None})
        if kind == 'error':
            self.failed = True
            self.events += 1
        elif kind == 'text':
            text = part.get('text')
            if isinstance(text, str):
                self.answer += text
                self.events += 1
        elif kind == 'step_finish':
            self.step = part.get('reason', '')
            if self.step in ('error', 'length', 'content-filter'):
                self.failed = True
            self.events += 1
        if len(self.answer) > 65536:
            # A long answer is shortened; the task that wrote it is still done.
            self.answer = self.answer[:65536]

    def completed(self, exit_code):
        # A model may finish its tool calls without a closing sentence; one that did nothing proves nothing.
        if exit_code != 0 or self.failed or not (self.answer.strip() or any(x['status'] == 'completed' for x in self.tools)):
            return False
        return self.step == 'stop'

    def verified(self,exit_code):
        return self.completed(exit_code) and self.answer.strip()=='AKSARA_OK'
