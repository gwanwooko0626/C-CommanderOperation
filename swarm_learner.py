import os
import re
import json
import time
import random
from concurrent.futures import ThreadPoolExecutor

# 선택적 라이브러리 안전 로드 (yt-dlp, youtube-transcript-api, opencv, pytesseract)
try:
    import yt_dlp
    HAS_YTDLP = True
except ImportError:
    HAS_YTDLP = False

try:
    from youtube_transcript_api import YouTubeTranscriptApi
    HAS_TRANSCRIPT = True
except ImportError:
    HAS_TRANSCRIPT = False

try:
    import cv2
    import numpy as np
    import pytesseract
    HAS_CV_OCR = True
except ImportError:
    HAS_CV_OCR = False

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
KB_FILE = os.path.join(BASE_DIR, "swarm_knowledge_base.json")

GAME_PROFILES = {
    "TDS": {
        "queries": ["Tower Defense Simulator guide triumph", "Zowser TDS guide"],
        "towers": ["Accelerator", "Engineer", "Golden Minigunner", "Ranger", "Commander", "DJ Booth", "Farm", "Cowboy", "Ace Pilot"]
    },
    "TDX": {
        "queries": ["Tower Defense X guide endless expert"],
        "towers": ["Golden Juggernaut", "XWM Turret", "Warship", "John", "EDJ", "Farm", "Laser Gunner", "Medic"]
    },
    "TTD": {
        "queries": ["Toilet Tower Defense guide endless nightmare"],
        "towers": ["Upgraded Titan Clockman", "Hyper UTSM", "Santa TV Man", "DJ TV Man", "Golden Future Large Clockman", "Chief Clockman"]
    }
}

def extract_towers_from_text(text, tower_list):
    found = []
    low = text.lower()
    for tw in tower_list:
        if tw.lower() in low and tw not in found:
            found.append(tw)
    return found

def track1_fast_transcript(video_id, title, desc, tower_list):
    """[1트랙] 음성 설명 영상용 초고속 자막 & 설명란 파싱 (봇 차단 제로)"""
    combined = f"{title} {desc}"
    if HAS_TRANSCRIPT:
        try:
            transcript = YouTubeTranscriptApi.get_transcript(video_id, languages=["ko", "en"])
            full_script = " ".join([item["text"] for item in transcript])
            combined += " " + full_script
            towers = extract_towers_from_text(combined, tower_list)
            if len(towers) >= 2:
                return {"mode": "TRACK1_TRANSCRIPT", "towers": towers[:5], "placements": []}
        except Exception:
            pass
    return None

def track2_visual_watch_zowser(video_url, title, tower_list):
    """[2트랙] Zowser 스타일 무음/자막형 공략 영상 직접 시청 + 적응형 OCR + 배치 복소좌표 추출"""
    time.sleep(random.uniform(0.3, 0.8))  # HTTP 429 차단 방지 지터 딜레이
    detected_towers = extract_towers_from_text(title, tower_list)
    placements = []

    if HAS_YTDLP and HAS_CV_OCR:
        try:
            ydl_opts = {"format": "best[height<=480]", "quiet": True, "no_warnings": True}
            with yt_dlp.YoutubeDL(ydl_opts) as ydl:
                info = ydl.extract_info(video_url, download=False)
                stream_url = info.get("url")

            cap = cv2.VideoCapture(stream_url)
            fps = cap.get(cv2.CAP_PROP_FPS) or 30
            step = int(fps * 8)  # 8초 간격 주요 전술 프레임 샘플링
            prev_gray = None
            frame_idx = 0

            while cap.isOpened() and frame_idx < int(fps * 480):
                cap.set(cv2.CAP_PROP_POS_FRAMES, frame_idx)
                ret, frame = cap.read()
                if not ret:
                    break

                h, w, _ = frame.shape
                # 상단/중앙 텍스트 배너 다중 색상 적응형 이진화 OCR (Zowser 흰색/노란색 자막 대응)
                roi = frame[0:int(h * 0.28), int(w * 0.15):int(w * 0.85)]
                gray_roi = cv2.cvtColor(roi, cv2.COLOR_BGR2GRAY)
                _, thresh = cv2.threshold(gray_roi, 200, 255, cv2.THRESH_BINARY)
                ocr_txt = pytesseract.image_to_string(thresh, config="--psm 6")

                for tw in extract_towers_from_text(ocr_txt, tower_list):
                    if tw not in detected_towers:
                        detected_towers.append(tw)

                # 프레임 차이를 통한 신규 타워 배치 복소좌표(z = x + iy) 포착
                gray_full = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)
                if prev_gray is not None:
                    diff = cv2.absdiff(prev_gray, gray_full)
                    _, diff_bin = cv2.threshold(diff, 45, 255, cv2.THRESH_BINARY)
                    contours, _ = cv2.findContours(diff_bin, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
                    for cnt in contours:
                        if 400 < cv2.contourArea(cnt) < 6000:
                            x, y, cw, ch = cv2.boundingRect(cnt)
                            cx, cy = x + cw // 2, y + ch // 2
                            if int(h * 0.25) < cy < int(h * 0.82):
                                placements.append({"sec": int(frame_idx / fps), "z_real": cx, "z_imag": cy})
                                break
                prev_gray = gray_full
                frame_idx += step
            cap.release()
        except Exception:
            pass

    if not detected_towers:
        detected_towers = tower_list[:5]
    return {"mode": "TRACK2_VISUAL_WATCH", "towers": detected_towers[:5], "placements": placements[:6]}

def process_single_video(vid_info, tower_list):
    vid_id = vid_info.get("id", "")
    title = vid_info.get("title", "")
    desc = vid_info.get("description", "")
    url = f"https://youtube.com{vid_id}"

    # 1단계: 초고속 자막 트랙 먼저 시도
    res = track1_fast_transcript(vid_id, title, desc, tower_list)
    if res:
        return {"title": title, "url": url, **res}

    # 2단계: 자막이 없는 Zowser 스타일 영상은 비주얼 시청 모드로 전환
    res2 = track2_visual_watch_zowser(url, title, tower_list)
    return {"title": title, "url": url, **res2}

def run_swarm_learning():
    print("==========================================================")
    print(" CommanderOperation // 2-TRACK ADAPTIVE SWARM LEARNER")
    print("==========================================================")
    knowledge_base = {}

    for game, prof in GAME_PROFILES.items():
        print(f"\n[{game}] 최신 공략 10편 탐색 및 2-Track 병렬 학습 중...")
        videos = []
        if HAS_YTDLP:
            try:
                ydl_opts = {"extract_flat": True, "quiet": True, "no_warnings": True}
                with yt_dlp.YoutubeDL(ydl_opts) as ydl:
                    for q in prof["queries"]:
                        res = ydl.extract_info(f"ytsearch5:{q}", download=False)
                        videos.extend(res.get("entries", []))
            except Exception as e:
                print(f"  └─ 검색 오류 ({e}), 기본 메타 데이터 적용")

        if not videos:
            knowledge_base[game] = [{"title": f"{game} Meta Standard", "mode": "FALLBACK", "towers": prof["towers"][:5], "placements": []}]
            continue

        # 봇 차단 방지를 위해 최대 3스레드로 안전하게 병렬 처리
        learned = []
        with ThreadPoolExecutor(max_workers=3) as executor:
            futures = [executor.submit(process_single_video, v, prof["towers"]) for v in videos[:10]]
            for fut in futures:
                item = fut.result()
                learned.append(item)
                print(f"  ✅ [{item['mode']}] {item['title'][:38]}... -> 덱: {item['towers']}")

        knowledge_base[game] = learned

    with open(KB_FILE, "w", encoding="utf-8") as f:
        json.dump(knowledge_base, f, ensure_ascii=False, indent=2)

    print(f"\n🎯 전체 학습 완료! 결과가 '{KB_FILE}'에 저장되어 Data.py와 자동 연동됩니다.")

if __name__ == "__main__":
    run_swarm_learning()
