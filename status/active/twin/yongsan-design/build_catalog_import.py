"""Build the two CSV files for the web app's catalog import (mode Append) from yongsan-new-products.csv.

Same column shape as the chain stores' assortment.csv. Products we already have are left out.
Euro base prices are DERIVED from the won price: KRW_PER_EUR is the median over the 10 styles that
have both a Decathlon Korea price and a euro price in our catalog. They are not Decathlon's prices.
"""
import csv
from pathlib import Path

HERE = Path(__file__).parent
KRW_PER_EUR = 1094.3
COLUMNS = ("ean,item_cd,brand,category,classification_key,department,product_type,name_en,name_local,size_us,color,"
           "price_usd,price_local,currency,locale,fixture,depth,handle,image,n_images").split(",")
DEPARTMENT = {"KIPRUN": "running", "QUECHUA": "hike_camp", "FORCLAZ": "hike_camp", "SIMOND": "climb"}
APPAREL = {"Long-sleeved t-shirt", "Leggings", "Shorts", "T-shirt", "Windbreaker", "Jacket", "Trousers/pants", "Tank",
           "Sweatshirt", "Rain Jacket"}
ACCESSORY = {"Socks", "Gloves", "Cap", "Neck warmer", "Headband", "Beanie", "Hiking pole", "Hat", "Headlamp", "Flask",
             "Belt", "Thermos"}
NO_LEAF = {"Sleeves", "Armband", "Gaiters"}  # the taxonomy has no leaf for these: use the root
COLOR = {
    "골든 올리브 그린": "Golden Olive Green", "그라파이트 그레이": "Graphite Grey", "그린": "Green", "다크 오버진": "Dark Aubergine",
    "드리미 블루": "Dreamy Blue", "딜리케이트 블루": "Delicate Blue", "라군 블루": "Lagoon Blue", "레이니 블루": "Rainy Blue",
    "리버 그레이": "River Gray", "린넨 베이지": "Linen", "무색": "Clear", "미네랄 그레이": "Mineral Gray", "바닐라 옐로우": "Vanilla Yellow",
    "버건디 퍼플": "Burgundy Purple", "블랙": "Black", "세피아 브라운": "Sepia Brown", "스모크 그린": "Smoked Green",
    "스모크 블랙": "Smoked Black", "스위트 퍼플": "Sweet Purple", "스톰 블루": "Storm Blue", "스틸 그레이": "Steel Gray",
    "스틸 블루": "Steel Blue", "실버 그레이": "Silver Gray", "아이보리 화이트": "Ivory White", "아이언 그레이": "Iron Gray",
    "애쉬 베이지": "Ash Beige", "어비스 그린": "Abyss Green", "어비스 블루": "Abyss Blue", "울트라 화이트": "Ultra White",
    "카본 그레이": "Carbon Gray", "카키": "Khaki", "코스모스 블루": "Cosmos Blue", "코튼 화이트": "Cotton White",
    "콘크리트 그레이": "Concrete Gray", "쿼츠 브라운": "Quartz Brown", "클라우디 블루": "Cloudy Blue", "터쿼이즈": "Turquoise",
    "토프 핑크": "Taupe Pink", "틸 블루": "Teal Blue", "페일 레몬 옐로우": "Pale Lemon Yellow", "페일 민트 그린": "Pale Mint Green",
    "포기 블루": "Foggy Blue", "포기 퍼플": "Foggy Purple", "푸시아 핑크": "Fuchsia Pink", "프로즌 그린": "Frozen Green",
    "플루오 애시드 옐로우": "Fluo Acid Yellow", "피치 오렌지": "Peach Orange", "헴프 베이지": "Hemp Beige",
}


def classify(row):
    kind = row["product_type"]
    slug = kind.lower().replace("/", "-").replace(" ", "-")
    if kind in APPAREL:
        return "apparel", f"apparel.{slug}"
    if kind in ACCESSORY:
        return "accessories", f"accessories.{slug}"
    if kind in NO_LEAF:
        return "accessories", "accessories"
    if kind == "Running vest":
        return ("bag_pack", "bag_pack.backpack") if row["shelf"] == "peg" else ("apparel", "apparel")
    raise ValueError(kind)


def convert(row):
    category, key = classify(row)
    euro = f"{max(1, round(int(row['price_krw']) / KRW_PER_EUR)) - 0.01:.2f}"
    return dict(
        ean=row["ean"], item_cd=row["item_cd"], brand=row["brand"].capitalize(), category=category, classification_key=key,
        department=DEPARTMENT[row["brand"]], product_type=row["product_type"], name_en=row["name_en"], name_local=row["name_ko"],
        size_us="One size (adult)" if row["size"] == "One size_성인" else row["size"], color=COLOR[row["color"]],
        price_usd="", price_local=euro, currency="EUR", locale="ko-KR", fixture="", depth="", handle="", image=row["image"], n_images="1",
    )


def write(name, rows):
    with open(HERE / name, "w", newline="") as f:
        w = csv.DictWriter(f, COLUMNS)
        w.writeheader()
        w.writerows(rows)
    print(name, len(rows))


if __name__ == "__main__":
    rows = [convert(r) for r in csv.DictReader(open(HERE / "yongsan-new-products.csv")) if r["already_ours"] != "True"]
    leaves = {r["classification_key"] for r in csv.DictReader(open(HERE / "../../../../reference/data/chain/classification.csv"))}
    assert len(rows) == 407 and len({r["ean"] for r in rows}) == 407
    assert not {r["classification_key"] for r in rows} - leaves, {r["classification_key"] for r in rows} - leaves
    write("catalog-import-one.csv", rows[:1])
    write("catalog-import-rest.csv", rows[1:])
