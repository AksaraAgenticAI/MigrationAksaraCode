import unittest
from render_embedded_native_bom import components, stale

ROWS = [
    {"inside": "firestack (Go)", "module": "golang.org/x/net", "version": "v0.56.0", "licence": "BSD-3-Clause", "source": "https://example.org/net"},
    {"inside": "Concat (Rust)", "module": "adler2", "version": "2.0.1", "licence": "MIT", "source": "https://example.org/adler2"},
]


class EmbeddedNativeBom(unittest.TestCase):
    def test_each_module_has_the_address_of_its_ecosystem(self):
        self.assertEqual([c["purl"] for c in components(ROWS + ROWS)], ["pkg:golang/golang.org/x/net@v0.56.0", "pkg:cargo/adler2@2.0.1"])

    def test_a_crate_that_left_the_lock_is_reported(self):
        lock = '[[package]]\nname = "adler2"\nversion = "%s"\n'
        self.assertEqual(stale(ROWS, lock % "2.0.1"), [])
        self.assertEqual(stale(ROWS, lock % "2.0.2"), [("adler2", "2.0.1")])


if __name__ == "__main__":
    unittest.main()
