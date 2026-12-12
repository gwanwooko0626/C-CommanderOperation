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
        "fallback_maps": ["Crossroads", "Winter_Bridges", "Badlands_II", "Grass_Isle", "Pizza_Party", "Autumn_Falling"]
    },
    "TDX": {
        "api": "https://fandom.com",
        "category": "Category:Maps",
        "fallback_maps": ["Blox_Out", "Singularity", "Oil_Rig", "Secret_Forest", "Dead_End", "Limbo"]
    },
    "TTD": {
        "api": "https://fandom.com",
        "category": "Category:Maps",
        "fallback_maps": ["Toilet_HQ", "Palm_Paradise", "Cameraman_HQ", "Toilet_Fortress", "Desert", "Toilet_City"]
    }
}

HEADERS = {"User-Agent": "CommanderOperation-MapCrawler/1.0"}

def fetch_json(url):
    req = urllib.request.Request(url, headers=HEADERS)
    with urllib.request.urlopen(req, timeout=8) as res:
        return json.loads(res.read().decode("utf-8"))

def crawl_wiki_maps(game_code, cfg):
    game_dir = os.path.join(MAPS_DIR, game_code)
    os.makedirs(game_dir, exist_ok=True)
    print(f"\n[{game_code}] 공식 위키 맵 평면도(.png) 탐색 시작...")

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
    except Exception as e:
        print(f"  └─ API 조회 제한, 기본 맵 목록 사용 ({e})")
        map_titles = cfg["fallback_maps"]

    saved_maps = []
    for title in map_titles[:35]:
        clean_name = re.sub(r"[^a-zA-Z0-9_-]", "_", title)
        save_path = os.path.join(game_dir, f"{clean_name}.png")
        try:
            img_params = urllib.parse.urlencode({
                "action": "query",
                "titles": title,
                "prop": "pageimages|images",
                "pithumbsize": "800",
                "format": "json"
            })
            img_data = fetch_json(f"{cfg['api']}?{img_params}")
            pages = img_data.get("query", {}).get("pages", {})
            img_url = None

            for _, page in pages.items():
                if "thumbnail" in page:
                    img_url = page["thumbnail"]["source"]
                    break

            if img_url:
                req = urllib.request.Request(img_url, headers=HEADERS)
                with urllib.request.urlopen(req, timeout=8) as resp, open(save_path, "wb") as f:
                    f.write(resp.read())
                saved_maps.append({"name": title, "file": save_path})
                print(f"  ✅ 저장 완료: {title} -> {clean_name}.png")
            time.sleep(0.25)  # 위키 서버 과부하 방지 딜레이
        except Exception:
            continue

    return saved_maps

def main():
    print("==========================================================")
    print(" CommanderOperation // WIKI TOP-DOWN MAP (.PNG) CRAWLER")
    print("==========================================================")
    full_index = {}
    for game, cfg in WIKI_TARGETS.items():
        full_index[game] = crawl_wiki_maps(game, cfg)

    with open(INDEX_FILE, "w", encoding="utf-8") as f:
        json.dump(full_index, f, ensure_ascii=False, indent=2)

    print("\n🎯 모든 게임 맵 .png 수집 및 map_database.json 인덱싱 완료!")

if __name__ == "__main__":
    main()
