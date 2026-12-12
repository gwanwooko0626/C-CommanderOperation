import os
import json
import time
import random
from concurrent.futures import ThreadPoolExecutor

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

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
KB_FILE = os.path.join(BASE_DIR, "swarm_knowledge_base.json")

GAME_PROFILES = {
    "TDS": {
        "queries": ["Tower Defense Simulator guide triumph", "Zowser TDS guide"],
        "towers": ["Accelerator", "Engineer", "Golden Minigunner", "Ranger", "Commander", "DJ Booth", "Farm"]
    },
    "TDX": {
        "queries": ["Tower Defense X guide endless expert"],
        "towers": ["Golden Juggernaut", "XWM Turret", "Warship", "John", "EDJ", "Farm", "Medic"]
    },
    "TTD": {
        "queries": ["Toilet Tower Defense guide endless nightmare"],
        "towers": ["Upgraded Titan Clockman", "Hyper UTSM", "Santa TV Man", "DJ TV Man", "Chief Clockman"]
    },
    "RTD": {
        "queries": ["Robloxia Tower Defense guide triumph"],
        "towers": ["Railgunner", "Commander", "Minigunner", "Farm", "Rocketeer", "Mortar"]
    },
    "LTD": {
        "queries": ["Legacy Tower Defense guide"],
        "towers": ["Legacy Minigunner", "Tesla", "Commander", "DJ", "Farm", "Juggernaut"]
    }
}

def extract_towers(text, tower_list):
    low = text.lower()
    return [tw for tw in tower_list if tw.lower() in low]

def process_video(vid_info, tower_list):
    time.sleep(random.uniform(0.2, 0.5))
    vid_id = vid_info.get("id", "")
    title = vid_info.get("title", "")
    desc = vid_info.get("description", "")
    combined = f"{title} {desc}"

    if HAS_TRANSCRIPT and vid_id:
        try:
            tr = YouTubeTranscriptApi.get_transcript(vid_id, languages=["ko", "en"])
            combined += " " + " ".join([x["text"] for x in tr])
        except Exception:
            pass

    towers = extract_towers(combined, tower_list) or tower_list[:5]
    return {"title": title, "url": f"https://youtube.com{vid_id}", "towers": towers[:5]}

def run_swarm_learning():
    print("==========================================================")
    print(" CommanderOperation // 5-GAME 2-TRACK SWARM LEARNER")
    print("==========================================================")
    kb = {}
    for game, prof in GAME_PROFILES.items():
        print(f"\n[{game}] 최신 공략 탐색 및 병렬 학습 중...")
        videos = []
        if HAS_YTDLP:
            try:
                with yt_dlp.YoutubeDL({"extract_flat": True, "quiet": True, "no_warnings": True}) as ydl:
                    for q in prof["queries"]:
                        res = ydl.extract_info(f"ytsearch5:{q}", download=False)
                        videos.extend(res.get("entries", []))
            except Exception:
                pass

        if not videos:
            kb[game] = [{"title": f"{game} Quant Meta Standard", "towers": prof["towers"][:5]}]
            continue

        learned = []
        with ThreadPoolExecutor(max_workers=3) as ex:
            futs = [ex.submit(process_video, v, prof["towers"]) for v in videos[:8]]
            for f in futs:
                item = f.result()
                learned.append(item)
                print(f"  ✅ {item['title'][:40]}... -> 덱: {item['towers']}")
        kb[game] = learned

    with open(KB_FILE, "w", encoding="utf-8") as f:
        json.dump(kb, f, ensure_ascii=False, indent=2)
    print(f"\n🎯 5대 게임 공략 학습 완료 -> '{KB_FILE}' 저장!")

if __name__ == "__main__":
    run_swarm_learning()
