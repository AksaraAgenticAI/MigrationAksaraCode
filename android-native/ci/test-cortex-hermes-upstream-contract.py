"""Exercise the pinned upstream verdict function, not a locally invented implementation."""
import ast
import importlib.util
from pathlib import Path
import sys
import types
from unittest.mock import patch

source=Path(sys.argv[1]).read_text()
node=next(n for n in ast.parse(source).body if isinstance(n,ast.FunctionDef) and n.name=='_print_verified_update_completion')
upstream=types.ModuleType('hermes_cli.update_cmd')
upstream._post_update_sqlite_runtime_status=lambda: (True,types.SimpleNamespace(sqlite_version_string='fixture'))
output=[]
scope={'_print_update_completion':output.append,
       '_sqlite_partial_completion_lines':lambda version:['unsafe SQLite'],
       'logger':types.SimpleNamespace(debug=lambda *args:None)}
with patch.dict(sys.modules,{'hermes_cli':types.ModuleType('hermes_cli'),'hermes_cli.update_cmd':upstream}):
    exec(compile(ast.Module(body=[node],type_ignores=[]),'pinned-upstream','exec'),scope)
    verify=scope['_print_verified_update_completion']
    assert verify('Native core completion') is False
    path=Path(__file__).resolve().parents[1]/'app/src/cortex/assets/cortex-foundation/aksara-hermes-diagnose.py'
    spec=importlib.util.spec_from_file_location('diagnose',path)
    module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
    calls=[n for n in ast.walk(ast.parse(module.COMPLETE_NATIVE)) if isinstance(n,ast.Call) and isinstance(n.func,ast.Name) and n.func.id=='complete_source_checkout']
    assert len(calls)==1
    message=next(ast.literal_eval(k.value) for k in calls[0].keywords if k.arg=='completion_message')
    assert verify(message) is True
    upstream._post_update_sqlite_runtime_status=lambda: (False,types.SimpleNamespace(sqlite_version_string='fixture'))
    assert verify(message) is False
print('PASS: exact pinned upstream completion verdict rejects old message and unsafe SQLite, accepts corrected message on healthy runtime')
