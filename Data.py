import os
import math
import cmath
import time
import ctypes
import threading
import urllib.request
from datetime import timezone, timedelta
import tkinter as tk

try:
    from pynput import keyboard as global_kb
    from pynput import mouse as global_mouse
    HAS_GLOBAL_INPUT = True
except ImportError:
    HAS_GLOBAL_INPUT = False

try:
    import pyttsx3
    HAS_TTS = True
except ImportError:
    HAS_TTS = False

KST = timezone(timedelta(hours=9))
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
DLL_PATH = os.path.join(BASE_DIR, "Operation.dll")
SERVER_URL = "http://localhost:8080"


class TowerInput(ctypes.Structure):
    _fields_ = [
        ("id", ctypes.c_int), ("role", ctypes.c_int),
        ("lv_top", ctypes.c_int), ("lv_bot", ctypes.c_int),
        ("dual_path", ctypes.c_int),
        ("z0_real", ctypes.c_double), ("z0_imag", ctypes.c_double),
    ]


class TacticalResult(ctypes.Structure):
    _fields_ = [
        ("id", ctypes.c_int), ("avg_tier", ctypes.c_double),
        ("priority_score", ctypes.c_double), ("lag_value", ctypes.c_double),
        ("missing_crosspath", ctypes.c_int),
        ("z_new_x", ctypes.c_int), ("z_new_y", ctypes.c_int),
    ]


class WaveQuantResult(ctypes.Structure):
    _fields_ = [
        ("total_est_dps", ctypes.c_double),
        ("time_to_kill", ctypes.c_double),
        ("safe_to_skip", ctypes.c_int),
        ("leak_margin_pct", ctypes.c_double),
    ]


class OperationEngineBridge:
    def __init__(self):
        self.lib = None
        self.engine_mode = "PYTHON FALLBACK"
        if os.path.exists(DLL_PATH):
            try:
                self.lib = ctypes.CDLL(DLL_PATH)
                self.lib.compute_tactical_radar.argtypes = [
                    ctypes.POINTER(TowerInput), ctypes.c_int,
                    ctypes.c_double, ctypes.c_double,
                    ctypes.c_double, ctypes.c_double,
                    ctypes.c_double, ctypes.c_double,
                    ctypes.POINTER(TacticalResult)
                ]
                self.lib.compute_tactical_radar.restype = ctypes.c_int

                self.lib.compute_wave_quant.argtypes = [
                    ctypes.POINTER(TowerInput), ctypes.c_int,
                    ctypes.c_double, ctypes.c_double,
                    ctypes.c_double, ctypes.POINTER(WaveQuantResult)
                ]
                self.lib.compute_wave_quant.restype = ctypes.c_int
                self.engine_mode = "C++ NATIVE (Operation.dll)"
            except Exception:
                self.lib = None

    def _to_c_array(self, towers, is_dual):
        n = len(towers)
        in_arr = (TowerInput * n)()
        role_map = {"DPS": 0, "ECO": 1, "SUP": 2}
        for i, t in enumerate(towers):
            in_arr[i] = TowerInput(
                i, role_map.get(t["role"], 0), t["lv_top"], t["lv_bot"],
                1 if is_dual else 0, t["z0"].real, t["z0"].imag
            )
        return in_arr, n

    def run_scan(self, towers, is_dual, center, zoom, angle_deg, offset):
        n = len(towers)
        if n == 0:
            return 0.0, []

        if self.lib is not None:
            in_arr, _ = self._to_c_array(towers, is_dual)
            out_arr = (TacticalResult * n)()
            self.lib.compute_tactical_radar(
                in_arr, n, center.real, center.imag,
                zoom, angle_deg, offset.real, offset.imag, out_arr
            )
            avg_tier = out_arr[0].avg_tier
            results = []
            for i in range(n):
                r = out_arr[i]
                if r.priority_score > 0:
                    t = towers[r.id]
                    lv_str = f"{t['lv_top']}-{t['lv_bot']}" if is_dual else f"Lv.{t['lv_top']}"
                    tag = "보조 2티어 누락" if r.missing_crosspath else ("서포트 최우선" if t["role"] == "SUP" else f"평균 대비 -{r.lag_value:.1f}")
                    results.append((r.priority_score, tag, lv_str, t, r.z_new_x, r.z_new_y))
            results.sort(key=lambda x: x[0], reverse=True)
            return avg_tier, results

        avg_tier = sum(t["lv_top"] + t["lv_bot"] for t in towers) / n
        rotor = zoom * cmath.exp(1j * math.radians(angle_deg))
        results = []
        for t in towers:
            cur = t["lv_top"] + t["lv_bot"]
            lag = round(avg_tier - cur, 2)
            weight = 2.0 if t["role"] == "SUP" else 1.0
            z_new = center + (t["z0"] - center) * rotor + offset
            nx, ny = int(round(z_new.real)), int(round(z_new.imag))
            if lag > 0:
                lv_str = f"{t['lv_top']}-{t['lv_bot']}" if is_dual else f"Lv.{t['lv_top']}"
                tag = "서포트 최우선" if t["role"] == "SUP" else f"평균 대비 -{lag:.1f}"
                results.append((lag * weight, tag, lv_str, t, nx, ny))
            elif is_dual and (t["lv_top"] == 0 or t["lv_bot"] == 0):
                results.append((0.8 * weight, "보조 2티어 누락", f"{t['lv_top']}-{t['lv_bot']}", t, nx, ny))
        results.sort(key=lambda x: x[0], reverse=True)
        return avg_tier, results

    def run_wave_quant(self, towers, is_dual, boss_hp, path_sec, base_hp_pct):
        n = len(towers)
        if n == 0:
            return 0.0, 999.0, False, 0.0

        if self.lib is not None:
            in_arr, _ = self._to_c_array(towers, is_dual)
            out_q = WaveQuantResult()
            self.lib.compute_wave_quant(in_arr, n, boss_hp, path_sec, base_hp_pct, ctypes.byref(out_q))
            return out_q.total_est_dps, out_q.time_to_kill, bool(out_q.safe_to_skip), out_q.leak_margin_pct

        raw_dps = sum(((t["lv_top"] + t["lv_bot"]) ** 2 * 45.0 + 30.0) for t in towers if t["role"] == "DPS")
        sup_buff = 1.0 + sum((t["lv_top"] + t["lv_bot"]) * 0.08 for t in towers if t["role"] == "SUP")
        total_dps = raw_dps * sup_buff
        ttk = boss_hp / total_dps if total_dps > 0 else 999.0
        margin = max(0.0, min(100.0, ((path_sec - ttk) / path_sec) * 100.0 + base_hp_pct * 0.25))
        return total_dps, ttk, (ttk < path_sec * 0.72), margin


class CommanderOperationApp:
    def __init__(self, root):
        self.root = root
        self.root.title("COMMANDER OPERATION // TACTICAL SYSTEM v0.3.0")
        self.root.geometry("820x620")
        self.root.configure(bg="#08080a")
        self.root.attributes("-topmost", True)

        self.bridge = OperationEngineBridge()
        self.is_compact = False
        self.current_game = "TDS"
        self.current_wave = 25
        self.tactical_step_idx = 0
        self.ping_windows = []

        self.user_profile = {
            "nickname": "Cmd_Minjun",
            "tier": "A1/HC",
            "levels": {"TDS": 684, "TDX": 85, "TTD": 155, "RTD": 40, "LTD": 60}
        }

        self.tactical_plan = [
            {"step": 1, "cmd": "중앙 코너에 초반 방어 타워 배치 ($600)", "voice": "중앙 교차로 배치", "z_map": complex(880, 500)},
            {"step": 2, "cmd": "우측 구역 Farm 3기 설치 및 업그레이드", "voice": "우측 구역 농장 업그레이드", "z_map": complex(1060, 460)},
            {"step": 3, "cmd": "메인 구역 주력 딜러 배치 및 서포트 버프 연결", "voice": "메인 코너 딜러 배치", "z_map": complex(920, 560)},
            {"step": 4, "cmd": "보스 진입 3초 전 서포트 액티브 스킬 발동!", "voice": "서포트 스킬 발동", "z_map": complex(950, 440)}
        ]

        self.screen_center = complex(960, 540)
        self.cam_offset = complex(0, 0)
        self.cam_zoom = 1.0
        self.cam_angle_deg = 0.0

        self.game_db = {
            "TDS": {"title": "TOWER DEFENSE SIMULATOR", "color": "#ff9900", "dual_path": False, "boss_hp": 12000, "path_sec": 38.0, "towers": [
                {"id": "T-01", "name": "Accelerator", "role": "DPS", "lv_top": 4, "lv_bot": 0, "z0": complex(820, 480)},
                {"id": "T-02", "name": "Accelerator", "role": "DPS", "lv_top": 1, "lv_bot": 0, "z0": complex(1080, 600)},
                {"id": "T-03", "name": "Commander",   "role": "SUP", "lv_top": 2, "lv_bot": 0, "z0": complex(950, 440)},
            ]},
            "TDX": {"title": "TOWER DEFENSE X", "color": "#00e5ff", "dual_path": True, "boss_hp": 25000, "path_sec": 42.0, "towers": [
                {"id": "T-01", "name": "Golden Juggernaut", "role": "DPS", "lv_top": 5, "lv_bot": 2, "z0": complex(800, 460)},
                {"id": "T-02", "name": "Golden Juggernaut", "role": "DPS", "lv_top": 1, "lv_bot": 0, "z0": complex(1120, 620)},
                {"id": "T-03", "name": "EDJ",               "role": "SUP", "lv_top": 3, "lv_bot": 0, "z0": complex(1010, 550)},
            ]},
            "TTD": {"title": "TOILET TOWER DEFENSE", "color": "#c77dff", "dual_path": False, "boss_hp": 45000, "path_sec": 35.0, "towers": [
                {"id": "T-01", "name": "Upgraded Titan Clockman", "role": "DPS", "lv_top": 6, "lv_bot": 0, "z0": complex(840, 490)},
                {"id": "T-02", "name": "DJ TV Man",               "role": "SUP", "lv_top": 2, "lv_bot": 0, "z0": complex(1100, 590)},
            ]},
            "RTD": {"title": "ROBLOXIA TOWER DEFENSE", "color": "#00d26a", "dual_path": False, "boss_hp": 15000, "path_sec": 40.0, "towers": [
                {"id": "T-01", "name": "Railgunner", "role": "DPS", "lv_top": 4, "lv_bot": 0, "z0": complex(860, 500)},
                {"id": "T-02", "name": "Commander",  "role": "SUP", "lv_top": 1, "lv_bot": 0, "z0": complex(980, 520)},
            ]},
            "LTD": {"title": "LEGACY TOWER DEFENSE", "color": "#ff6b81", "dual_path": False, "boss_hp": 18000, "path_sec": 36.0, "towers": [
                {"id": "T-01", "name": "Tesla", "role": "DPS", "lv_top": 4, "lv_bot": 0, "z0": complex(850, 470)},
                {"id": "T-02", "name": "DJ",    "role": "SUP", "lv_top": 1, "lv_bot": 0, "z0": complex(990, 510)},
            ]}
        }

        self.tts_engine = pyttsx3.init() if HAS_TTS else None
        self.build_ui()
        self.switch_game("TDS")
        self.bind_all_hotkeys()
        self.start_server_sync_loop()

    def build_ui(self):
        top = tk.Frame(self.root, bg="#121218", pady=8, padx=12)
        top.pack(fill="x")
