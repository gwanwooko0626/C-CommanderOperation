import os
import re
import json
import time
import urllib.request
import urllib.parse

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
MAPS_DIR = os.path.join(BASE_DIR, "maps")
INDEX_FILE = os.path.join(BASE_DIR, "map_database.json")

WIKI_TARGETS = {
    "TDS": {
        "api": "https://fandom.com",
        "category": "Category:Maps",
        "fallback_maps": ["Crossroads", "Winter_Bridges", "Badlands_II", "Grass_Isle", "Pizza_Party"]
    },
    "TDX": {
        "api": "https://fandom.com",
        "category": "Category:Maps",
        "fallback_maps": ["Blox_Out", "Singularity", "Oil_Rig", "Secret_Forest", "Dead_End"]
    },
    "TTD": {
        "api": "https://fandom.com",
        "category": "Category:Maps",
        "fallback_maps": ["Toilet_HQ", "Palm_Paradise", "Cameraman_HQ", "Toilet_Fortress"]
    },
    "RTD": {
        "api": "https://fandom.com",
        "category": "Category:Maps",
        "fallback_maps": ["Classic_Crossroads", "Happy_Home", "SFOTH", "Glass_Houses"]
    },
    "LTD": {
        "api": "https://fandom.com",
        "category": "Category:Maps",
        "fallback_maps": ["Legacy_Arena", "Dual_Path", "Ancient_Ruins", "Cyber_Grid"]
    }
}

HEADERS = {"User-Agent": "CommanderOperation-MapCrawler/2.0"}

def fetch_json(url):
    req = urllib.request.Request(url, headers=HEADERS)
    with urllib.request.urlopen(req, timeout=8) as res:
        return json.loads(res.read().decode("utf-8"))

def crawl_wiki_maps(game_code, cfg):
    game_dir = os.path.join(MAPS_DIR, game_code)
    os.makedirs(game_dir, exist_ok=True)
    print(f"\n[{game_code}] 공식 위키 맵 평면도(.png) 탐색 중...")

    map_titles = []
    try:
        params = urllib.parse.urlencode({
            "action": "query",
            "list": "categorymembers",
            "cmtitle": cfg["category"],
            "cmlimit": "100",
            "format": "json"
        })
        data = fetch_json(f"{cfg['api']}?{params}")
        members = data.get("query", {}).get("categorymembers", [])
        map_titles = [m["title"] for m in members if not m["title"].startswith("Category:")]
    except Exception:
        map_titles = cfg["fallback_maps"]

    saved_maps = []
    for title in map_titles[:30]:
        clean_name = re.sub(r"[^a-zA-Z0-9_-]", "_", title)
        save_path = os.path.join(game_dir, f"{clean_name}.png")
        try:
            img_params = urllib.parse.urlencode({
                "action": "query",
                "titles": title,
                "prop": "pageimages",
                "pithumbsize": "800",
                "format": "json"
            })
            img_data = fetch_json(f"{cfg['api']}?{img_params}")
            pages = img_data.get("query", {}).get("pages", {})
            for _, page in pages.items():
                if "thumbnail" in page:
                    img_url = page["thumbnail"]["source"]
                    req = urllib.request.Request(img_url, headers=HEADERS)
                    with urllib.request.urlopen(req, timeout=8) as resp, open(save_path, "wb") as f:
                        f.write(resp.read())
                    saved_maps.append({"name": title, "file": save_path})
                    print(f"  ✅ 저장 완료: {title} -> {clean_name}.png")
                    break
            time.sleep(0.2)
        except Exception:
            continue
    return saved_maps

def main():
    print("==========================================================")
    print(" CommanderOperation // 5-GAME WIKI MAP (.PNG) CRAWLER")
    print("==========================================================")
    full_index = {}
    for game, cfg in WIKI_TARGETS.items():
        full_index[game] = crawl_wiki_maps(game, cfg)

    with open(INDEX_FILE, "w", encoding="utf-8") as f:
        json.dump(full_index, f, ensure_ascii=False, indent=2)
    print("\n🎯 5대 게임 맵 평면도 수집 및 map_database.json 인덱싱 완료!")

if __name__ == "__main__":
    main()
