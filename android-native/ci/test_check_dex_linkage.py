import unittest

from check_dex_linkage import breaks


class LinkageTest(unittest.TestCase):
    def test_a_member_the_shared_library_lost_is_reported(self):
        chip = ("m", "Landroidx/compose/material3/ChipKt;", "FilterChip-Qi0uq5o()V")
        self.assertEqual(breaks({chip: {"Lcom/mochyy/mochymusic/Home;->show"}}), {chip: {"Lcom/mochyy/mochymusic/Home;->show"}})

    def test_an_optional_part_is_not(self):
        self.assertEqual(breaks({("class", "Lorg/tukaani/xz/XZ;", "decode()V"): {"Lx;->y"}}), {})

    def test_a_class_nobody_uses_is_excused_but_its_missing_target_is_not(self):
        source = ("class", "Landroidx/paging/PositionalDataSource;", "<init>()V")
        room = "Landroidx/room/paging/LimitOffsetDataSource;-><init>"
        self.assertEqual(breaks({source: {room}}), {})
        self.assertEqual(breaks({source: {room, "Lmy/Screen;->show"}}), {source: {"Lmy/Screen;->show"}})


if __name__ == "__main__":
    unittest.main()
