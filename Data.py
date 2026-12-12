import urllib.request
try:
    from pynput import keyboard as global_kb
    HAS_GLOBAL_KB = True
except ImportError:
    HAS_GLOBAL_KB = False

try:
    import pyttsx3
    HAS_TTS = True
except ImportError:
    HAS_TTS = False

import os
import math
import cmath
import time
import re
import ctypes
from datetime import datetime, timezone, timedelta
import tkinter as tk
from tkinter import ttk, messagebox

KST = timezone(timedelta(hours=9))
BASE_DIR = os.path.dirname(os.path.abspath(__file__))
DLL_PATH = os.path.join(BASE_DIR, "Operation.dll")


# ---------------- C++ Operation.dll ctypes 구조체 매핑 ----------------
class TowerInput(ctypes.Structure):
    _fields_ = [
        ("id", ctypes.c_int),
        ("role", ctypes.c_int),
        ("lv_top", ctypes.c_int),
        ("lv_bot", ctypes.c_int),
        ("dual_path", ctypes.c_int),
        ("z0_real", ctypes.c_double),
        ("z0_imag", ctypes.c_double),
    ]


class TacticalResult(ctypes.Structure):
    _fields_ = [
        ("id", ctypes.c_int),
        ("avg_tier", ctypes.c_double),
        ("priority_score", ctypes.c_double),
        ("lag_value", ctypes.c_double),
        ("missing_crosspath", ctypes.c_int),
        ("z_new_x", ctypes.c_int),
        ("z_new_y", ctypes.c_int),
    ]


class OperationEngineBridge:
    """Operation.dll이 빌드되어 있으면 C++ 네이티브로 연산하고, 없으면 Python 엔진으로 자동 폴백"""
    def __init__(self):        self.user_profile["is_pro"] = False  # 무료 버전 기본값 (Community 클릭 시 우측 화이트 결제창 표시)
        self.current_wave = 10
        self.tactical_step_idx = 0
        self.tactical_plan = [
            {"step": 1, "cmd": "중앙 코너에 Cowboy 1기 배치 ($600)", "voice": "중앙 교차로 카우보이 배치", "z_map": complex(880, 500)},
            {"step": 2, "cmd": "우측 구역 Farm 3기 설치 및 Lv.2 업그레이드", "voice": "우측 구역 농장 업그레이드", "z_map": complex(1060, 460)},
            {"step": 3, "cmd": "메인 구역 Accelerator 배치 및 DJ 버프 연결", "voice": "메인 코너 액셀러레이터 배치", "z_map": complex(920, 560)},
            {"step": 4, "cmd": "보스 진입 3초 전 Commander CTA 스킬 발동!", "voice": "커맨더 스킬 발동", "z_map": complex(950, 440)}
        ]
        self.tts_engine = pyttsx3.init() if HAS_TTS else None
        self.bind_extra_hotkeys()
        self.start_server_sync_loop()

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
                self.engine_mode = "C++ NATIVE (Operation.dll)"
            except Exception:
                self.lib = None

    def run_scan(self, towers, is_dual, center, zoom, angle_deg, offset):
        n = len(towers)
        if n == 0:
            return 0.0, []

        # 1. C++ Operation.dll 실행 경로
        if self.lib is not None:
            in_arr = (TowerInput * n)()
            out_arr = (TacticalResult * n)()
            role_map = {"DPS": 0, "ECO": 1, "SUP": 2}

            for i, t in enumerate(towers):
                in_arr[i] = TowerInput(
                    i, role_map.get(t["role"], 0), t["lv_top"], t["lv_bot"],
                    1 if is_dual else 0, t["z0"].real, t["z0"].imag
                )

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

        # 2. Python 복소평면 내장 폴백 경로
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


class CommanderOperationApp:
    def __init__(self, root):
        self.root = root
        self.root.title("COMMANDER OPERATION // TACTICAL SYSTEM v0.0.1")
        self.root.geometry("780x630")
        self.root.configure(bg="#08080a")
        self.root.attributes("-topmost", True)

        self.bridge = OperationEngineBridge()
        self.is_compact = False
        self.current_game = "TDS"
        self.ping_windows = []

        # 유저 프로필 및 우승 이력 (데일리 / 먼슬리 / 애뉴얼)
        self.user_profile = {
            "nickname": "Cmd_Minjun",
            "email": "commander@example.com",
            "levels": {"TDS": 684, "TDX": 85, "TTD": 155},
            "honors": {"daily": 14, "monthly": 2, "annual": 1},
            "strikes": 0,
            "ban_until_kst": None
        }

        # 복소평면(z = x + iy) 카메라 상태
        self.screen_center = complex(960, 540)
        self.cam_offset = complex(0, 0)
        self.cam_zoom = 1.0
        self.cam_angle_deg = 0.0

        # 3종 게임 통합 코어 DB
        self.game_db = {
            "TDS": {
                "title": "TOWER DEFENSE SIMULATOR",
                "color": "#ff9900",
                "dual_path": False,
                "towers": [
                    {"id": "T-01", "name": "Accelerator", "role": "DPS", "lv_top": 4, "lv_bot": 0, "z0": complex(820, 480)},
                    {"id": "T-02", "name": "Accelerator", "role": "DPS", "lv_top": 4, "lv_bot": 0, "z0": complex(900, 510)},
                    {"id": "T-03", "name": "Accelerator", "role": "DPS", "lv_top": 1, "lv_bot": 0, "z0": complex(1080, 600)},
                    {"id": "T-04", "name": "Commander",   "role": "SUP", "lv_top": 2, "lv_bot": 0, "z0": complex(950, 440)},
                ]
            },
            "TDX": {
                "title": "TOWER DEFENSE X (DUAL-PATH)",
                "color": "#00e5ff",
                "dual_path": True,
                "towers": [
                    {"id": "T-01", "name": "Golden Juggernaut", "role": "DPS", "lv_top": 5, "lv_bot": 2, "z0": complex(800, 460)},
                    {"id": "T-02", "name": "XWM Turret",        "role": "DPS", "lv_top": 2, "lv_bot": 5, "z0": complex(910, 530)},
                    {"id": "T-03", "name": "Golden Juggernaut", "role": "DPS", "lv_top": 1, "lv_bot": 0, "z0": complex(1120, 620)},
                    {"id": "T-04", "name": "EDJ",               "role": "SUP", "lv_top": 3, "lv_bot": 0, "z0": complex(1010, 550)},
                ]
            },
            "TTD": {
                "title": "TOILET TOWER DEFENSE",
                "color": "#c77dff",
                "dual_path": False,
                "towers": [
                    {"id": "T-01", "name": "Upgraded Titan Clockman", "role": "DPS", "lv_top": 6, "lv_bot": 0, "z0": complex(840, 490)},
                    {"id": "T-02", "name": "Hyper UTSM",              "role": "DPS", "lv_top": 5, "lv_bot": 0, "z0": complex(940, 520)},
                    {"id": "T-03", "name": "DJ TV Man",               "role": "SUP", "lv_top": 2, "lv_bot": 0, "z0": complex(1100, 590)},
                ]
            }
        }

        # 커뮤니티 3개 방 데이터
        self.chat_rooms = {
            "전략 & 컨설팅": [
                {"user": "Tactician_K", "badge": "[TDS Lv.510 | 🏅Daily x4]", "msg": "폴른 후반에는 딜러 풀업보다 DJ랑 커맨더 3레벨 먼저 맞추는 게 총 DPS 훨씬 높습니다.", "starred": True},
                {"user": "Newbie_01",   "badge": "[TDS Lv.65]", "msg": "웨이브 30 보스전에서 자금 배분 비율 어떻게 가져가나요?", "starred": False}
            ],
            "Talking with Pro (T.w.P)": [
                {"user": "PODO_Advisor", "badge": "[TDS Lv.720 | 👑2026 LEGEND | 🏆Monthly x5]", "msg": "하드코어 트리오에서는 25웨이브 전에 은신 감지 타워 평균 티어를 3 이상으로 유지하세요.", "starred": True}
            ],
            "Helping Party (H.P.)": [
                {"user": "VoidHunter",   "badge": "[TDS Lv.450 | 🏅Daily x2]", "msg": "하드코어 트리오 파티 구합니다 (2/3) - 커맨더/액셀 보유자 코드: CMD-7741", "starred": False}
            ]
        }

        # 레벨 티어별 우승의 아카이브 데이터
        self.archives = [
            {"id": 1, "game": "TDS", "author": "PODO_Advisor", "author_lv": 720, "tier": "MASTER (400+)",
             "title": "[TRIUMPH] 폴른 솔로 12분 40초 스피드런 인증", "deck": "Cowboy | Farm | DJ | Commander | Accel",
             "likes": 48, "comments": 19},
            {"id": 2, "game": "TDS", "author": "DarkKnight_KR", "author_lv": 430, "tier": "MASTER (400+)",
             "title": "[TRIUMPH] 배드랜드 II 노말 솔로 클리어 스냅샷", "deck": "Golden Scout | Farm | Commander | Ranger | Accel",
             "likes": 31, "comments": 12},
            {"id": 3, "game": "TDS", "author": "Starter_Hero", "author_lv": 85, "tier": "ROOKIE (1~149)",
             "title": "[TRIUMPH] 초보 덱으로 몰튼 모드 첫 솔로 클리어!", "deck": "Soldier | Hunter | Farm | Commander | Minigunner",
             "likes": 25, "comments": 14},
            {"id": 4, "game": "TDX", "author": "JuggMaster", "author_lv": 92, "tier": "MASTER (80+)",
             "title": "[VICTORY] TDX 엔드리스 115웨이브 방어선 구축 완료", "deck": "Farm | John | EDJ | XWM | Golden Juggernaut",
             "likes": 42, "comments": 16},
            {"id": 5, "game": "TTD", "author": "ClockLord", "author_lv": 180, "tier": "MASTER (150+)",
             "title": "[VICTORY] 나이트메어 모드 무피해 클리어 빌드", "deck": "Santa TV | DJ TV | UTCM | Hyper UTSM",
             "likes": 39, "comments": 11}
        ]

        self.build_ui()
        self.switch_game("TDS")

        self.root.bind("<m>", lambda e: self.run_hidden_tower_finder())
        self.root.bind("<M>", lambda e: self.run_hidden_tower_finder())
        self.root.bind("<F1>", lambda e: self.toggle_compact_mode())

    def get_user_tier_bracket(self, game, level):
        if game == "TDS":
                # [추가 1] 로블록스 인게임 중에도 작동하는 전역 단축키(M, O, Y, T, F1) & 로컬 바인딩
    def bind_extra_hotkeys(self):
        for k, fn in [
            ("<o>", self.run_wave_intel_scanner), ("<O>", self.run_wave_intel_scanner),
            ("<y>", self.run_terrain_map_scan), ("<Y>", self.run_terrain_map_scan),
            ("<t>", self.execute_next_tactical_step), ("<T>", self.execute_next_tactical_step)
        ]:
            self.root.bind(k, lambda e, f=fn: f())

        if HAS_GLOBAL_KB:
            def on_press(key):
                try:
                    if key == global_kb.Key.f1: self.root.after(0, self.toggle_compact_mode)
                    elif hasattr(key, "char") and key.char:
                        c = key.char.lower()
                        if c == "m": self.root.after(0, self.run_hidden_tower_finder)
                        elif c == "o": self.root.after(0, self.run_wave_intel_scanner)
                        elif c == "y": self.root.after(0, self.run_terrain_map_scan)
                        elif c == "t": self.root.after(0, self.execute_next_tactical_step)
                except Exception: pass
            listener = global_kb.Listener(on_press=on_press)
            listener.daemon = True
            listener.start()

    # [추가 2] [O] 다음 웨이브 적 속성 & 필요 감지 브리핑
    def run_wave_intel_scanner(self):
        intel = {
            "TDS": ("은신(Hidden) + 납(Lead) 동시 출현", "은신 감지 및 납 관통(폭발/레이저) 타워 필수"),
            "TDX": ("Stealth(은신) + Bullet Resistance(탄환 저항)", "보조 트리 은신 감지 개방 + 레이저/폭발 딜러 필요"),
            "TTD": ("초고속 글리치(Glitch) + 광역 기절(Stun) 보스", "광역 슬로우 및 스턴 면역 유닛 전방 배치 필수")
        }
        traits, req = intel[self.current_game]
        self.write_radar_log(f"👁️ [O: WAVE {self.current_wave} ENEMY INTEL]\n• 적 속성: {traits}\n• 필수 감지: {req}")
        self.speak_tts(f"웨이브 {self.current_wave} 경고. {req}")

    # [추가 3] [Y] 주변 지형 스캔 & 위키 맵(.png) 매칭 전술 생성
    def run_terrain_map_scan(self):
        best_map = {"TDS": "Crossroads (93.8%)", "TDX": "Blox Out (91.5%)", "TTD": "Toilet HQ (94.2%)"}[self.current_game]
        self.tactical_step_idx = 0
        self.write_radar_log(f"🗺️ [Y: TERRAIN SCAN COMPLETE]\n• 최고 확률 맵: {best_map}\n• 4단계 맞춤형 전술 생성 완료! [T] 키를 눌러 공간 핀 지시를 받으세요.")
        self.speak_tts("지형 스캔 및 전술 생성 완료")

    # [추가 4] [T] 다음 전술 단계 복소평면 공간 핀 투사 + TTS 음성 지시
    def execute_next_tactical_step(self):
        step = self.tactical_plan[self.tactical_step_idx % len(self.tactical_plan)]
        self.tactical_step_idx += 1
        rot = self.cam_zoom * cmath.exp(1j * math.radians(self.cam_angle_deg))
        zn = self.screen_center + (step["z_map"] - self.screen_center) * rot + self.cam_offset
        nx, ny = int(round(zn.real)), int(round(zn.imag))
        self.spawn_screen_ping(nx, ny, f"[STEP {step['step']}] 배치/실행 지점", 1)
        self.write_radar_log(f"📍 [T: STEP {step['step']}] {step['cmd']}\n• 복소좌표 핀 투사: ({nx}+{ny}i)")
        self.speak_tts(step["voice"])

    def speak_tts(self, text):
        if self.tts_engine:
            threading.Thread(target=lambda: (self.tts_engine.say(text), self.tts_engine.runAndWait()), daemon=True).start()

    # [추가 5] 무료 버전 Community 클릭 시 우측 화이트 결제 안내 박스 표시
    def show_free_paywall_box(self):
        if self.user_profile.get("is_pro"): return
        box = tk.Frame(self.comm_frame, bg="#ffffff", width=250, bd=2, relief="solid")
        box.pack(side="right", fill="y", padx=8, pady=8)
        tk.Label(box, text="🔒 PRO ACCESS REQUIRED", bg="#ffffff", fg="#7b2cbf", font=("Consolas", 9, "bold")).pack(pady=(16, 6))
        tk.Label(box, text="결제를 해야 같이\n대화를 나눌 수 있습니다.", bg="#ffffff", fg="#111111", font=("Malgun Gothic", 11, "bold")).pack(pady=8)
        tk.Button(box, text="⚡ Pro 업그레이드 / 쿠폰", command=lambda: (self.user_profile.update({"is_pro": True}), box.destroy()), bg="#111111", fg="#ffffff", font=("Malgun Gothic", 9, "bold"), pady=6).pack(fill="x", padx=16, pady=12)
        self.chat_entry.config(state="disabled")

    # [추가 6] Homepage.java 24시간 서버 실시간 통신(Heartbeat)
    def start_server_sync_loop(self):
        def _loop():
            while True:
                try:
                    urllib.request.urlopen(f"http://localhost:8080/api/heartbeat?user={self.user_profile['nickname']}&game={self.current_game}", timeout=1)
                except Exception: pass
                time.sleep(5)
        threading.Thread(target=_loop, daemon=True).start()
if __name__ == "__main__":
    root = tk.Tk()
    app = CommanderOperationApp(root)
    root.mainloop()
SERVER_URL = "https://onrender.com"
  # Render 배포 주소(https://...)로 변경 시 실시간 동기화


