#!/usr/bin/env python3
"""Check actual packaged Aksara production release manifest, including dependency merges.

New privileges/exports require a deliberately reviewed policy entry and reason.
This is not a malware, Play Protect, or permission-grant verdict.
"""
import argparse
import json
import os
import re
import subprocess
from dataclasses import dataclass, field
from pathlib import Path

POLICY = Path(__file__).with_name("andromeda-manifest-policy.json")
ELEMENT = re.compile(r"^(\s*)E: ([\w:-]+)(?: \(line=\d+\))?\s*$")
ATTRIBUTE = re.compile(r"^\s*A: (?:https?://schemas.android.com/apk/res/android:)?([\w:-]+)(?:\(0x[0-9a-fA-F]+\))?=(.*)$")
COMPONENTS = {"activity", "activity-alias", "service", "receiver", "provider"}
BLOCKED_BINDINGS = {"android.permission.BIND_ACCESSIBILITY_SERVICE", "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"}

@dataclass
class Node:
    name: str
    attrs: dict = field(default_factory=dict)
    children: list = field(default_factory=list)

def decode_value(raw):
    return raw.split(" (Raw:", 1)[0].strip().strip('"')

def parse_tree(text):
    stack = []
    root = None
    for line in text.splitlines():
        match = ELEMENT.match(line)
        if match:
            indent = len(match[1])
            while stack and stack[-1][0] >= indent:
                stack.pop()
            node = Node(match[2])
            if stack:
                stack[-1][1].children.append(node)
            elif root is not None:
                raise ValueError("Multiple XML roots")
            else:
                root = node
            stack.append((indent, node))
        else:
            attr = ATTRIBUTE.match(line)
            if attr and stack:
                attrs = stack[-1][1].attrs
                if attr[1] in attrs:
                    raise ValueError("Duplicate manifest attribute")
                attrs[attr[1]] = decode_value(attr[2])
    if root is None or root.name != "manifest":
        raise ValueError("Expected aapt2 manifest tree")
    return root

def integer(value):
    if value is None:
        return None
    # aapt2 emits decimal or a hex value; tolerate an explicit type prefix.
    return int(value.rsplit(")",1)[-1].strip(), 0)

def validate(root, policy):
    errors = []
    require = lambda condition,message: errors.append(message) if not condition else None
    require(root.attrs.get("package") == policy["applicationId"], "Wrong release application ID")
    permissions = {}
    for child in root.children:
        if child.name in {"uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m"}:
            name = child.attrs.get("name")
            require(name is not None and name not in permissions, "Missing or duplicate permission " + str(name))
            permissions[name] = integer(child.attrs.get("maxSdkVersion"))
    expected_perms = {k:v[0] for k,v in policy["permissions"].items()}
    require(permissions == expected_perms,
        "Permission policy drift; added/changed: " + repr({k:v for k,v in permissions.items() if expected_perms.get(k,object())!=v}) +
        "; missing: " + repr(sorted(set(expected_perms)-set(permissions))))
    generated = [n for n in root.children if n.name=="permission" and n.attrs.get("name")==policy["applicationId"]+".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"]
    require(len(generated)==1 and integer(generated[0].attrs.get("protectionLevel"))==2,
        "Internal dynamic receiver permission must remain signature-protected")

    apps = [c for c in root.children if c.name=="application"]
    require(len(apps)==1,"Missing or duplicate application")
    if len(apps)!=1:
        return errors
    app = apps[0]
    require(app.attrs.get("allowBackup")=="false","Application backup must remain disabled")
    require(app.attrs.get("usesCleartextTraffic")=="false","Application cleartext transport must remain disabled")
    require(app.attrs.get("networkSecurityConfig") is None,"Review newly supplied network security configuration")
    require(app.attrs.get("debuggable","false")=="false" and app.attrs.get("testOnly","false")=="false","Release must not be debuggable or test-only")
    exports = {}
    seen = set()
    for component in app.children:
        if component.name not in COMPONENTS:
            continue
        name = component.attrs.get("name","")
        if name.startswith("."):
            name=policy["applicationId"]+name
        elif "." not in name and name:
            name=policy["applicationId"]+"."+name
        key = component.name+":"+name
        require(bool(name) and key not in seen,"Missing or duplicate component "+key)
        seen.add(key)
        status=component.attrs.get("exported")
        require(status in {"true","false"},"Explicit exported boundary required: "+key)
        binding = component.attrs.get("permission")
        require(binding not in BLOCKED_BINDINGS,"Aksara production does not include device automation/notification capture: "+key)
        if status=="true":
            exports[key]=binding
            if component.name=="provider":
                require(component.attrs.get("readPermission") is None and component.attrs.get("writePermission") is None,
                    "Review changed provider permission: "+key)
    expected_exports={k:v[0] for k,v in policy["exports"].items()}
    require(exports==expected_exports,
        "Export policy drift; added/changed: "+repr({k:v for k,v in exports.items() if expected_exports.get(k,object())!=v})+
        "; missing: "+repr(sorted(set(expected_exports)-set(exports))))
    for category in ("permissions","exports"):
        require(all(isinstance(row,list) and len(row)==2 and isinstance(row[1],str) and row[1].strip() for row in policy[category].values()),
            "Every policy entry must have a documented feature owner")
    return errors

def aapt2_path():
    home=Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "")
    for version in ("37.0.0","36.0.0","35.0.0"):
        path=home/"build-tools"/version/"aapt2"
        if path.is_file():
            return str(path)
    raise RuntimeError("Android SDK aapt2 is required")

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk",type=Path)
    parser.add_argument("--aapt2")
    args=parser.parse_args()
    policy=json.loads(POLICY.read_text())
    tree=subprocess.check_output([args.aapt2 or aapt2_path(),"dump","xmltree","--file","AndroidManifest.xml",str(args.apk)],text=True)
    errors=validate(parse_tree(tree),policy)
    if errors:
        for error in errors:
            print("::error::"+error)
        raise SystemExit(1)
    print(f"Aksara production packaged manifest policy PASS: {len(policy['permissions'])} permission rows, {len(policy['exports'])} exported components; all other components explicitly non-exported.")

if __name__=="__main__":
    main()
