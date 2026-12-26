#!/usr/bin/env python3
"""Builds the emoji assets from Unicode's emoji-test.txt and the CLDR annotations.

usage: build_emoji.py <emoji-test.txt> <cldr-annotations-full> <cldr-annotations-derived-full> <freq-dir> <assets-dir>

Writes emoji/list.txt (category, emoji, skin tone variants, English keywords) and emoji/words_<lang>.txt
(word to emoji suggestions).
"""
import json, os, re, sys

test, full, derived, freq, out = sys.argv[1:6]
out = os.path.join(out, "emoji")
os.makedirs(out, exist_ok=True)

GROUPS = {
    "Smileys & Emotion": "smileys", "People & Body": "people", "Animals & Nature": "animals", "Food & Drink": "food",
    "Travel & Places": "travel", "Activities": "activities", "Objects": "objects", "Symbols": "symbols", "Flags": "flags",
}
TONES = ["\U0001F3FB", "\U0001F3FC", "\U0001F3FD", "\U0001F3FE", "\U0001F3FF"]
# Roughly most used first; decides which emoji is suggested when several share a keyword.
POPULAR = (
    "😂 ❤️ 😍 🤣 😊 🙏 💕 😭 😘 👍 😅 👏 😁 🔥 💔 💖 💙 😢 🤔 😆 🙄 💪 😉 ☺️ 👌 🤗 💜 😔 😎 😇 🌹 🎉 💞 ✌️ ✨ 😱 😌 🌸 🙌 😋 💗 💚 😏 💛 🙂 💓 🤩 😄 😀 🖤 😃 💯 🙈 👇 🎶 😒 🤭 "
    "❣️ 😜 💋 👀 😪 😑 💥 😞 😩 😡 🤪 👊 ☀️ 😥 🤤 👉 💃 😳 ✋ 😚 😝 😴 🌟 😬 🙃 🍀 🌷 😻 😓 ⭐ ✅ 🌈 😈 🤘 💦 ✔️ 😣 🏃 💐 ☹️ 🎊 💘 😠 ☝️ 😕 🌺 🎂 🌻 😐 🖕 💝 🙊 😹 🗣️ 💫 💀 👑 🎵 🤞 😛 "
    "🔴 😤 🌼 😫 ⚽ 🤙 ☕ 🏆 🤫 👈 😮 🍻 🍃 🐶 💁 😲 🌿 🧡 🎁 ⚡ 🌞 🎈 ❌ 👋 😰 🤨 😶 🤝 🚶 💰 🍓 💢 🙁 🚨 💨 🤬 ✈️ 🎀 🍺 🤓 😙 💟 🌱 😖 👶 🥴 ❓ 💎 💸 😨 🌚 🦋 😷 🕺 ⚠️ 🙅 😟 😵 👎 🤲 "
    "🤠 🤧 📌 🔵 💅 🧐 🐾 🍒 😗 🤑 🌊 🤯 🐷 ☎️ 💧 😯 💆 👆 🎤 🍑 ❄️ 🌴 💣 🐸 💌 📍 🥀 🤢 👅 💡 💩 👐 📸 👻 🤐 🤮 🎼 🥵 🚩 🍎 🍊 👼 💍 📣 🥂 🥺 🥰 🥳 🤷 🤦 🐱 🐻 🍕 🍔 🍟 🍰 🍫 🍦 🍉 🍌 🍇 🥭 🍚 "
    "🍛 🥘 🍗 🍖 🥚 🍞 🧀 🥛 🍵 🥤 🚗 🚕 🚌 🚆 🚀 🚲 🏍️ 🏠 🏥 🏫 🏢 🕌 🕋 🏖️ 🏔️ 🌙 🌧️ ⛈️ 🌍 🏏 🏀 🎮 🎬 🎧 🎸 📱 💻 ⌚ 📷 📚 📖 ✏️ 📝 📧 📅 ⏰ 🔔 🔑 🔒 💊 🛒 💼 🎓 👗 👕 👟 👓 💄 🐎 🐄 🐐 🐑 🐔 🐦 🐟 🐘 "
    "🦁 🐯 🐵 🐰 🐍 🐢 🐝 🌳 🌲 👨‍👩‍👧 👩 👨 👧 👦 👴 👵 👮 👨‍⚕️ 👸 🤴 🧕 🤱 🇵🇰"
).split()
RANK = {e: i for i, e in enumerate(POPULAR)}

emoji = {}      # base emoji -> [category, [variants]]
group = None
for line in open(test, encoding="utf-8"):
    if line.startswith("# group:"):
        group = GROUPS.get(line.split(":", 1)[1].strip())
        continue
    m = re.match(r"([0-9A-F ]+?)\s*; fully-qualified\s+# (\S+) E([\d.]+)", line)
    if not m or not group:
        continue
    text = "".join(chr(int(c, 16)) for c in m.group(1).split())
    toned = [t for t in TONES if t in text]
    if toned:
        base = text
        for t in TONES:
            base = base.replace(t, "")
        # The base form may carry a variation selector that the toned form lacks.
        key = base if base in emoji else next((e for e in (base + "\uFE0F", base.replace("\u200D", "\uFE0F\u200D", 1)) if e in emoji), None)
        if key is None:
            key = next((e for e in emoji if e.replace("\uFE0F", "") == base.replace("\uFE0F", "")), None)
        if key and len(set(toned)) == 1 and sum(text.count(t) for t in TONES) >= 1:
            if text not in emoji[key][1]:
                emoji[key][1].append(text)
        continue
    emoji[text] = [group, []]


def annotations(lang):
    result = {}
    for root, sub in ((full, "annotations"), (derived, "annotationsDerived")):
        path = os.path.join(root, sub, lang, "annotations.json")
        if not os.path.exists(path):
            continue
        data = json.load(open(path, encoding="utf-8"))[sub]["annotations"]
        for e, v in data.items():
            result[e] = (v.get("tts", [""])[0], v.get("default", []))
    return result


def lookup(table, e):
    return table.get(e) or table.get(e.replace("\uFE0F", "")) or ("", [])


english = annotations("en")
with open(os.path.join(out, "list.txt"), "w", encoding="utf-8") as f:
    last = None
    for e, (g, variants) in emoji.items():
        if g != last:
            f.write(f"@{g}\n")
            last = g
        name, keys = lookup(english, e)
        words = " ".join(dict.fromkeys(re.sub(r"[^\w ]", " ", " ".join([name] + keys)).lower().split()))
        f.write(f"{e}\t{' '.join(variants[:5])}\t{words}\n")

STOP = set(
    "face person man woman men women open eye eyes mouth hand hands with the and for on up down out no see hear get do go button sign symbol character letter "
    "not new old all off back right left can red blue green white black yellow orange purple brown grey gray body light dark medium skin tone hair one two "
    "three four five six seven eight nine ten big small high low top end stop start next last first more less over under inside outside other same thing "
    "way day days today now then this that what who how why when where want wants will would should could make made say said tell told think know look looks "
    "like likes feel feels take give come came work works use used used need turn put let may be is are was were am been have has had did done home people "
    "good bad real really very much many any some own your you my me we us they he she his her it its our their mark mean point call hold hair full half set "
    "lot place side part line fall free left hot cold cool kind long short round square circle large deal check game play playing talk talking speak time old "
    "young adult child boy girl human male female old couple family ball box card bag book paper water air land ground earth house building street tool "
    "clothing sport smile smiling happen life live living world name word nothing something everything never always ever else even just only still also too"
    .split()
)
ALLOW = {"love", "ok", "okay", "happy", "sad", "thanks", "sorry", "hi", "hello", "bye", "cool", "hot", "cold", "home", "smile", "good", "time", "book", "game"}
FORCED = {
    "love": "❤️ 😍 🥰", "good": "👍 😊", "happy": "😊 😄 🥳", "sad": "😢 😔 😞", "thanks": "🙏 😊", "thank": "🙏", "sorry": "🙏 😔", "hi": "👋 😊",
    "hello": "👋 😊", "bye": "👋", "ok": "👍 👌", "okay": "👍 👌", "cool": "😎 👍", "hot": "🥵 🔥", "cold": "🥶 ❄️", "home": "🏠 🏡", "smile": "😊 😁",
    "lol": "😂 🤣", "haha": "😂 😄", "hahaha": "😂 🤣", "lmao": "🤣 😂", "omg": "😱 😮", "wow": "😮 🤩", "yes": "👍 ✅", "please": "🙏 🥺", "congratulations": "🎉 🥳",
    "congrats": "🎉 🥳", "birthday": "🎂 🎉", "party": "🎉 🥳", "money": "💰 💸", "time": "⏰ ⌚", "book": "📖 📚", "game": "🎮 🏏", "cricket": "🏏", "football": "⚽ 🏈",
    "kiss": "😘 💋", "miss": "🥺 💔", "angry": "😡 😠", "sleep": "😴 💤", "tired": "😴 😩", "sick": "🤒 🤢", "food": "🍽️ 🍕", "lunch": "🍽️ 🥪", "dinner": "🍽️ 🍛",
    "breakfast": "🍳 🥞", "coffee": "☕", "tea": "🍵 ☕", "chai": "☕ 🍵", "eid": "🌙 🕌", "ramadan": "🌙 🕌", "mubarak": "🌙 🎉", "allah": "🤲", "ameen": "🤲", "dua": "🤲 🙏",
    "mashallah": "✨ 🤲", "morning": "🌅 ☀️", "night": "🌙 😴", "luck": "🍀 🤞", "best": "👍 💯", "great": "👍 🎉", "perfect": "👌 💯", "awesome": "🤩 🔥", "amazing": "🤩 😍",
    "beautiful": "😍 🌹", "cute": "🥰 😍", "funny": "😂 😄", "crying": "😭 😢", "cry": "😭 😢", "heart": "❤️ 💖", "pakistan": "🇵🇰", "india": "🇮🇳",
    "car": "🚗 🚙", "cat": "🐱 🐈", "dog": "🐶 🐕", "tree": "🌳 🌲", "water": "💧 🌊", "phone": "📱 ☎️", "house": "🏠 🏡", "beach": "🏖️ 🌊", "sun": "☀️ 🌞", "moon": "🌙 🌚",
}
ROMAN_URDU = {
    "pyar": "❤️ 😍", "mohabbat": "❤️ 🥰", "ishq": "❤️ 🔥", "shukriya": "🙏 😊", "shukria": "🙏 😊", "khush": "😊 😄", "khushi": "😊 🎉", "udas": "😔 😢", "dost": "🤝 🤗", "ghar": "🏠", "khana": "🍽️ 🍛",
    "pani": "💧 🥤", "chai": "☕ 🍵", "raat": "🌙 😴", "subah": "🌅 ☀️", "neend": "😴 💤", "dil": "❤️ 💖", "phool": "🌹 🌸", "chand": "🌙", "sooraj": "☀️", "barish": "🌧️ ☔", "garmi": "🥵 ☀️", "sardi": "🥶 ❄️",
    "eid": "🌙 🕌", "mubarak": "🌙 🎉", "allah": "🤲", "ameen": "🤲", "dua": "🤲 🙏", "mashallah": "✨ 🤲", "inshallah": "🤲", "salam": "👋 😊", "namaz": "🕌 🤲", "masjid": "🕌", "paisa": "💰 💸", "paise": "💰 💸",
    "gussa": "😡 😠", "hansi": "😂 😄", "haha": "😂 😄", "mazak": "😂 😜", "shadi": "💍 🎉", "salgirah": "🎂 🎉", "gari": "🚗", "kitab": "📖 📚", "cricket": "🏏", "zabardast": "🔥 👏", "wah": "👏 😍", "biryani": "🍛 😋", "aam": "🥭", "bacha": "👶", "maa": "👩 ❤️", "ammi": "👩 ❤️",
}
CLDR = {"nb": "no", "tl": "fil", "ur_Latn": None}
LANGS = "en ur ur_Latn hi bn ar fa es fr de it pt nl ru uk tr pl id ms tl sv da nb fi cs ro hu el he".split()


def common_words(lang, count):
    path = os.path.join(freq, {"tl": "fil"}.get(lang, lang) + ".tsv")
    if not os.path.exists(path):
        return set()
    return {line.split("\t")[0] for _, line in zip(range(count), open(path, encoding="utf-8"))}


for lang in LANGS:
    table = {}
    if lang == "ur_Latn":
        table = {w: v.split() for w, v in ROMAN_URDU.items()}
    else:
        notes = annotations(CLDR.get(lang, lang))
        common = common_words(lang, 250)
        scored = {}
        for e, (g, _) in emoji.items():
            name, keys = lookup(notes, e)
            if not name or "\u200D" in e and e not in RANK:
                continue
            for w in {k.lower() for k in keys + [name]}:
                if " " in w or len(w) < 2 or not all(c.isalpha() or not c.isascii() for c in w):
                    continue
                exact = w == name.lower()
                if lang == "en" and w in STOP and w not in ALLOW or w in common and not exact:
                    continue
                if e not in RANK and not exact:
                    continue
                scored.setdefault(w, []).append((RANK.get(e, 600) - (150 if exact else 0), e))
        for w, options in scored.items():
            table[w] = [e for _, e in sorted(options)][:3]
        if lang == "en":
            table.update({w: v.split() for w, v in FORCED.items()})
    with open(os.path.join(out, f"words_{lang}.txt"), "w", encoding="utf-8") as f:
        for w in sorted(table):
            f.write(f"{w}\t{' '.join(table[w])}\n")
    print(lang, len(table), end="; ")
print(f"\n{len(emoji)} emoji, {sum(1 for v in emoji.values() if v[1])} with skin tones")
