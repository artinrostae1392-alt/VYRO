import importlib.util
from pathlib import Path
import unittest

MODULE_PATH = Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "assets" / "gorgag_game.py"
SPEC = importlib.util.spec_from_file_location("gorgag_game", MODULE_PATH)
game = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(game)


class GorgagEngineTests(unittest.TestCase):
    def test_role_deck_keeps_player_count_and_wolf_limit(self):
        for count in range(game.MIN_PLAYERS, game.MAX_PLAYERS + 1):
            deck = game._role_deck(count, "normal")
            self.assertEqual(len(deck), count)
            wolves = sum(role in game.WOLF_ROLES for role in deck)
            expected = 1 if count <= 7 else (2 if count <= 11 else 3)
            self.assertEqual(wolves, expected)

    def test_role_settings_filter_special_roles(self):
        deck = game._role_deck(10, "normal", enabled_roles=["پیشگو بره"])
        special = [role for role in deck if role not in game.WOLF_ROLES and role != "بره ساده"]
        self.assertTrue(special)
        self.assertEqual(set(special), {"پیشگو بره"})

    def test_one_use_night_roles_stop_requesting_actions_after_use(self):
        cases = [
            ("نجاتگر بره", "rescue"),
            ("پیشگوی تازه‌کار", "apprentice_check"),
            ("پژوهشگر بره", "research"),
            ("خواب‌بان بره", "sleep"),
        ]
        for role, marker in cases:
            player = {"role": role, "used": []}
            self.assertTrue(game._night_action_required(player), role)
            player["used"].append(marker)
            self.assertFalse(game._night_action_required(player), role)

    def test_reverse_seer_is_a_night_role(self):
        self.assertTrue(game._night_action_required({"role": "پیشگوی وارونه", "used": []}))

    def test_wolf_appearing_villager_is_not_wolf_team(self):
        role = "گرگ‌نمای بره"
        self.assertIn(role, game.WOLF_APPEAR_ROLES)
        self.assertNotIn(role, game.WOLF_ROLES)

    def test_eliminated_player_cannot_submit_old_vote_button(self):
        player = {"chat": "dead", "role": "بره ساده", "alive": False}
        target = {"chat": "alive", "role": "بره ساده", "alive": True}
        room = {"status": "playing", "phase": "vote", "players": [player, target]}
        result = game._apply_action({}, room, player, target)
        self.assertIn("حذف‌شده", result)
        self.assertFalse(player.get("vote"))

    def test_pacifist_prevents_vote_elimination(self):
        players = [
            {"chat": "wolf", "role": "گورگ", "alive": True, "vote": "v1", "used": []},
            {"chat": "v1", "role": "بره ساده", "alive": True, "vote": "wolf", "used": []},
            {"chat": "v2", "role": "صلح‌جوی بره", "alive": True, "vote": "wolf", "used": ["pacifist"]},
            {"chat": "v3", "role": "بره ساده", "alive": True, "vote": "wolf", "used": []},
            {"chat": "v4", "role": "بره ساده", "alive": True, "vote": "wolf", "used": []},
        ]
        room = {
            "status": "playing", "phase": "vote", "round": 1, "group": "group",
            "players": players, "pacifist_active": True, "settings": {},
        }
        original_send = game._send
        original_begin_night = game._begin_night
        try:
            game._send = lambda *_args, **_kwargs: None
            game._begin_night = lambda current: current.update({"phase": "night"})
            game._day_resolve(room, {"rooms": {}})
        finally:
            game._send = original_send
            game._begin_night = original_begin_night
        self.assertTrue(all(player["alive"] for player in players))
        self.assertEqual(room["phase"], "night")
        self.assertNotIn("pacifist_active", room)

    def test_fool_and_doppelganger_are_night_roles_until_used(self):
        self.assertTrue(game._night_action_required({"role": "احمق بره", "used": []}))
        twin = {"role": "همزاد بره", "used": [], "model_chat": ""}
        self.assertTrue(game._night_action_required(twin))
        twin["model_chat"] = "chosen-player"
        self.assertFalse(game._night_action_required(twin))

    def test_doppelganger_inherits_model_role_when_model_is_eliminated(self):
        model = {"chat": "model", "role": "کارآگاه بره", "alive": True}
        twin = {"chat": "twin", "role": "همزاد بره", "alive": True, "model_chat": "model"}
        original_send = game._send
        try:
            game._send = lambda *_args, **_kwargs: None
            game._eliminate({"players": [model, twin]}, model)
        finally:
            game._send = original_send
        self.assertFalse(model["alive"])
        self.assertEqual(twin["role"], "کارآگاه بره")
        self.assertTrue(twin["alive"])

    def test_traitor_joins_wolves_after_last_wolf_is_eliminated(self):
        wolf = {"chat": "wolf", "role": "گورگ", "alive": True}
        traitor = {"chat": "traitor", "role": "خائن بره", "alive": True}
        original_send = game._send
        try:
            game._send = lambda *_args, **_kwargs: None
            game._eliminate({"players": [wolf, traitor]}, wolf)
        finally:
            game._send = original_send
        self.assertEqual(traitor["role"], "گورگ")

    def test_elder_survives_first_unprotected_night_attack(self):
        players = [
            {"chat": "wolf", "role": "گورگ", "alive": True, "action": "elder"},
            {"chat": "elder", "role": "دانای پیر", "alive": True, "action": "", "used": []},
            {"chat": "v1", "role": "بره ساده", "alive": True, "action": ""},
            {"chat": "v2", "role": "بره ساده", "alive": True, "action": ""},
            {"chat": "v3", "role": "بره ساده", "alive": True, "action": ""},
        ]
        room = {
            "status": "playing", "phase": "night", "round": 1, "group": "group",
            "players": players, "settings": {},
        }
        original_send = game._send
        original_begin_day = game._begin_day
        try:
            game._send = lambda *_args, **_kwargs: None
            game._begin_day = lambda current: current.update({"phase": "day"})
            game._night_resolve(room, {"rooms": {}})
        finally:
            game._send = original_send
            game._begin_day = original_begin_day
        self.assertTrue(players[1]["alive"])
        self.assertIn("elder_save", players[1]["used"])

    def test_cursed_player_joins_wolves_when_targeted_at_night(self):
        players = [
            {"chat": "wolf", "role": "گورگ", "alive": True, "action": "cursed"},
            {"chat": "cursed", "role": "نفرین‌شده بره", "alive": True, "action": ""},
            {"chat": "v1", "role": "بره ساده", "alive": True, "action": ""},
            {"chat": "v2", "role": "بره ساده", "alive": True, "action": ""},
            {"chat": "v3", "role": "بره ساده", "alive": True, "action": ""},
        ]
        room = {
            "status": "playing", "phase": "night", "round": 1, "group": "group",
            "players": players, "settings": {},
        }
        original_send = game._send
        original_begin_day = game._begin_day
        try:
            game._send = lambda *_args, **_kwargs: None
            game._begin_day = lambda current: current.update({"phase": "day"})
            game._night_resolve(room, {"rooms": {}})
        finally:
            game._send = original_send
            game._begin_day = original_begin_day
        self.assertTrue(players[1]["alive"])
        self.assertEqual(players[1]["role"], "گورگ")

    def test_sleepkeeper_cancels_night_resolution(self):
        players = [
            {"chat": "wolf", "role": "گورگ", "alive": True, "action": "v1"},
            {"chat": "v1", "role": "بره ساده", "alive": True, "action": ""},
            {"chat": "v2", "role": "خواب‌بان بره", "alive": True, "action": "__PASS__", "used": ["sleep"]},
            {"chat": "v3", "role": "بره ساده", "alive": True, "action": ""},
            {"chat": "v4", "role": "بره ساده", "alive": True, "action": ""},
        ]
        room = {
            "status": "playing", "phase": "night", "round": 1, "group": "group",
            "players": players, "night_silenced": True, "settings": {},
        }
        original_send = game._send
        original_begin_day = game._begin_day
        try:
            game._send = lambda *_args, **_kwargs: None
            game._begin_day = lambda current: current.update({"phase": "day"})
            game._night_resolve(room, {"rooms": {}})
        finally:
            game._send = original_send
            game._begin_day = original_begin_day
        self.assertTrue(all(player["alive"] for player in players))
        self.assertEqual(room["phase"], "day")
        self.assertNotIn("night_silenced", room)


if __name__ == "__main__":
    unittest.main()
