import unittest

from check_dex_linkage import breaks


class LinkageTest(unittest.TestCase):
    def test_a_member_the_shared_library_lost_is_reported(self):
        chip = ("m", "Landroidx/compose/material3/ChipKt;", "FilterChip-Qi0uq5o()V")
        self.assertEqual(breaks({chip: {"Lcom/aryan/reader/Home;->show"}}), {chip: {"Lcom/aryan/reader/Home;->show"}})

    def test_an_optional_part_is_not(self):
        self.assertEqual(breaks({("class", "Lorg/tukaani/xz/XZ;", "decode()V"): {"Lx;->y"}}), {})


if __name__ == "__main__":
    unittest.main()
