import importlib.util
import pathlib
import unittest
from unittest.mock import patch

FILE = pathlib.Path(__file__).resolve().parents[1] / "android-native/app/src/cortex/assets/cortex-foundation/aksara_hermes_auto_free.py"
spec = importlib.util.spec_from_file_location("router", FILE)
router = importlib.util.module_from_spec(spec)
spec.loader.exec_module(router)

class PersonalRouteTests(unittest.TestCase):
    def test_default_route_unchanged(self):
        self.assertEqual(router.Router("local").candidates(), list(router.ROUTES))

    def test_personal_route_cannot_fallback(self):
        profile = router.PersonalRoute("openrouter", "openrouter/free", "test-key-123")
        instance = router.Router("local", personal=profile)
        self.assertEqual(instance.candidates(), ["openrouter"])
        instance.failed("openrouter", 60)
        self.assertEqual(instance.candidates(), [])
        self.assertNotIn("test-key-123", repr(profile))

    def test_reject_endpoint_injection(self):
        with self.assertRaises(ValueError):
            router.PersonalRoute("https://evil.example", "m", "test-key-123")

    def test_explicit_bearer(self):
        with patch.object(router.OPENER, "open") as open_request:
            router.request("https://api.openai.com/v1/chat/completions", {"model":"m"}, bearer="test-key-123")
            req = open_request.call_args.args[0]
            self.assertEqual(req.get_header("Authorization"), "Bearer test-key-123")

if __name__ == "__main__":
    unittest.main()
