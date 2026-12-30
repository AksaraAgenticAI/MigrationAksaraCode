"""Host-negative regression tests for actual aapt2-style packaged manifest policy."""
import importlib.util
import json
import sys
import unittest
from pathlib import Path

spec=importlib.util.spec_from_file_location("check_release_manifest",Path(__file__).with_name("check_release_manifest.py"))
mod=importlib.util.module_from_spec(spec)
sys.modules[spec.name]=mod
spec.loader.exec_module(mod)
POLICY=json.loads(mod.POLICY.read_text())

def fixture():
    root=mod.Node("manifest",{"package":POLICY["applicationId"]})
    for name,(max_sdk,_) in POLICY["permissions"].items():
        attrs={"name":name}
        if max_sdk is not None: attrs["maxSdkVersion"]=str(max_sdk)
        root.children.append(mod.Node("uses-permission",attrs))
    root.children.append(mod.Node("permission",{"name":"io.renaissance.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION","protectionLevel":"0x00000002"}))
    app=mod.Node("application",{"allowBackup":"false","usesCleartextTraffic":"false"})
    root.children.append(app)
    for key,(permission,_) in POLICY["exports"].items():
        kind,name=key.split(":",1)
        attrs={"name":name,"exported":"true"}
        if permission is not None:attrs["permission"]=permission
        app.children.append(mod.Node(kind,attrs))
    app.children.append(mod.Node("service",{"name":"my.aksara.Internal","exported":"false"}))
    return root, app

def dump(node, indent=2):
    # Reproduce Android aapt2's indentation, qualified attributes and line metadata.
    lines=[" "*indent+"E: "+node.name+" (line=1)"]
    for k,v in node.attrs.items():
        attr=k if k=="package" else "http://schemas.android.com/apk/res/android:"+k+"(0x01010003)"
        lines.append(" "*(indent+2)+"A: "+attr+"="+('"'+v+'" (Raw: "'+v+'")' if v not in ("true","false") and not v.startswith("0x") and not v.isdigit() else v))
    for child in node.children:lines.extend(dump(child,indent+4))
    return lines

class ManifestPolicyTests(unittest.TestCase):
    def test_exact_baseline_and_real_tree_shape(self):
        root,_=fixture()
        parsed=mod.parse_tree("N: android=http://schemas.android.com/apk/res/android (line=2)\n"+"\n".join(dump(root)))
        self.assertEqual([],mod.validate(parsed,POLICY))
        self.assertEqual(root,parsed)

    def test_new_privileges_and_maxsdk_drift_rejected(self):
        root,_=fixture()
        root.children.append(mod.Node("uses-permission",{"name":"android.permission.READ_SMS"}))
        self.assertTrue(any("Permission policy drift" in e for e in mod.validate(root,POLICY)))
        root,_=fixture()
        next(n for n in root.children if n.attrs.get("name")=="android.permission.READ_EXTERNAL_STORAGE").attrs.pop("maxSdkVersion")
        self.assertTrue(any("Permission policy drift" in e for e in mod.validate(root,POLICY)))

    def test_export_binding_debug_and_implicit_changes_rejected(self):
        root,app=fixture()
        app.children[0].attrs["permission"]="other.permission"
        app.children[-1].attrs["exported"]="true"
        app.attrs["debuggable"]="true"
        errors=mod.validate(root,POLICY)
        self.assertTrue(any("Export policy drift" in e for e in errors))
        self.assertTrue(any("debuggable" in e for e in errors))
        root,app=fixture();app.children[-1].attrs.pop("exported")
        self.assertTrue(any("Explicit exported" in e for e in mod.validate(root,POLICY)))

    def test_hidden_accessibility_and_generated_permission_downgrade_rejected(self):
        root,app=fixture()
        app.children[-1].attrs["permission"]="android.permission.BIND_ACCESSIBILITY_SERVICE"
        generated=next(n for n in root.children if n.name=="permission")
        generated.attrs["protectionLevel"]="1"
        errors=mod.validate(root,POLICY)
        self.assertTrue(any("device automation" in e for e in errors))
        self.assertTrue(any("signature-protected" in e for e in errors))

    def test_backup_or_cleartext_override_rejected(self):
        root,app=fixture()
        app.attrs.update(allowBackup="true",networkSecurityConfig="@0x123")
        errors=mod.validate(root,POLICY)
        self.assertTrue(any("backup" in e for e in errors))
        self.assertTrue(any("network security" in e for e in errors))
